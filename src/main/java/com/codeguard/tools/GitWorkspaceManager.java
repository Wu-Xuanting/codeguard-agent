package com.codeguard.tools;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 本地隔离浅克隆工作区管理器（ADR-007）：
 * 仅拉取目标 PR 的单个 Commit/Ref（--depth 1），用完通过 try-with-resources 自动清理临时目录。
 */
@Component
public class GitWorkspaceManager {

    private static final Logger log = LoggerFactory.getLogger(GitWorkspaceManager.class);
    private static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(60);

    public ManagedWorkspace checkoutShallow(String repoUrl, String gitRef) {
        Path tempDir = null;
        try {
            tempDir = Files.createTempDirectory("codeguard-ws-");
            runGit(tempDir, List.of("git", "init", "-q"));
            runGit(tempDir, List.of("git", "remote", "add", "origin", repoUrl));

            String targetRef = (gitRef == null || gitRef.isBlank()) ? "HEAD" : gitRef.trim();
            runGit(tempDir, List.of("git", "fetch", "--depth", "1", "origin", targetRef));
            runGit(tempDir, List.of("git", "checkout", "-q", "--detach", "FETCH_HEAD"));

            log.info("Checked out shallow workspace [repo={}, ref={}, dir={}]", repoUrl, targetRef, tempDir);
            return new ManagedWorkspace(new LocalRepoWorkspace(tempDir), tempDir);
        } catch (Exception e) {
            if (tempDir != null) {
                deleteRecursivelyQuietly(tempDir);
            }
            throw new IllegalStateException("Failed to shallow-checkout repo " + repoUrl + " @ " + gitRef, e);
        }
    }

    public ManagedWorkspace checkoutGithubPr(String owner, String repo, int prNumber, String githubToken) {
        String repoUrl = (githubToken != null && !githubToken.isBlank())
                ? "https://x-access-token:" + githubToken.trim() + "@github.com/" + owner + "/" + repo + ".git"
                : "https://github.com/" + owner + "/" + repo + ".git";
        String prRef = "refs/pull/" + prNumber + "/head";
        return checkoutShallow(repoUrl, prRef);
    }

    private void runGit(Path workingDir, List<String> command) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workingDir.toFile());
        pb.redirectErrorStream(true);
        // 禁止交互式弹出凭证输入框导致进程挂死
        pb.environment().put("GIT_TERMINAL_PROMPT", "0");

        Process process = pb.start();
        StringBuilder output = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                output.append(line).append('\n');
            }
        }

        boolean finished = process.waitFor(DEFAULT_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS);
        if (!finished) {
            process.destroyForcibly();
            throw new IllegalStateException("Git command timed out: " + sanitizeCommand(command));
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException(
                    "Git command failed (exit=" + process.exitValue() + "): " + sanitizeCommand(command)
                            + " -> " + output.toString().trim());
        }
    }

    private String sanitizeCommand(List<String> command) {
        return command.stream()
                .map(arg -> arg.replaceAll("x-access-token:[^@]+@", "x-access-token:***@"))
                .reduce((a, b) -> a + " " + b)
                .orElse("");
    }

    public static void deleteRecursivelyQuietly(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    try {
                        // Windows 上 .git/objects 文件可能带只读属性，删除前清除
                        file.toFile().setWritable(true);
                        Files.deleteIfExists(file);
                    } catch (IOException ignored) {
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
                    try {
                        dir.toFile().setWritable(true);
                        Files.deleteIfExists(dir);
                    } catch (IOException ignored) {
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
        }
    }

    public record ManagedWorkspace(RepoWorkspace workspace, Path tempDir) implements AutoCloseable {
        @Override
        public void close() {
            deleteRecursivelyQuietly(tempDir);
        }
    }
}
