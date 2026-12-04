package at.fhtw.ctfbackend.controller;

import at.fhtw.ctfbackend.dto.ChallengeInstanceResponse;
import at.fhtw.ctfbackend.entity.ChallengeInstanceEntity;
import at.fhtw.ctfbackend.services.EnvironmentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/environment")
public class EnvironmentController {

    private static final Logger logger = LoggerFactory.getLogger(EnvironmentController.class);

    private final EnvironmentService envService;

    public EnvironmentController(EnvironmentService envService) {
        this.envService = envService;
    }

    // 1) Start environment for a challenge
    @PostMapping("/start/{challengeId}")
    public ResponseEntity<?> startEnvironment(
            Authentication auth,
            @PathVariable String challengeId
    ) {
        String username = auth.getName();

        ChallengeInstanceEntity inst = envService.startEnvironment(username, challengeId);

        ChallengeInstanceResponse response = new ChallengeInstanceResponse(
                inst.getInstanceId(),
                inst.getUsername(),
                inst.getChallengeId(),
                inst.getContainerName(),
                inst.getFlagHash(),
                inst.getCreatedAt(),
                inst.getExpiresAt(),
                inst.getStatus(),
                inst.getSshPort()
        );

        return ResponseEntity.ok(response);
    }

    @ExceptionHandler(EnvironmentStartException.class)
    public ResponseEntity<Map<String, String>> handleStartFailure(EnvironmentStartException error) {
        return ResponseEntity.status(error.getStatus()).body(Map.of("error", error.getUserMessage()));
    }

    @GetMapping("/instance/{instanceId}/terminal")
    public ResponseEntity<?> terminalTarget(Authentication auth, @PathVariable String instanceId) {
        var target = envService.getTerminalTarget(auth.getName(), instanceId);
        if (target == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(target);
    }

    // 2) Optional: Get instance status
    @GetMapping("/instance/{instanceId}")
    public ResponseEntity<?> getInstance(Authentication auth, @PathVariable String instanceId) {
        var inst = envService.getInstance(auth.getName(), instanceId);
        if (inst == null) {
            return ResponseEntity.notFound().build();
        }

        ChallengeInstanceResponse response = new ChallengeInstanceResponse(
                inst.getInstanceId(),
                inst.getUsername(),
                inst.getChallengeId(),
                inst.getContainerName(),
                inst.getFlagHash(),
                inst.getCreatedAt(),
                inst.getExpiresAt(),
                inst.getStatus(),
                inst.getSshPort()
        );

        return ResponseEntity.ok(response);
    }

    // 2a) The caller's running instance for a challenge (survives page reload).
    @GetMapping("/active/{challengeId}")
    public ResponseEntity<?> getActiveInstance(Authentication auth, @PathVariable String challengeId) {
        var inst = envService.getActiveInstance(auth.getName(), challengeId);
        if (inst == null) {
            return ResponseEntity.noContent().build();
        }

        ChallengeInstanceResponse response = new ChallengeInstanceResponse(
                inst.getInstanceId(),
                inst.getUsername(),
                inst.getChallengeId(),
                inst.getContainerName(),
                inst.getFlagHash(),
                inst.getCreatedAt(),
                inst.getExpiresAt(),
                inst.getStatus(),
                inst.getSshPort()
        );

        return ResponseEntity.ok(response);
    }

    // 3) Optional: Stop environment
    @PostMapping("/stop/{instanceId}")
    public ResponseEntity<?> stopInstance(Authentication auth, @PathVariable String instanceId) {
        EnvironmentService.StopResult result = envService.stopEnvironment(auth.getName(), instanceId);

        if (!result.accessible()) {
            return ResponseEntity.notFound().build();
        }

        Map<String, Object> response = new java.util.HashMap<>();
        response.put("accessible", result.accessible());
        response.put("dockerStopped", result.dockerStopped());
        response.put("portReleased", result.portReleased());
        response.put("success", result.dockerStopped() && result.portReleased());

        if (result.errorMessage() != null) {
            response.put("error", result.errorMessage());
        }

        return ResponseEntity.ok(response);
    }
    // 4) Build and start challenge environment
    @PostMapping("/build/{challengeId}")
    public ResponseEntity<?> buildAndStartChallenge(
            Authentication auth,
            @PathVariable String challengeId) {

        String username = auth.getName();

        try {
            ChallengeInstanceEntity inst = envService.buildAndStartChallenge(username, challengeId);

            ChallengeInstanceResponse response = new ChallengeInstanceResponse(
                    inst.getInstanceId(),
                    inst.getUsername(),
                    inst.getChallengeId(),
                    inst.getContainerName(),
                    inst.getFlagHash(),
                    inst.getCreatedAt(),
                    inst.getExpiresAt(),
                    inst.getStatus(),
                    inst.getSshPort()
            );

            return ResponseEntity.ok(response);

        } catch (EnvironmentStartException e) {
            // User-safe message, deliberately not the raw technical detail.
            logger.error("Build failed for challenge {} by user {}: {}", challengeId, username,
                    e.getMessage(), e);
            return ResponseEntity.status(e.getStatus()).body(Map.of("error", e.getUserMessage()));

        } catch (Exception e) {
            logger.error("Build failed for challenge {} by user {}: {}", challengeId, username,
                    e.getCause() != null ? e.getCause().getMessage() : e.getMessage(), e);
            return ResponseEntity.status(500).body(Map.of(
                    "error", "Something went wrong while starting your environment. Please try again in a few minutes."
            ));
        }
    }
}
