package com.codeguard.github;

import com.codeguard.config.CodeguardProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@Component
public class DiffFilter {

    public static final String TRUNCATED_MARKER = "\n... [TRUNCATED by CodeGuard]";
    public static final String REASON_NO_PATCH = "NO_PATCH";
    public static final String REASON_IGNORED_PATH = "IGNORED_PATH";

    private final CodeguardProperties.DiffProperties diffProperties;

    public DiffFilter(CodeguardProperties properties) {
        this.diffProperties = properties.diff();
    }

    public FilteredPrDiff filter(
            String owner,
            String repo,
            int prNumber,
            List<PrFileChange> rawFiles,
            boolean truncatedByPageLimit
    ) {
        List<PrFileChange> kept = new ArrayList<>();
        List<FilteredPrDiff.SkippedFile> skipped = new ArrayList<>();

        for (PrFileChange file : rawFiles) {
            String filename = file.filename() == null ? "" : file.filename();
            if (isIgnoredPath(filename)) {
                skipped.add(new FilteredPrDiff.SkippedFile(filename, REASON_IGNORED_PATH));
                continue;
            }
            if (file.patch() == null || file.patch().isBlank()) {
                skipped.add(new FilteredPrDiff.SkippedFile(filename, REASON_NO_PATCH));
                continue;
            }

            if (file.patch().length() > diffProperties.maxPatchChars()) {
                String truncatedPatch = file.patch().substring(0, diffProperties.maxPatchChars()) + TRUNCATED_MARKER;
                kept.add(file.withTruncatedPatch(truncatedPatch));
            } else {
                kept.add(file);
            }
        }

        return new FilteredPrDiff(owner, repo, prNumber, List.copyOf(kept), List.copyOf(skipped), truncatedByPageLimit);
    }

    private boolean isIgnoredPath(String rawPath) {
        String normalized = rawPath.replace('\\', '/');
        String lowerPath = normalized.toLowerCase(Locale.ROOT);
        int lastSlash = normalized.lastIndexOf('/');
        String baseName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;

        for (String ignoredName : diffProperties.ignoredFileNames()) {
            if (baseName.equalsIgnoreCase(ignoredName)) {
                return true;
            }
        }
        for (String ext : diffProperties.ignoredExtensions()) {
            if (lowerPath.endsWith(ext.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        for (String prefix : diffProperties.ignoredPathPrefixes()) {
            String lowerPrefix = prefix.toLowerCase(Locale.ROOT);
            if (lowerPath.startsWith(lowerPrefix) || lowerPath.contains("/" + lowerPrefix)) {
                return true;
            }
        }
        return false;
    }
}
