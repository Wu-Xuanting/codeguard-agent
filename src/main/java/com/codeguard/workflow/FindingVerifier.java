package com.codeguard.workflow;

import com.codeguard.github.FilteredPrDiff;
import com.codeguard.github.PrFileChange;
import com.codeguard.review.ReviewFinding;
import com.codeguard.tools.RepoWorkspace;
import com.codeguard.tools.WorkspacePathGuard;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 第 3 阶段 Verifier（确定性质检员）：
 * 不靠模型自我评价，直接对照本地真实 RepoWorkspace 核验每条缺陷：
 * 1. 文件路径是否合法且真实存在（防瞎编文件名、防路径穿越）；
 * 2. 行号是否落在 [1, totalLines] 真实区间内（防瞎编行号）。
 */
@Component
public class FindingVerifier {

    public static final String REASON_MISSING_FILE = "MISSING_FILE_PATH";
    public static final String REASON_INVALID_PATH = "INVALID_FILE_PATH";
    public static final String REASON_FILE_NOT_FOUND = "FILE_NOT_FOUND";
    public static final String REASON_LINE_OUT_OF_RANGE = "LINE_OUT_OF_RANGE";

    public VerificationReport verify(
            List<ReviewFinding> candidateFindings,
            RepoWorkspace workspace,
            FilteredPrDiff diff
    ) {
        if (candidateFindings == null || candidateFindings.isEmpty()) {
            return new VerificationReport(List.of(), List.of());
        }

        List<ReviewFinding> verified = new ArrayList<>();
        List<VerificationReport.RejectedFinding> rejected = new ArrayList<>();
        Map<Path, Integer> lineCountCache = new HashMap<>();

        Set<String> diffFileNames = diff == null ? Set.of() : diff.keptFiles().stream()
                .map(PrFileChange::filename)
                .collect(Collectors.toSet());

        for (ReviewFinding finding : candidateFindings) {
            if (finding == null || finding.file() == null || finding.file().isBlank()) {
                rejected.add(new VerificationReport.RejectedFinding(finding, REASON_MISSING_FILE));
                continue;
            }

            if (workspace != null) {
                verifyAgainstWorkspace(finding, workspace.rootPath(), lineCountCache, verified, rejected);
            } else {
                verifyAgainstDiffOnly(finding, diffFileNames, verified, rejected);
            }
        }

        return new VerificationReport(verified, rejected);
    }

    private void verifyAgainstWorkspace(
            ReviewFinding finding,
            Path workspaceRoot,
            Map<Path, Integer> lineCountCache,
            List<ReviewFinding> verified,
            List<VerificationReport.RejectedFinding> rejected
    ) {
        Path resolved;
        try {
            resolved = WorkspacePathGuard.resolveSafe(workspaceRoot, finding.file());
        } catch (SecurityException | IllegalArgumentException e) {
            rejected.add(new VerificationReport.RejectedFinding(finding, REASON_INVALID_PATH));
            return;
        }

        if (!Files.exists(resolved) || !Files.isRegularFile(resolved)) {
            rejected.add(new VerificationReport.RejectedFinding(finding, REASON_FILE_NOT_FOUND));
            return;
        }

        if (finding.line() != null) {
            int totalLines = lineCountCache.computeIfAbsent(resolved, this::countLines);
            if (finding.line() < 1 || finding.line() > totalLines) {
                rejected.add(new VerificationReport.RejectedFinding(
                        finding,
                        REASON_LINE_OUT_OF_RANGE + " (reported=" + finding.line() + ", totalLines=" + totalLines + ")"
                ));
                return;
            }
        }

        verified.add(finding);
    }

    private void verifyAgainstDiffOnly(
            ReviewFinding finding,
            Set<String> diffFileNames,
            List<ReviewFinding> verified,
            List<VerificationReport.RejectedFinding> rejected
    ) {
        if (!diffFileNames.contains(finding.file())) {
            rejected.add(new VerificationReport.RejectedFinding(finding, REASON_FILE_NOT_FOUND));
            return;
        }
        if (finding.line() != null && finding.line() < 1) {
            rejected.add(new VerificationReport.RejectedFinding(finding, REASON_LINE_OUT_OF_RANGE));
            return;
        }
        verified.add(finding);
    }

    private int countLines(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8).size();
        } catch (IOException e) {
            return 0;
        }
    }
}
