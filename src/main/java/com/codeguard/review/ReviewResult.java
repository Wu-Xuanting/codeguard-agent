package com.codeguard.review;

import java.util.List;

public record ReviewResult(
        String summary,
        List<ReviewFinding> findings,
        ReviewMetrics metrics
) {
    public ReviewResult {
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
