package com.codeguard.workflow;

import com.codeguard.review.ReviewFinding;

import java.util.List;

/**
 * 单个 Analyzer 子任务的执行产出与 Token 账单。
 */
public record SubTaskAnalysisResult(
        String subTaskId,
        String summary,
        List<ReviewFinding> findings,
        String model,
        long latencyMs,
        int promptTokens,
        int completionTokens,
        int totalTokens,
        String workerThreadName
) {
    public SubTaskAnalysisResult {
        findings = findings == null ? List.of() : List.copyOf(findings);
    }
}
