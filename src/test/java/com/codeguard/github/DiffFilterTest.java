package com.codeguard.github;

import com.codeguard.config.CodeguardProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DiffFilterTest {

    private DiffFilter diffFilter;

    @BeforeEach
    void setUp() {
        CodeguardProperties props = new CodeguardProperties(
                null,
                null,
                null,
                new CodeguardProperties.DiffProperties(
                        20,
                        List.of("package-lock.json", "yarn.lock"),
                        List.of(".min.js", ".png"),
                        List.of("dist/", "target/")
                )
        );
        diffFilter = new DiffFilter(props);
    }

    @Test
    void filter_shouldKeepValidSourceFilesAndSkipLockBinaryAndGenerated() {
        List<PrFileChange> files = List.of(
                new PrFileChange("src/Main.java", "modified", 5, 1, 6, "@@ -1 +1 @@\n+ok", null, false),
                new PrFileChange("frontend/package-lock.json", "modified", 100, 50, 150, "+lock", null, false),
                new PrFileChange("assets/logo.png", "added", 0, 0, 0, null, null, false),
                new PrFileChange("dist/bundle.js", "modified", 10, 0, 10, "+gen", null, false),
                new PrFileChange("docs/large.bin", "modified", 0, 0, 0, null, null, false)
        );

        FilteredPrDiff result = diffFilter.filter("acme", "demo", 7, files, false);

        assertThat(result.keptFiles()).hasSize(1);
        assertThat(result.keptFiles().get(0).filename()).isEqualTo("src/Main.java");
        assertThat(result.keptFiles().get(0).truncated()).isFalse();

        assertThat(result.skippedFiles())
                .extracting(FilteredPrDiff.SkippedFile::filename, FilteredPrDiff.SkippedFile::reason)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("frontend/package-lock.json", DiffFilter.REASON_IGNORED_PATH),
                        org.assertj.core.groups.Tuple.tuple("assets/logo.png", DiffFilter.REASON_IGNORED_PATH),
                        org.assertj.core.groups.Tuple.tuple("dist/bundle.js", DiffFilter.REASON_IGNORED_PATH),
                        org.assertj.core.groups.Tuple.tuple("docs/large.bin", DiffFilter.REASON_NO_PATCH)
                );
    }

    @Test
    void filter_shouldTruncateOverlongPatchWithMarker() {
        String longPatch = "+" + "a".repeat(30);
        PrFileChange file = new PrFileChange("src/Big.java", "modified", 30, 0, 30, longPatch, null, false);

        FilteredPrDiff result = diffFilter.filter("acme", "demo", 8, List.of(file), false);

        assertThat(result.keptFiles()).hasSize(1);
        PrFileChange kept = result.keptFiles().get(0);
        assertThat(kept.truncated()).isTrue();
        assertThat(kept.patch()).endsWith(DiffFilter.TRUNCATED_MARKER);
        assertThat(kept.patch()).startsWith(longPatch.substring(0, 20));
    }
}
