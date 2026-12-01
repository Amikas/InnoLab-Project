package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.dto.LeaderboardEntryDto;
import at.fhtw.ctfbackend.dto.SolveResponse;
import at.fhtw.ctfbackend.entity.Solve;
import at.fhtw.ctfbackend.repository.ChallengeRepository;
import at.fhtw.ctfbackend.repository.SolveRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SolveServiceSnapshotTest {

    @Mock private SolveRepository solveRepository;
    @Mock private ChallengeRepository challengeRepository;
    @Mock private UserService userService;
    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> cache;

    private SolveService solveService;

    @BeforeEach
    void setUp() {
        solveService = new SolveService(solveRepository, challengeRepository, userService,
                redis, new ObjectMapper(), false);
    }

    @Test
    void historyRowsMapFromStoredSnapshotWithoutChallengeLookup() {
        Solve solve = new Solve();
        solve.setId(1L);
        solve.setUsername("if24b120");
        solve.setChallengeId("test-challenge-1780756765716");
        solve.setChallengeTitle("Test Challenge");
        solve.setPointsEarned(100);

        when(solveRepository.findRecentSolves(any(Pageable.class))).thenReturn(List.of(solve));

        List<SolveResponse> result = solveService.getRecentSolves(4);

        assertEquals(1, result.size());
        assertEquals("test-challenge-1780756765716", result.get(0).getChallengeId());
        assertEquals("Test Challenge", result.get(0).getChallengeTitle());
        assertEquals(100, result.get(0).getPointsEarned());
        verifyNoInteractions(challengeRepository, userService);
    }

    @Test
    void scoreboardReadsCachedResultWithoutQueryingPostgres() {
        when(redis.opsForValue()).thenReturn(cache);
        when(cache.get("ctf:scoreboard:top-solvers:100:v2"))
                .thenReturn("[{\"username\":\"alice\",\"displayName\":\"Alice Anderson\",\"solveCount\":4}]");

        assertEquals(leaderboard(), withCache().getTopSolvers(100));
        verifyNoInteractions(solveRepository);
    }

    @Test
    void scoreboardMissCachesDatabaseResultForThirtySeconds() {
        when(redis.opsForValue()).thenReturn(cache);
        stubTopSolvers();

        assertEquals(leaderboard(), withCache().getTopSolvers(100));
        verify(cache).set("ctf:scoreboard:top-solvers:100:v2",
                "[{\"username\":\"alice\",\"displayName\":\"Alice Anderson\",\"solveCount\":4}]",
                Duration.ofSeconds(30));
    }

    @Test
    void scoreboardStillWorksWhenRedisReadFails() {
        when(redis.opsForValue()).thenReturn(cache);
        when(cache.get(anyString())).thenThrow(new RedisConnectionFailureException("Redis is down"));
        stubTopSolvers();

        assertEquals(leaderboard(), withCache().getTopSolvers(100));
        verify(cache, never()).set(anyString(), anyString(), any(Duration.class));
    }

    @Test
    void scoreboardStillWorksWhenRedisWriteFails() {
        when(redis.opsForValue()).thenReturn(cache);
        doThrow(new RedisConnectionFailureException("Redis is down"))
                .when(cache).set(anyString(), anyString(), any(Duration.class));
        stubTopSolvers();

        assertEquals(leaderboard(), withCache().getTopSolvers(100));
    }

    @Test
    void otherLimitsAndDisabledCacheNeverUseRedis() {
        stubTopSolvers();

        assertEquals(leaderboard(), withCache().getTopSolvers(10));
        assertEquals(leaderboard(), solveService.getTopSolvers(100));
        verifyNoInteractions(redis);
    }

    @Test
    void scoreboardFallsBackToUsernameWhenUserRowIsGone() {
        when(solveRepository.findTopSolvers(any(Pageable.class)))
                .thenReturn(List.<Object[]>of(new Object[] {"deleted-user", null, 2L}));

        assertEquals(List.of(new LeaderboardEntryDto("deleted-user", "deleted-user", 2L)),
                solveService.getTopSolvers(10));
    }

    private SolveService withCache() {
        return new SolveService(solveRepository, challengeRepository, userService,
                redis, new ObjectMapper(), true);
    }

    private void stubTopSolvers() {
        when(solveRepository.findTopSolvers(any(Pageable.class)))
                .thenReturn(List.<Object[]>of(new Object[] {"alice", "Alice Anderson", 4L}));
    }

    private List<LeaderboardEntryDto> leaderboard() {
        return List.of(new LeaderboardEntryDto("alice", "Alice Anderson", 4L));
    }
}
