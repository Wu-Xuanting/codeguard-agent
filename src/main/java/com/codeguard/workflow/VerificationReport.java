package com.codeguard.workflow;

import com.codeguard.review.ReviewFinding;

import java.util.List;

/**
 * Verifier 确定性核验报告：
 * 将通过真实文件/行号校验的缺陷与被拦截的幻觉缺陷清晰分离，
 * Day 8 将基于 rejectedFindings 驱动定向补证重执行循环。
 */
public record VerificationReport(
        List<ReviewFinding> verifiedFindings,
        List<RejectedFinding> rejectedFindings
) {
    public VerificationReport {
        verifiedFindings = verifiedFindings == null ? List.of() : List.copyOf(verifiedFindings);
        rejectedFindings = rejectedFindings == null ? List.of() : List.copyOf(rejectedFindings);
    }

    public record RejectedFinding(ReviewFinding finding, String reason) {
    }
}
