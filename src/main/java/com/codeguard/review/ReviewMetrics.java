package com.codeguard.review;

public record ReviewMetrics(
        String engine,
        String model,
        long latencyMs,
        int promptTokens,
        int completionTokens,
        int totalTokens
) {
    public static ReviewMetrics skipped(String engine) {
        return new ReviewMetrics(engine, "none", 0L, 0, 0, 0);
    }
}
