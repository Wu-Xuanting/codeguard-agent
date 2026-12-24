package com.codeguard.tools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WorkspacePathGuardTest {

    @TempDir
    Path tempDir;

    @Test
    void resolveSafe_shouldAllowValidRelativePaths() throws Exception {
        Path nested = tempDir.resolve("src/main/App.java");
        Files.createDirectories(nested.getParent());
        Files.writeString(nested, "class App {}");

        Path resolvedRoot = WorkspacePathGuard.resolveSafe(tempDir, ".");
        Path resolvedFile = WorkspacePathGuard.resolveSafe(tempDir, "src/main/App.java");

        assertThat(resolvedRoot).isEqualTo(tempDir.toRealPath());
        assertThat(resolvedFile).isEqualTo(nested.toRealPath());
    }

    @Test
    void resolveSafe_shouldBlockTraversalAndAbsolutePaths() {
        assertThatThrownBy(() -> WorkspacePathGuard.resolveSafe(tempDir, "../../.env"))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("Path traversal blocked");

        assertThatThrownBy(() -> WorkspacePathGuard.resolveSafe(tempDir, "src/../../secret.txt"))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("Path traversal blocked");

        Path absolute = tempDir.toAbsolutePath().resolve("other.txt");
        assertThatThrownBy(() -> WorkspacePathGuard.resolveSafe(tempDir, absolute.toString()))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("Absolute paths are not allowed");

        assertThatThrownBy(() -> WorkspacePathGuard.resolveSafe(tempDir, "src/\0bad.java"))
                .isInstanceOf(SecurityException.class);
    }
}
