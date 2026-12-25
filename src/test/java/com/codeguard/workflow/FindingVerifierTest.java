package com.codeguard.workflow;

import com.codeguard.review.ReviewFinding;
import com.codeguard.review.ReviewSeverity;
import com.codeguard.tools.LocalRepoWorkspace;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FindingVerifierTest {

    @TempDir
    Path tempDir;

    private final FindingVerifier verifier = new FindingVerifier();

    @Test
    void verify_shouldApproveRealFindingsAndRejectHallucinatedFileOrLine() throws Exception {
        Path realFile = tempDir.resolve("src/OrderService.java");
        Files.createDirectories(realFile.getParent());
        Files.writeString(realFile, "line1\nline2\nline3\nline4\nline5\n");

        LocalRepoWorkspace workspace = new LocalRepoWorkspace(tempDir);

        ReviewFinding validFinding = new ReviewFinding(
                "src/OrderService.java", 3, ReviewSeverity.HIGH, "bug", "真实缺陷", "描述", "建议");
        ReviewFinding fakeFileFinding = new ReviewFinding(
                "src/NonExistent.java", 1, ReviewSeverity.HIGH, "bug", "瞎编文件", "描述", "建议");
        ReviewFinding fakeLineFinding = new ReviewFinding(
                "src/OrderService.java", 99, ReviewSeverity.MEDIUM, "bug", "越界行号", "描述", "建议");
        ReviewFinding traversalFinding = new ReviewFinding(
                "../../.env", 1, ReviewSeverity.CRITICAL, "security", "越权路径", "描述", "建议");

        VerificationReport report = verifier.verify(
                List.of(validFinding, fakeFileFinding, fakeLineFinding, traversalFinding),
                workspace,
                null
        );

        assertThat(report.verifiedFindings()).containsExactly(validFinding);
        assertThat(report.rejectedFindings()).hasSize(3);
        assertThat(report.rejectedFindings())
                .extracting(VerificationReport.RejectedFinding::reason)
                .anyMatch(r -> r.equals(FindingVerifier.REASON_FILE_NOT_FOUND))
                .anyMatch(r -> r.startsWith(FindingVerifier.REASON_LINE_OUT_OF_RANGE))
                .anyMatch(r -> r.equals(FindingVerifier.REASON_INVALID_PATH));
    }
}
