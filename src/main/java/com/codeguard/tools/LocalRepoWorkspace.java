package com.codeguard.tools;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * 基于本地隔离目录的只读代码工作区实现：
 * 统一经 WorkspacePathGuard 校验路径，并对目录条数、搜索命中、单次读行数做硬上限保护。
 */
public class LocalRepoWorkspace implements RepoWorkspace {

    public static final int DEFAULT_MAX_DEPTH = 4;
    public static final int MAX_LIST_RESULTS = 200;
    public static final int MAX_SEARCH_HITS = 50;
    public static final int MAX_READ_LINES = 200;
    private static final long MAX_SEARCHABLE_FILE_BYTES = 1024L * 1024L;
    private static final int MAX_SNIPPET_CHARS = 200;

    private static final Set<String> IGNORED_DIRS = Set.of(
            ".git", "node_modules", "target", "build", "dist", ".idea", ".gradle", "__pycache__"
    );

    private final Path rootPath;

    public LocalRepoWorkspace(Path rootPath) {
        if (rootPath == null || !Files.isDirectory(rootPath)) {
            throw new IllegalArgumentException("Workspace root must be an existing directory: " + rootPath);
        }
        this.rootPath = WorkspacePathGuard.resolveSafe(rootPath, ".");
    }

    @Override
    public Path rootPath() {
        return rootPath;
    }

    @Override
    public FileTreeResult listFiles(String subDir, int maxDepth) {
        Path baseDir = WorkspacePathGuard.resolveSafe(rootPath, subDir);
        if (!Files.exists(baseDir) || !Files.isDirectory(baseDir)) {
            throw new IllegalArgumentException("Directory does not exist: " + subDir);
        }

        int effectiveDepth = maxDepth <= 0 ? DEFAULT_MAX_DEPTH : Math.min(maxDepth, 10);
        List<String> paths = new ArrayList<>();
        boolean[] truncated = {false};

        try {
            Files.walkFileTree(baseDir, Set.of(), effectiveDepth, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(baseDir) && isIgnoredDir(dir)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (paths.size() >= MAX_LIST_RESULTS) {
                        truncated[0] = true;
                        return FileVisitResult.TERMINATE;
                    }
                    paths.add(toUnixRelative(file));
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to list files under " + subDir, e);
        }

        paths.sort(Comparator.naturalOrder());
        return new FileTreeResult(List.copyOf(paths), truncated[0]);
    }

    @Override
    public SearchResult searchCode(String keyword, String subDir) {
        if (keyword == null || keyword.isBlank()) {
            throw new IllegalArgumentException("Search keyword must not be blank");
        }
        Path baseDir = WorkspacePathGuard.resolveSafe(rootPath, subDir);
        if (!Files.exists(baseDir)) {
            throw new IllegalArgumentException("Search path does not exist: " + subDir);
        }

        List<SearchHit> hits = new ArrayList<>();
        boolean[] truncated = {false};

        try {
            Files.walkFileTree(baseDir, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(baseDir) && isIgnoredDir(dir)) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (hits.size() >= MAX_SEARCH_HITS) {
                        truncated[0] = true;
                        return FileVisitResult.TERMINATE;
                    }
                    if (!attrs.isRegularFile() || attrs.size() > MAX_SEARCHABLE_FILE_BYTES || isBinaryFile(file)) {
                        return FileVisitResult.CONTINUE;
                    }
                    searchInFile(file, keyword, hits, truncated);
                    return truncated[0] ? FileVisitResult.TERMINATE : FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to search code for keyword: " + keyword, e);
        }

        return new SearchResult(List.copyOf(hits), truncated[0]);
    }

    @Override
    public FileSliceResult readFileLines(String relativePath, int startLine, int endLine) {
        if (relativePath == null || relativePath.isBlank()) {
            throw new IllegalArgumentException("relativePath must not be blank");
        }
        Path file = WorkspacePathGuard.resolveSafe(rootPath, relativePath);
        if (!Files.exists(file) || !Files.isRegularFile(file)) {
            throw new IllegalArgumentException("File does not exist: " + relativePath);
        }
        if (isBinaryFile(file)) {
            throw new IllegalArgumentException("Cannot read binary file as text: " + relativePath);
        }

        List<String> allLines;
        try {
            allLines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to read file: " + relativePath, e);
        }

        int totalLines = allLines.size();
        if (totalLines == 0) {
            return new FileSliceResult(toUnixRelative(file), 1, 0, 0, false, "");
        }

        int safeStart = Math.max(1, startLine);
        if (safeStart > totalLines) {
            throw new IllegalArgumentException(
                    "startLine " + safeStart + " exceeds total lines (" + totalLines + ") in " + relativePath);
        }

        int requestedEnd = endLine < safeStart ? (safeStart + MAX_READ_LINES - 1) : endLine;
        int cappedEnd = Math.min(requestedEnd, safeStart + MAX_READ_LINES - 1);
        boolean truncatedByLineLimit = requestedEnd > cappedEnd && cappedEnd < totalLines;
        int actualEnd = Math.min(cappedEnd, totalLines);

        StringBuilder sb = new StringBuilder();
        for (int lineNum = safeStart; lineNum <= actualEnd; lineNum++) {
            sb.append(lineNum).append(" | ").append(allLines.get(lineNum - 1));
            if (lineNum < actualEnd) {
                sb.append('\n');
            }
        }

        return new FileSliceResult(
                toUnixRelative(file),
                safeStart,
                actualEnd,
                totalLines,
                truncatedByLineLimit,
                sb.toString()
        );
    }

    private void searchInFile(Path file, String keyword, List<SearchHit> hits, boolean[] truncated) {
        List<String> lines;
        try {
            lines = Files.readAllLines(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            return;
        }
        String relPath = toUnixRelative(file);
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.contains(keyword)) {
                if (hits.size() >= MAX_SEARCH_HITS) {
                    truncated[0] = true;
                    return;
                }
                String snippet = line.trim();
                if (snippet.length() > MAX_SNIPPET_CHARS) {
                    snippet = snippet.substring(0, MAX_SNIPPET_CHARS) + "...";
                }
                hits.add(new SearchHit(relPath, i + 1, snippet));
            }
        }
    }

    private boolean isIgnoredDir(Path dir) {
        Path name = dir.getFileName();
        return name != null && IGNORED_DIRS.contains(name.toString());
    }

    private boolean isBinaryFile(Path file) {
        byte[] buffer = new byte[4096];
        try (InputStream in = Files.newInputStream(file)) {
            int read = in.read(buffer);
            for (int i = 0; i < read; i++) {
                if (buffer[i] == 0) {
                    return true;
                }
            }
            return false;
        } catch (IOException e) {
            return true;
        }
    }

    private String toUnixRelative(Path path) {
        return rootPath.relativize(path).toString().replace('\\', '/');
    }
}
