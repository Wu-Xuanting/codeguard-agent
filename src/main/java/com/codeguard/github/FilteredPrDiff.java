package com.codeguard.github;

import java.util.List;

public record FilteredPrDiff(
        String owner,
        String repo,
        int prNumber,
        List<PrFileChange> keptFiles,
        List<SkippedFile> skippedFiles,
        boolean truncatedByPageLimit
) {
    public record SkippedFile(String filename, String reason) {
    }

    public int totalAdditions() {
        return keptFiles.stream().mapToInt(PrFileChange::additions).sum();
    }

    public int totalDeletions() {
        return keptFiles.stream().mapToInt(PrFileChange::deletions).sum();
    }
}
