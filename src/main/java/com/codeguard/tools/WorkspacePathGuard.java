package com.codeguard.tools;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 路径安全守卫（电子围栏）：
 * 强制约束所有相对路径与符号链接解析后的物理路径必须位于隔离工作区根目录内，
 * 彻底阻断 Prompt 注入诱导的路径穿越攻击（如 ../../.env 或绝对路径）。
 */
public final class WorkspacePathGuard {

    private WorkspacePathGuard() {
    }

    public static Path resolveSafe(Path workspaceRoot, String relativePath) {
        if (workspaceRoot == null) {
            throw new IllegalArgumentException("workspaceRoot must not be null");
        }
        Path normalizedRoot = workspaceRoot.toAbsolutePath().normalize();
        Path realRoot = toRealPathOrFallback(normalizedRoot);

        if (relativePath == null || relativePath.isBlank() || ".".equals(relativePath.trim())) {
            return realRoot;
        }

        String sanitized = relativePath.trim();
        if (sanitized.indexOf('\0') >= 0) {
            throw new SecurityException("Illegal null byte in path");
        }

        Path inputPath = Path.of(sanitized);
        if (inputPath.isAbsolute()) {
            throw new SecurityException("Absolute paths are not allowed: " + relativePath);
        }

        Path candidate = normalizedRoot.resolve(inputPath).normalize();
        if (!candidate.startsWith(normalizedRoot)) {
            throw new SecurityException("Path traversal blocked: " + relativePath);
        }

        if (Files.exists(candidate)) {
            Path realCandidate = toRealPathOrFallback(candidate);
            if (!realCandidate.startsWith(realRoot)) {
                throw new SecurityException("Symlink escape blocked: " + relativePath);
            }
            return realCandidate;
        }
        return candidate;
    }

    private static Path toRealPathOrFallback(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return path.toAbsolutePath().normalize();
        }
    }
}
