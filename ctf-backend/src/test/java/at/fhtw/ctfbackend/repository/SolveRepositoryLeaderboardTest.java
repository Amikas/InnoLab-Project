package at.fhtw.ctfbackend.repository;

import at.fhtw.ctfbackend.dto.LeaderboardEntry;
import at.fhtw.ctfbackend.entity.Solve;
import at.fhtw.ctfbackend.entity.UserEntity;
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

    @Autowired
    private UserRepository users;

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
                new LeaderboardEntry("leaderboard-bob", "leaderboard-bob", 2L, 100L),
                new LeaderboardEntry("leaderboard-carol", "leaderboard-carol", 2L, 100L),
                new LeaderboardEntry("leaderboard-alice", "leaderboard-alice", 1L, 100L)),
                solves.findLeaderboard(PageRequest.of(0, 3)));
    }

    @Test
    void usesTheUserDisplayNameWhenTheSolveHasAUser() {
        UserEntity user = users.save(UserEntity.builder()
                .username("leaderboard-named")
                .displayName("Named Player")
                .build());
        Solve solve = solve("leaderboard-named", "a", 100);
        solve.setUser(user);
        solves.save(solve);

        assertEquals(List.of(new LeaderboardEntry(
                        "leaderboard-named", "Named Player", 1L, 100L)),
                solves.findLeaderboard(PageRequest.of(0, 10)));
    }

    private Solve solve(String username, String challengeId, int points) {
        Solve solve = new Solve();
        solve.setUsername(username);
        solve.setChallengeId(challengeId);
        solve.setPointsEarned(points);
        return solve;
    }
}
