package at.fhtw.ctfbackend.dto;

public record LeaderboardEntry(String username, Long solveCount, Long totalPoints) {}
