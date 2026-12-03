package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.entity.ChallengeEntity;
import at.fhtw.ctfbackend.entity.UserEntity;
import at.fhtw.ctfbackend.repository.ChallengeRepository;
import at.fhtw.ctfbackend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

@SpringBootTest(properties = "JWT_SECRET=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
@ActiveProfiles("test")
class ConcurrentSolveTest {

    @Autowired private FlagService flags;
    @Autowired private UserRepository users;
    @Autowired private ChallengeRepository challenges;

    @Test
    void simultaneousSubmissionsAwardPointsOnce() throws Exception {
        String player = "concurrent-solve-player";
        String challenge = "concurrent-solve-challenge";
        users.save(UserEntity.builder().username(player).build());
        challenges.save(ChallengeEntity.builder().id(challenge).title("Concurrency fixture").points(120).build());
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await();
                return flags.recordSolve(player, challenge);
            });
            var second = executor.submit(() -> {
                start.await();
                return flags.recordSolve(player, challenge);
            });
            start.countDown();
            assertNotEquals(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        }
        assertEquals(1, flags.getSolveCountForChallenge(challenge));
        assertEquals(120, flags.getPointsEarned(player, challenge));
    }
}
