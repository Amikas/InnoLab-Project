package at.fhtw.ctfbackend.services;

import at.fhtw.ctfbackend.dto.LeaderboardEntry;
import at.fhtw.ctfbackend.dto.SolveResponse;
import at.fhtw.ctfbackend.entity.ChallengeEntity;
import at.fhtw.ctfbackend.entity.Solve;
import at.fhtw.ctfbackend.entity.UserEntity;
import at.fhtw.ctfbackend.repository.ChallengeRepository;
import at.fhtw.ctfbackend.repository.SolveRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SolveService {

    private final SolveRepository solveRepository;
    private final ChallengeRepository challengeRepository;
    private final UserService userService;
    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final boolean scoreboardCacheEnabled;
    private static final String LEADERBOARD_KEY = "ctf:scoreboard:leaderboard:100:v1";
    private static final Duration LEADERBOARD_TTL = Duration.ofSeconds(30);
    private static final TypeReference<List<LeaderboardEntry>> LEADERBOARD_TYPE =
        new TypeReference<>() {};
    private static final Logger logger = LoggerFactory.getLogger(
        SolveService.class
    );

    public SolveService(
        SolveRepository solveRepository,
        ChallengeRepository challengeRepository,
        UserService userService,
        StringRedisTemplate redis,
        ObjectMapper objectMapper,
        @Value("${app.scoreboard-cache.enabled:false}") boolean scoreboardCacheEnabled
    ) {
        this.solveRepository = solveRepository;
        this.challengeRepository = challengeRepository;
        this.userService = userService;
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.scoreboardCacheEnabled = scoreboardCacheEnabled;
    }

    /**
     * Record that a user has solved a challenge
     * @param username The username of the user who solved the challenge
     * @param challengeId The ID of the challenge that was solved
     * @param pointsEarned The points earned for solving the challenge
     * @return true if this is a new solve, false if the user already solved this challenge
     */
    @Transactional
    public boolean recordSolve(
        String username,
        String challengeId,
        int pointsEarned
    ) {
        UserEntity user = userService.getRequiredUser(username);

        if (solveRepository.findByUsernameAndChallengeId(user.getUsername(), challengeId).isPresent()) {
            return false;
        }
        ChallengeEntity challenge = challengeRepository.findById(challengeId)
                .orElseThrow(() -> new IllegalArgumentException("Challenge not found"));
        solveRepository.saveAndFlush(new Solve(user, challenge, pointsEarned));
        return true;
    }

    /**
     * Get all challenges solved by a specific user
     * @param username The username to query
     * @return List of solved challenges with details
     */
    public List<SolveResponse> getSolvedChallengesByUser(String username) {
        UserEntity user = userService.getRequiredUser(username);
        return solveRepository
            .findByUser(user)
            .stream()
            .map(this::toDto)
            .toList();
    }

    /**
     * Get all users who solved a specific challenge
     * @param challengeId The challenge ID to query
     * @return List of solves for the challenge
     */
    public List<SolveResponse> getSolversForChallenge(String challengeId) {
        return solveRepository
            .findByChallengeId(challengeId)
            .stream()
            .map(this::toDto)
            .toList();
    }

    /**
     * Check if a user has solved a specific challenge
     * @param username The username to check
     * @param challengeId The challenge ID to check
     * @return true if the user has solved the challenge, false otherwise
     */
    public boolean hasUserSolvedChallenge(String username, String challengeId) {
        UserEntity user = userService.getRequiredUser(username);
        return solveRepository
            .findByUsernameAndChallengeId(user.getUsername(), challengeId)
            .isPresent();
    }

    /**
     * Get the count of users who solved a specific challenge
     * @param challengeId The challenge ID to query
     * @return Number of users who solved the challenge
     */
    public long getSolveCountForChallenge(String challengeId) {
        return solveRepository.countByChallengeId(challengeId);
    }

    /**
     * Get the count of challenges solved by a specific user
     * @param username The username to query
     * @return Number of challenges solved by the user
     */
    public long getSolveCountForUser(String username) {
        UserEntity user = userService.getRequiredUser(username);
        return solveRepository.countByUser(user);
    }

    /**
     * Get recent solves (for activity feed/leaderboard)
     * @param limit Maximum number of recent solves to return
     * @return List of recent solves
     */
    public List<SolveResponse> getRecentSolves(int limit) {
        Pageable pageable = PageRequest.of(0, Math.clamp(limit, 1, 100));
        return solveRepository
            .findRecentSolves(pageable)
            .stream()
            .map(this::toDto)
            .toList();
    }

    public List<LeaderboardEntry> getLeaderboard(int limit) {
        int clamped = Math.clamp(limit, 1, 100);
        // Cache only the scoreboard's fixed-size request; arbitrary limits never
        // create keys. Native runs leave the cache disabled.
        if (!scoreboardCacheEnabled || clamped != 100) {
            return solveRepository.findLeaderboard(PageRequest.of(0, clamped));
        }

        try {
            String cached = redis.opsForValue().get(LEADERBOARD_KEY);
            if (cached != null) {
                List<LeaderboardEntry> entries = objectMapper.readValue(
                    cached,
                    LEADERBOARD_TYPE
                );
                if (entries != null) {
                    return entries;
                }
            }
        } catch (DataAccessException | JsonProcessingException e) {
            logger.debug(
                "Leaderboard cache read failed; using PostgreSQL ({})",
                e.getClass().getSimpleName()
            );
            return solveRepository.findLeaderboard(PageRequest.of(0, clamped));
        }

        List<LeaderboardEntry> entries = solveRepository.findLeaderboard(
            PageRequest.of(0, clamped)
        );
        try {
            redis
                .opsForValue()
                .set(
                    LEADERBOARD_KEY,
                    objectMapper.writeValueAsString(entries),
                    LEADERBOARD_TTL
                );
        } catch (DataAccessException | JsonProcessingException e) {
            logger.debug(
                "Leaderboard cache write failed ({})",
                e.getClass().getSimpleName()
            );
        }
        return entries;
    }

    /**
     * Get top solvers by number of challenges solved
     * @param limit Maximum number of top solvers to return
     * @return Map of username to solve count
     */
    public Map<String, Long> getTopSolvers(int limit) {
        Pageable pageable = PageRequest.of(0, Math.clamp(limit, 1, 100));
        List<Object[]> results = solveRepository.findTopSolvers(pageable);
        return results
            .stream()
            .collect(
                Collectors.toMap(
                    result -> (String) result[0],
                    result -> (Long) result[1]
                )
            );
    }

    /**
     * Get most solved challenges
     * @param limit Maximum number of challenges to return
     * @return Map of challenge ID to solve count
     */

    public Map<String, Long> getMostSolvedChallenges(int limit) {
        Pageable pageable = PageRequest.of(0, Math.clamp(limit, 1, 100));
        List<Object[]> results = solveRepository.findMostSolvedChallenges(
            pageable
        );
        return results
            .stream()
            .collect(
                Collectors.toMap(
                    result -> (String) result[0],
                    result -> (Long) result[1]
                )
            );
    }

    /**
     * Get solves by category
     * @param category The category to filter by
     * @return List of solves in the specified category
     */
    public List<SolveResponse> getSolvesByCategory(String category) {
        return solveRepository
            .findByCategory(category)
            .stream()
            .map(this::toDto)
            .toList();
    }

    /**
     * Get solves by difficulty
     * @param difficulty The difficulty to filter by
     * @return List of solves with the specified difficulty
     */
    public List<SolveResponse> getSolvesByDifficulty(String difficulty) {
        return solveRepository
            .findByDifficulty(difficulty)
            .stream()
            .map(this::toDto)
            .toList();
    }

    /**
     * Get solves within a time range
     * @param start Start time
     * @param end End time
     * @return List of solves within the time range
     */
    public List<SolveResponse> getSolvesByTimeRange(
        LocalDateTime start,
        LocalDateTime end
    ) {
        return solveRepository
            .findBySolvedAtBetween(start, end)
            .stream()
            .map(this::toDto)
            .toList();
    }

    /**
     * Get the total number of solves in the system
     * @return Total solve count
     */
    public long getTotalSolveCount() {
        return solveRepository.count();
    }

    /**
     * Get the solve record for a specific user and challenge
     * @param username The username
     * @param challengeId The challenge ID
     * @return Optional containing the solve record if it exists
     */
    public Optional<Solve> getSolveRecord(String username, String challengeId) {
        UserEntity user = userService.getRequiredUser(username);
        return solveRepository.findByUserAndChallengeId(user, challengeId);
    }

    public int getPointsEarned(String username, String challengeId) {
        UserEntity user = userService.getRequiredUser(username);
        return solveRepository
            .findByUserAndChallengeId(user, challengeId)
            .map(solve -> solve.getPointsEarned() == null ? 0 : solve.getPointsEarned())
            .orElse(0);
    }

    /**
     * Delete a solve record (for administrative purposes)
     * @param solveId The ID of the solve record to delete
     */
    public void deleteSolve(Long solveId) {
        solveRepository.deleteById(solveId);
    }

    /**
     * Get statistics for a specific challenge
     * @param challengeId The challenge ID
     * @return Map containing various statistics about the challenge
     */
    public Map<String, Object> getChallengeStatistics(String challengeId) {
        Map<String, Object> stats = new HashMap<>();

        long solveCount = getSolveCountForChallenge(challengeId);

        ChallengeEntity challenge = challengeRepository
            .findById(challengeId)
            .orElseThrow(() ->
                new RuntimeException("Challenge not found: " + challengeId)
            );

        stats.put("challengeId", challengeId);
        stats.put("challengeTitle", challenge.getTitle());
        stats.put("solveCount", solveCount);
        stats.put("category", challenge.getCategory());
        stats.put("difficulty", challenge.getDifficulty());
        stats.put("points", challenge.getPoints());
        stats.put("solveRate", "N/A");

        return stats;
    }

    /**
     * Get statistics for a specific user
     * @param username The username
     * @return Map containing various statistics about the user
     */
    public Map<String, Object> getUserStatistics(String username) {
        Map<String, Object> stats = new HashMap<>();

        long totalSolves = getSolveCountForUser(username);
        List<SolveResponse> userSolves = getSolvedChallengesByUser(username);

        stats.put("username", username);
        stats.put("totalSolves", totalSolves);

        int totalPoints = userSolves
            .stream()
            .mapToInt(response -> response.getPointsEarned() == null ? 0 : response.getPointsEarned())
            .sum();
        stats.put("totalPoints", totalPoints);

        stats.put("categoryDistribution", Map.of());
        stats.put("difficultyDistribution", Map.of());

        return stats;
    }

    private SolveResponse toDto(Solve solve) {
        return new SolveResponse(
            solve.getId(),
            solve.getUsername(),
            solve.getChallengeId(),
            solve.getChallengeTitle(),
            solve.getSolvedAt(),
            solve.getPointsEarned()
        );
    }
}
