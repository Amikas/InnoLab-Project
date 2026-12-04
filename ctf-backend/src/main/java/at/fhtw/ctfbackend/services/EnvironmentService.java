package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.config.DeploymentProperties;
import at.fhtw.ctfbackend.controller.EnvironmentStartException;
import at.fhtw.ctfbackend.entity.ChallengeEntity;
import at.fhtw.ctfbackend.entity.ChallengeInstanceEntity;
import at.fhtw.ctfbackend.entity.UserEntity;
import at.fhtw.ctfbackend.repository.ChallengeInstanceRepository;
import at.fhtw.ctfbackend.repository.ChallengeRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class EnvironmentService {

    private static final Logger logger = LoggerFactory.getLogger(EnvironmentService.class);

    private final DockerService dockerService;
    private final ChallengeInstanceRepository instanceRepo;
    private final ChallengeRepository challengeRepo;
    private final UserService userService;
    private final DeploymentProperties deploymentProperties;

    private static final List<String> ACTIVE = List.of("STARTING", "RUNNING");
    private static final int MAX_PER_USER = 2;
    private static final int MAX_INSTANCES = 10;
    private final Set<String> starting = new HashSet<>();

    public EnvironmentService(
            ChallengeInstanceRepository instanceRepo,
            DockerService dockerService,
            ChallengeRepository challengeRepo,
            UserService userService,
            DeploymentProperties deploymentProperties) {

        this.instanceRepo = instanceRepo;
        this.dockerService = dockerService;
        this.challengeRepo = challengeRepo;
        this.userService = userService;
        this.deploymentProperties = deploymentProperties;

    }

    public ChallengeInstanceEntity startEnvironment(String username, String challengeId) {
        return buildAndStartChallenge(username, challengeId);
    }

    public ChallengeInstanceEntity getInstance(String username, String instanceId) {
        return instanceRepo.findByInstanceId(instanceId)
                .filter(inst -> username.equals(inst.getUsername()))
                .orElse(null);
    }

    /** The caller's live instance for a challenge, if one is still running. */
    @Transactional(readOnly = true)
    public ChallengeInstanceEntity getActiveInstance(String username, String challengeId) {
        return instanceRepo.findByUsernameAndChallengeIdAndStatus(username, challengeId, "RUNNING")
                .stream()
                .filter(inst -> inst.getExpiresAt() != null && inst.getExpiresAt().isAfter(Instant.now()))
                .findFirst()
                .orElse(null);
    }

    public record TerminalTarget(String instanceId, String containerName, String host, Instant expiresAt) {}

    public TerminalTarget getTerminalTarget(String username, String instanceId) {
        var instance = getInstance(username, instanceId);
        if (instance == null || !"RUNNING".equals(instance.getStatus())
                || instance.getExpiresAt() == null || !instance.getExpiresAt().isAfter(Instant.now())
                || !(deploymentProperties.getResourcePrefix() + instanceId).equals(instance.getContainerName())) {
            return null;
        }
        String host = dockerService.terminalAddress(instance.getContainerName());
        return host.isBlank() ? null : new TerminalTarget(instanceId, instance.getContainerName(), host, instance.getExpiresAt());
    }

    public record StopResult(boolean accessible, boolean dockerStopped, 
                             boolean portReleased, String errorMessage) {}

    public synchronized StopResult stopEnvironment(String username, String instanceId) {
        var instOpt = instanceRepo.findByInstanceId(instanceId);
        if (instOpt.isEmpty()) {
            return new StopResult(false, false, false, "Instance not found: " + instanceId);
        }

        var inst = instOpt.get();

        if (!username.equals(inst.getUsername())) {
            return new StopResult(false, false, false, "Instance not found: " + instanceId);
        }

        if ("STARTING".equals(inst.getStatus())) {
            return new StopResult(true, false, false, "The environment is still starting. Please retry.");
        }
        if (ACTIVE.contains(inst.getStatus()) && !removeInstance(inst, "STOPPED")) {
            return new StopResult(true, false, false, "Container cleanup incomplete. Please retry.");
        }

        return new StopResult(true, true, true, null);
    }
    public ChallengeInstanceEntity buildAndStartChallenge(String username, String challengeId) {
        UserEntity user = userService.getRequiredUser(username);
        ChallengeEntity challenge = challengeRepo.findById(challengeId)
                .orElseThrow(() -> new RuntimeException("Challenge not found: " + challengeId));

        if (!challenge.isRequiresInstance()) {
            // Static challenges have no container; starting one would waste a
            // global instance slot and then never be solvable through the
            // terminal.
            throw new EnvironmentStartException(
                    "This challenge does not need a dedicated environment.",
                    "Challenge does not require an instance",
                    HttpStatus.BAD_REQUEST, null);
        }

        String realFlag = generateFlag(challengeId);
        String instanceId = UUID.randomUUID().toString();
        ChallengeInstanceEntity inst = new ChallengeInstanceEntity();
        inst.setInstanceId(instanceId);
        inst.setUser(user);
        inst.setUsername(user.getUsername());
        inst.setChallengeId(challengeId);
        inst.setContainerName(deploymentProperties.getResourcePrefix() + instanceId);
        inst.setFlagHash(sha256(realFlag));
        inst.setCreatedAt(Instant.now());
        inst.setExpiresAt(Instant.now().plusSeconds(3600));
        inst.setStatus("STARTING");

        ChallengeInstanceEntity reserved = reserveInstance(inst);
        if (reserved != inst) {
            return reserved;
        }

        try {
            dockerService.buildAndRun(
                    challengeId,
                    challenge.getImageRevision(),
                    inst.getContainerName(),
                    realFlag
            );
            return finishStart(inst);

        } catch (Exception e) {
            synchronized (this) {
                starting.remove(instanceId);
                instanceRepo.findById(instanceId).ifPresent(row -> {
                    row.setExpiresAt(Instant.now());
                    instanceRepo.save(row);
                });
                cleanupInstance(instanceId);
            }
            throw toUserFriendly(e);
        }
    }

    private synchronized ChallengeInstanceEntity finishStart(ChallengeInstanceEntity inst) {
        var current = instanceRepo.findById(inst.getInstanceId()).orElseThrow();
        if (!current.getExpiresAt().isAfter(Instant.now())) {
            throw new IllegalStateException("Instance expired during startup");
        }
        current.setExpiresAt(Instant.now().plusSeconds(3600));
        current.setStatus("RUNNING");
        ChallengeInstanceEntity saved = instanceRepo.save(current);
        starting.remove(inst.getInstanceId());
        return saved;
    }

    // Both entry points reserve in the singleton backend before doing work in Docker.
    private synchronized ChallengeInstanceEntity reserveInstance(ChallengeInstanceEntity inst) {
        List<ChallengeInstanceEntity> active = instanceRepo.findByStatusIn(ACTIVE);
        List<ChallengeInstanceEntity> owned = active.stream()
                .filter(row -> inst.getUsername().equals(row.getUsername()))
                .toList();
        for (var existing : owned) {
            if (inst.getChallengeId().equals(existing.getChallengeId())
                    && "RUNNING".equals(existing.getStatus()) && existing.getSshPort() == null
                    && existing.getExpiresAt() != null && existing.getExpiresAt().isAfter(Instant.now())) {
                return existing;
            }
            if (inst.getChallengeId().equals(existing.getChallengeId())) {
                throw new EnvironmentStartException("Stop the existing environment or wait for cleanup before retrying.",
                        "Instance already reserved", HttpStatus.CONFLICT, null);
            }
        }
        if (owned.size() >= MAX_PER_USER || active.size() >= MAX_INSTANCES) {
            throw new EnvironmentStartException("No environment slot is available. Stop an instance or try again shortly.",
                    "Instance quota reached", HttpStatus.SERVICE_UNAVAILABLE, null);
        }
        instanceRepo.saveAndFlush(inst);
        starting.add(inst.getInstanceId());
        return inst;
    }

    /**
     * Translate a technical startup failure into an {@link EnvironmentStartException}
     * carrying a user-safe message. The raw detail stays in the exception message
     * so it is logged server-side but never sent to the caller.
     */
    static EnvironmentStartException toUserFriendly(Exception e) {
        String msg = e.getMessage() == null ? "" : e.getMessage();

        if (msg.contains("Cannot connect to the Docker daemon") || msg.contains("Cannot run program")) {
            return new EnvironmentStartException(
                    "The environment service is temporarily unavailable. Please try again in a few minutes.",
                    msg, HttpStatus.SERVICE_UNAVAILABLE, e);
        }
        if (msg.contains("network ctf-network not found")
                || msg.contains("Failed to ensure Docker network")
                || msg.contains("Failed to create Docker network")) {
            return new EnvironmentStartException(
                    "The challenge network could not be created. Please contact an administrator.",
                    msg, HttpStatus.INTERNAL_SERVER_ERROR, e);
        }
        if (msg.contains("Dockerfile not found") || msg.contains("No Dockerfile found")
                || msg.contains("Failed to recreate challenge directory")) {
            return new EnvironmentStartException(
                    "This challenge's environment is not set up correctly. Please contact an administrator.",
                    msg, HttpStatus.INTERNAL_SERVER_ERROR, e);
        }
        if (msg.contains("Docker build failed") || msg.contains("Docker run failed")) {
            return new EnvironmentStartException(
                    "The environment could not be built or started. Please try again or contact an administrator.",
                    msg, HttpStatus.INTERNAL_SERVER_ERROR, e);
        }
        return new EnvironmentStartException(
                "Something went wrong while starting your environment. Please try again in a few minutes.",
                msg, HttpStatus.INTERNAL_SERVER_ERROR, e);
    }

    public synchronized void cleanupInstance(String instanceId) {
        if (starting.contains(instanceId)) {
            return;
        }
        var instOpt = instanceRepo.findByInstanceId(instanceId);
        if (instOpt.isEmpty()) {
            return;
        }

        var inst = instOpt.get();
        if (!ACTIVE.contains(inst.getStatus())) {
            return;
        }

        removeInstance(inst, "EXPIRED");
    }

    private boolean removeInstance(ChallengeInstanceEntity inst, String finalStatus) {
        try {
            dockerService.stopContainer(inst.getContainerName());
        } catch (RuntimeException e) {
            logger.warn("Could not remove container for instance {}; slot remains reserved",
                    inst.getInstanceId(), e);
            return false;
        }
        inst.setStatus(finalStatus);
        instanceRepo.save(inst);
        return true;
    }

    /**
     * Stop containers and delete instance rows belonging
     * to a challenge that is being deleted. Best-effort on Docker: a failure
     * there is logged but must not block the challenge deletion.
     */
    @Transactional
    public synchronized void releaseInstancesForChallenge(String challengeId) {
        List<ChallengeInstanceEntity> instances = instanceRepo.findByChallengeId(challengeId);
        for (ChallengeInstanceEntity inst : instances) {
            if (inst.getContainerName() != null && !inst.getContainerName().isBlank()) {
                if ("STARTING".equals(inst.getStatus()) || !removeInstance(inst, "EXPIRED")) {
                    inst.setExpiresAt(Instant.now());
                    instanceRepo.save(inst);
                    continue;
                }
            }
            instanceRepo.delete(inst);
        }
        if (!instances.isEmpty()) {
            logger.info("Released {} instance(s) for deleted challenge {}", instances.size(), challengeId);
        }
    }

    // ===== UTILITY METHODS =====

    private String generateFlag(String challengeId) {
        // 16-byte entropy (32 hex chars) — comfortable margin over the
        // minimum-vs-effort curve for unguessable per-user capture-the-flag
        // tokens, while keeping the on-wire flag string short enough to
        // not exceed typical env-var limits (32768 bytes inside Docker).
        byte[] random = new byte[16];
        new SecureRandom().nextBytes(random);
        StringBuilder sb = new StringBuilder();
        for (byte b : random) sb.append(String.format("%02x", b));
        return "FLAG{" + challengeId + "_" + sb + "}";
    }

    public String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(s.getBytes());
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
