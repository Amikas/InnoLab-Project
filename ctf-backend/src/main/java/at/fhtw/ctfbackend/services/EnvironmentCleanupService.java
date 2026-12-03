package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.repository.ChallengeInstanceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

@Service
public class EnvironmentCleanupService {

    private static final Logger logger = LoggerFactory.getLogger(EnvironmentCleanupService.class);

    private final ChallengeInstanceRepository instanceRepo;
    private final EnvironmentService envService;

    public EnvironmentCleanupService(ChallengeInstanceRepository instanceRepo,
                                     EnvironmentService envService) {
        this.instanceRepo = instanceRepo;
        this.envService = envService;
    }

    // Run every minute
    @Scheduled(fixedDelay = 60000)
    public void cleanupExpired() {
        Instant now = Instant.now();

        for (var inst : instanceRepo.findByStatusInAndExpiresAtLessThanEqual(List.of("RUNNING", "STARTING"), now)) {
            try {
                envService.cleanupInstance(inst.getInstanceId());
            } catch (RuntimeException e) {
                logger.warn("Could not clean instance {}; will retry", inst.getInstanceId(), e);
            }
        }
    }
}
