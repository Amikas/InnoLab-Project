package at.fhtw.ctfbackend.dto;

/** Scoreboard row. displayName already falls back to the username. */
public record LeaderboardEntryDto(
    String username,
    String displayName,
    Long solveCount
) {}
