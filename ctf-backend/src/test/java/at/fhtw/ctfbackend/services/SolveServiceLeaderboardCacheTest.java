package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.dto.LeaderboardEntry;
import at.fhtw.ctfbackend.repository.ChallengeRepository;
import at.fhtw.ctfbackend.repository.SolveRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SolveServiceLeaderboardCacheTest {

    @Mock private SolveRepository solveRepository;
    @Mock private ChallengeRepository challengeRepository;
    @Mock private UserService userService;
    @Mock private StringRedisTemplate redis;
    @Mock private ValueOperations<String, String> valueOperations;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final LeaderboardEntry entry =
            new LeaderboardEntry("alice", "Alice Adams", 3L, 100L);

    private SolveService service(boolean cacheEnabled) {
        return new SolveService(solveRepository, challengeRepository, userService,
                redis, objectMapper, cacheEnabled);
    }

    @Test
    void disabledCacheNeverTouchesRedis() {
        when(solveRepository.findLeaderboard(any(Pageable.class))).thenReturn(List.of(entry));

        assertEquals(List.of(entry), service(false).getLeaderboard(100));
        verifyNoInteractions(redis);
    }

    @Test
    void nonScoreboardLimitBypassesTheCache() {
        when(solveRepository.findLeaderboard(any(Pageable.class))).thenReturn(List.of(entry));

        assertEquals(List.of(entry), service(true).getLeaderboard(10));
        verifyNoInteractions(redis);
    }

    @Test
    void cachedLeaderboardSkipsTheDatabase() throws Exception {
        when(redis.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString()))
                .thenReturn(objectMapper.writeValueAsString(List.of(entry)));

        assertEquals(List.of(entry), service(true).getLeaderboard(100));
        verifyNoInteractions(solveRepository);
    }

    @Test
    void redisFailureFallsBackToTheDatabase() {
        when(redis.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString()))
                .thenThrow(new RedisConnectionFailureException("down"));
        when(solveRepository.findLeaderboard(any(Pageable.class))).thenReturn(List.of(entry));

        assertEquals(List.of(entry), service(true).getLeaderboard(100));
        verify(solveRepository).findLeaderboard(any(Pageable.class));
    }

    @Test
    void cacheMissStoresTheDatabaseResultForThirtySeconds() {
        when(redis.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.get(anyString())).thenReturn(null);
        when(solveRepository.findLeaderboard(any(Pageable.class))).thenReturn(List.of(entry));

        assertEquals(List.of(entry), service(true).getLeaderboard(100));
        verify(valueOperations).set(anyString(), anyString(), eq(Duration.ofSeconds(30)));
    }
}
