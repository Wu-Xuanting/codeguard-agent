package com.codeguard.tools;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GitWorkspaceManagerTest {

    @TempDir
    Path originRepoDir;

    @Test
    void checkoutShallow_shouldFetchCommitReadFileAndCleanupTempDir() throws Exception {
        // 在本地临时目录构造一个真实 Git 仓库用于零网络集成测试
        run(originRepoDir, List.of("git", "init", "-q"));
        run(originRepoDir, List.of("git", "config", "user.email", "test@codeguard.local"));
        run(originRepoDir, List.of("git", "config", "user.name", "CodeGuard Test"));

        Path src = originRepoDir.resolve("src/Helper.java");
        Files.createDirectories(src.getParent());
        Files.writeString(src, "public class Helper {\n  static int ok() { return 42; }\n}\n");

        run(originRepoDir, List.of("git", "add", "."));
        run(originRepoDir, List.of("git", "commit", "-q", "-m", "initial"));

        GitWorkspaceManager manager = new GitWorkspaceManager();
        Path checkedOutDir;
        try (GitWorkspaceManager.ManagedWorkspace managed =
                     manager.checkoutShallow(originRepoDir.toUri().toString(), "HEAD")) {
            checkedOutDir = managed.tempDir();
            assertThat(Files.isDirectory(checkedOutDir)).isTrue();

            RepoWorkspace.FileSliceResult slice = managed.workspace().readFileLines("src/Helper.java", 1, 5);
            assertThat(slice.numberedContent()).contains("2 |   static int ok() { return 42; }");
        }

        // try-with-resources 退出后临时目录应彻底清理
        assertThat(Files.exists(checkedOutDir)).isFalse();
    }

    private void run(Path dir, List<String> cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true).start();
        int code = p.waitFor();
        assertThat(code).as("Command failed: %s", cmd).isZero();
    }
}
