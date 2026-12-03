package at.fhtw.ctfbackend.repository;

import at.fhtw.ctfbackend.dto.LeaderboardEntry;
import at.fhtw.ctfbackend.entity.Solve;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DataJpaTest
@ActiveProfiles("test")
class SolveRepositoryLeaderboardTest {

    @Autowired
    private SolveRepository solves;

    @Test
    void ranksByEarnedPointsBeforeSolveCountAndBreaksTiesBeforeApplyingTheLimit() {
        solves.saveAll(List.of(
                solve("leaderboard-bob", "a", 50),
                solve("leaderboard-bob", "b", 50),
                solve("leaderboard-alice", "b", 100),
                solve("leaderboard-carol", "a", 50),
                solve("leaderboard-carol", "b", 50),
                solve("leaderboard-dora", "a", 10),
                solve("leaderboard-dora", "b", 10),
                solve("leaderboard-dora", "c", 10)));

        assertEquals(List.of(
                new LeaderboardEntry("leaderboard-bob", 2L, 100L),
                new LeaderboardEntry("leaderboard-carol", 2L, 100L),
                new LeaderboardEntry("leaderboard-alice", 1L, 100L)),
                solves.findLeaderboard(PageRequest.of(0, 3)));
    }

    private Solve solve(String username, String challengeId, int points) {
        Solve solve = new Solve();
        solve.setUsername(username);
        solve.setChallengeId(challengeId);
        solve.setPointsEarned(points);
        return solve;
    }
}
