package at.fhtw.ctfbackend.dto;

/** Scoreboard row. displayName already falls back to the username. */
public record LeaderboardEntry(
    String username,
    String displayName,
    Long solveCount,
    Long totalPoints
) {}
