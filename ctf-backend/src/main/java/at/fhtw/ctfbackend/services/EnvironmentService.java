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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class EnvironmentService {

    private static final Logger logger = LoggerFactory.getLogger(EnvironmentService.class);

    private static final Pattern NETWORK_NOT_FOUND =
            Pattern.compile("network\\s+[^\\s]+\\s+not found");

    private final DockerService dockerService;
    private final ChallengeInstanceRepository instanceRepo;
    private final ChallengeRepository challengeRepo;
    private final UserService userService;
    private final DeploymentProperties deploymentProperties;

    // Thread-safe port allocation tracking
    private final Set<Integer> allocatedPorts = ConcurrentHashMap.newKeySet();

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

        // Initialize with existing allocated ports
        loadAllocatedPorts();
    }

    public ChallengeInstanceEntity startEnvironment(String username, String challengeId) {
        UserEntity user = userService.getRequiredUser(username);

        // 1. Check if already has running instance
        var existing = instanceRepo.findByUserAndChallengeIdAndStatus(
                user, challengeId, "RUNNING"
        );
        if (!existing.isEmpty()) return existing.get(0);

        // 2. Load challenge metadata
        ChallengeEntity challenge = challengeRepo.findById(challengeId)
                .orElseThrow(() -> new RuntimeException("Challenge not found: " + challengeId));

        // 3. Generate dynamic flag
        String realFlag = generateFlag(challengeId);
        String flagHash = sha256(realFlag);

        // 4. Allocate available SSH port (with retry logic)
        int maxRetries = 3;
        int sshPort = 0;

        for (int attempt = 0; attempt < maxRetries; attempt++) {
            try {
                sshPort = allocatePort(deploymentProperties.getSshPortBase());
                break; // Success
            } catch (RuntimeException e) {
                if (attempt == maxRetries - 1) {
                    // Release any partially allocated ports
                    if (sshPort != 0) releasePort(sshPort);
                    throw new RuntimeException("Failed to allocate SSH port after " + maxRetries + " attempts", e);
                }
                // Wait before retry
                try { Thread.sleep(100); } catch (InterruptedException ignored) {}
            }
        }

        // 5. Create instance entry
        String instanceId = UUID.randomUUID().toString();
        String containerName = createContainerName(instanceId);

        ChallengeInstanceEntity inst = new ChallengeInstanceEntity();
        inst.setInstanceId(instanceId);
        inst.setUser(user);
        inst.setUsername(user.getUsername());
        inst.setChallengeId(challengeId);
        inst.setContainerName(containerName);
        inst.setFlagHash(flagHash);
        inst.setCreatedAt(Instant.now());
        inst.setExpiresAt(Instant.now().plusSeconds(3600)); // 1 hour
        inst.setStatus("RUNNING");
        inst.setSshPort(sshPort);

        try {
            instanceRepo.save(inst);

            // Build on demand so an imported content revision gets its own image.
            dockerService.buildAndRun(
                    challengeId,
                    challenge.getImageRevision(),
                    containerName,
                    realFlag,
                    sshPort
            );

            return inst;

        } catch (Exception e) {
            try {
                instanceRepo.delete(inst);
            } catch (Exception dbEx) {
                logger.error("CRITICAL: Failed to rollback DB record for instance: {} - {}", instanceId, dbEx.getMessage());
            }
            releasePort(sshPort);
            throw new RuntimeException("Failed to start container", e);
        }
    }

    public ChallengeInstanceEntity getInstance(String username, String instanceId) {
        return instanceRepo.findByInstanceId(instanceId)
                .filter(inst -> username.equals(inst.getUsername()))
                .orElse(null);
    }

    public record StopResult(boolean accessible, boolean dockerStopped, 
                             boolean portReleased, String errorMessage) {}

    public StopResult stopEnvironment(String username, String instanceId) {
        var instOpt = instanceRepo.findByInstanceId(instanceId);
        if (instOpt.isEmpty()) {
            return new StopResult(false, false, false, "Instance not found: " + instanceId);
        }

        var inst = instOpt.get();

        if (!username.equals(inst.getUsername())) {
            return new StopResult(false, false, false, "Instance not found: " + instanceId);
        }

        boolean dockerStopped = false;
        boolean portReleased = false;

        try {
            dockerService.stopContainer(inst.getContainerName());
            dockerStopped = true;
        } catch (Exception e) {
            logger.error("ERROR stopEnvironment: Failed to stop container {}: {}", inst.getContainerName(), e.getMessage());

            try {
                dockerService.killContainer(inst.getContainerName());
                dockerStopped = true;
            } catch (Exception e2) {
                logger.error("ERROR stopEnvironment: Container kill also failed for {}: {}", inst.getContainerName(), e2.getMessage());
                if (!dockerService.containerExists(inst.getContainerName())) {
                    dockerStopped = true;
                    logger.info("stopEnvironment: Container already gone, continuing with cleanup");
                }
            }
        }

        try {
            releasePort(inst.getSshPort());
            portReleased = true;
        } catch (Exception e) {
            logger.error("ERROR stopEnvironment: Failed to release port {}: {}", inst.getSshPort(), e.getMessage());
        }

        inst.setStatus("STOPPED");
        instanceRepo.save(inst);

        String errorMsg = null;
        if (!dockerStopped) {
            errorMsg = "Container cleanup incomplete for " + inst.getContainerName();
            logger.error("ERROR: {}", errorMsg);
        }
        if (!portReleased) {
            String portMsg = "Port " + inst.getSshPort() + " NOT released for instance " + instanceId;
            logger.error("ERROR: {}", portMsg);
            errorMsg = (errorMsg != null ? errorMsg + "; " : "") + portMsg;
        }

        return new StopResult(true, dockerStopped, portReleased, errorMsg);
    }
    // In EnvironmentService.java, add this method: 

    public ChallengeInstanceEntity buildAndStartChallenge(String username, String challengeId) {
        UserEntity user = userService.getRequiredUser(username);
        // Check for existing instance
        var existing = instanceRepo.findByUserAndChallengeIdAndStatus(
                user, challengeId, "RUNNING"
        );
        if (!existing.isEmpty()) return existing.get(0);

        // Load challenge metadata
        ChallengeEntity challenge = challengeRepo.findById(challengeId)
                .orElseThrow(() -> new RuntimeException("Challenge not found: " + challengeId));

        // Generate dynamic flag
        String realFlag = generateFlag(challengeId);
        String flagHash = sha256(realFlag);

        // Allocate SSH port
        int sshPort;
        try {
            sshPort = allocatePort(deploymentProperties.getSshPortBase());
        } catch (RuntimeException e) {
            throw new EnvironmentStartException(
                    "All environment slots are currently in use. Please stop an existing environment or try again in a few minutes.",
                    "Port allocation failed: " + e.getMessage(),
                    HttpStatus.SERVICE_UNAVAILABLE,
                    e
            );
        }

        // Create instance entry
        String instanceId = UUID.randomUUID().toString();
        String containerName = createContainerName(instanceId);

        ChallengeInstanceEntity inst = new ChallengeInstanceEntity();
        inst.setInstanceId(instanceId);
        inst.setUser(user);
        inst.setUsername(user.getUsername());
        inst.setChallengeId(challengeId);
        inst.setContainerName(containerName);
        inst.setFlagHash(flagHash);
        inst.setCreatedAt(Instant.now());
        inst.setExpiresAt(Instant.now().plusSeconds(3600));
        inst.setStatus("RUNNING");
        inst.setSshPort(sshPort);

        try {
            instanceRepo.save(inst);

            // Build and run the challenge
            dockerService.buildAndRun(
                    challengeId,
                    challenge.getImageRevision(),
                    containerName,
                    realFlag,
                    sshPort
            );

            return inst;

        } catch (Exception e) {
            logger.error("Failed to build and start challenge {} for user {}: {}", challengeId, username, e.getMessage(), e);
            try {
                instanceRepo.delete(inst);
            } catch (Exception dbEx) {
                logger.error("CRITICAL: Failed to rollback DB record for instance: {} - {}", instanceId, dbEx.getMessage());
            }
            releasePort(sshPort);
            throw toUserFriendly(e);
        }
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
        if (NETWORK_NOT_FOUND.matcher(msg).find()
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

    // ===== PORT MANAGEMENT =====
    private synchronized int allocatePort(int basePort) {
        // Try multiple attempts with random offsets
        List<Integer> triedPorts = new ArrayList<>();
        Random random = new Random();

        for (int attempt = 0; attempt < 50; attempt++) { // Try up to 50 ports
            // Add some randomness to avoid predictable port allocation
            int offset = random.nextInt(DeploymentProperties.PORT_RANGE);
            int port = basePort + offset;

            // Skip if already tried
            if (triedPorts.contains(port)) {
                continue;
            }

            // Skip if already allocated in our tracking
            if (allocatedPorts.contains(port)) {
                triedPorts.add(port);
                continue;
            }

            // Verify port is actually available
            if (isPortAvailable(port)) {
                allocatedPorts.add(port);
                return port;
            }

            triedPorts.add(port);
        }

        // If we can't find a port in the randomized range, try sequentially
        for (int offset = 0; offset < DeploymentProperties.PORT_RANGE; offset++) {
            int port = basePort + offset;

            if (!allocatedPorts.contains(port) && isPortAvailable(port)) {
                allocatedPorts.add(port);
                return port;
            }
        }

        throw new RuntimeException("No available ports in range " + basePort + "-"
                + (basePort + DeploymentProperties.PORT_RANGE - 1));
    }

    /**
     * Release port back to available pool
     */
    public synchronized void releasePort(int port) {
        allocatedPorts.remove(port);
    }

    /**
     * Atomically stop container and release associated resources.
     * Called by EnvironmentCleanupService to ensure ports are released after expiry.
     */
    public void cleanupAndReleasePort(String instanceId) {
        var instOpt = instanceRepo.findByInstanceId(instanceId);
        if (instOpt.isEmpty()) {
            logger.error("cleanupAndReleasePort: Instance not found: {}", instanceId);
            return;
        }

        var inst = instOpt.get();
        if (!"RUNNING".equals(inst.getStatus())) {
            logger.info("cleanupAndReleasePort: Instance not running: {} status={}", instanceId, inst.getStatus());
            return;
        }

        boolean dockerStopped = false;
        boolean portReleased = false;

        try {
            dockerService.stopContainer(inst.getContainerName());
            dockerStopped = true;
        } catch (Exception e) {
            logger.error("cleanupAndReleasePort: Failed to stop container {}: {}", inst.getContainerName(), e.getMessage());
            try {
                dockerService.killContainer(inst.getContainerName());
                dockerStopped = true;
            } catch (Exception killEx) {
                logger.error("cleanupAndReleasePort: Failed to kill container {}: {}", inst.getContainerName(), killEx.getMessage());
            }
        }

        try {
            releasePort(inst.getSshPort());
            portReleased = true;
        } catch (Exception e) {
            logger.error("cleanupAndReleasePort: Failed to release port {}: {}", inst.getSshPort(), e.getMessage());
        }

        inst.setStatus("EXPIRED");
        instanceRepo.save(inst);

        if (!dockerStopped || !portReleased) {
            logger.warn("cleanupAndReleasePort: PARTIAL CLEANUP for instance {} docker={} port={}", instanceId, dockerStopped, portReleased);
        } else {
            logger.info("cleanupAndReleasePort: SUCCESS for instance {}", instanceId);
        }
    }

    /**
     * Stop containers, release SSH ports, and delete instance rows belonging
     * to a challenge that is being deleted. Best-effort on Docker: a failure
     * there is logged but must not block the challenge deletion.
     */
    @Transactional
    public void releaseInstancesForChallenge(String challengeId) {
        List<ChallengeInstanceEntity> instances = instanceRepo.findByChallengeId(challengeId);
        for (ChallengeInstanceEntity inst : instances) {
            if (inst.getContainerName() != null && !inst.getContainerName().isBlank()) {
                try {
                    dockerService.stopContainer(inst.getContainerName());
                } catch (Exception e) {
                    logger.error("releaseInstancesForChallenge: Failed to stop container {}: {}",
                            inst.getContainerName(), e.getMessage());
                }
            }
            if ("RUNNING".equals(inst.getStatus()) && inst.getSshPort() != null) {
                releasePort(inst.getSshPort());
            }
            instanceRepo.delete(inst);
        }
        if (!instances.isEmpty()) {
            logger.info("Released {} instance(s) for deleted challenge {}", instances.size(), challengeId);
        }
    }

    /**
     * Check if port is available by checking Docker and system usage.
     * Package-private so start-path tests can avoid Docker and real binds.
     */
    boolean isPortAvailable(int port) {
        // 1. First check if Docker is already using this port
        if (isPortUsedByDocker(port)) {
            return false;
        }

        // 2. Then check if system can bind to this port
        try (ServerSocket socket = new ServerSocket(port)) {
            socket.setReuseAddress(true);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Check if Docker is already using this port on the host (running or stopped containers)
     */
    private boolean isPortUsedByDocker(int port) {
        try {
            // Check both running and stopped containers
            ProcessBuilder pb = new ProcessBuilder(
                    "docker", "ps", "-a",
                    "--format", "{{.Ports}}"
            );

            Process process = pb.start();
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream())
            );

            String line;
            while ((line = reader.readLine()) != null) {
                // Handle multiple port format patterns Docker can produce:
                // 0.0.0.0:30001->22/tcp, :::30001->22/tcp, 30001/tcp, 0.0.0.0:30001
                if (line.contains(":" + port + "->") ||
                    line.contains(":" + port + "/") ||
                    line.matches("^" + port + "/.*") ||
                    line.matches(".*:?" + port + "$")) {
                    return true; // Port is already mapped by Docker
                }
            }

            process.waitFor();
            return false;

        } catch (Exception e) {
            // If we can't check Docker, assume port might be in use
            logger.warn("Warning: Could not check Docker port usage: {}", e.getMessage());
            return true; // Be conservative
        }
    }
    /**
     * Load currently allocated ports from database on startup
     */
    private void loadAllocatedPorts() {
        List<ChallengeInstanceEntity> runningInstances =
                instanceRepo.findAll().stream()
                        .filter(inst -> "RUNNING".equals(inst.getStatus()))
                        .toList();

        for (ChallengeInstanceEntity inst : runningInstances) {
            allocatedPorts.add(inst.getSshPort());
        }

        logger.info("Loaded {} allocated ports from database", allocatedPorts.size());
    }

    // ===== UTILITY METHODS =====

    private String createContainerName(String instanceId) {
        return deploymentProperties.getResourcePrefix()
                + instanceId.substring(0, 8);
    }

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
