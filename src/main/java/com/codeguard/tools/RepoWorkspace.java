package com.codeguard.tools;

import java.nio.file.Path;
import java.util.List;

/**
 * 只读代码工作区抽象（ADR-007）：
 * Day 5 支撑 Agent 按需读码（文件树/搜索/按行切片），
 * Day 10 将直接复用 rootPath() 供 Docker 沙箱只读挂载。
 */
public interface RepoWorkspace {

    Path rootPath();

    FileTreeResult listFiles(String subDir, int maxDepth);

    SearchResult searchCode(String keyword, String subDir);

    FileSliceResult readFileLines(String relativePath, int startLine, int endLine);

    record FileTreeResult(List<String> paths, boolean truncated) {
    }

    record SearchHit(String file, int line, String snippet) {
    }

    record SearchResult(List<SearchHit> hits, boolean truncated) {
    }

    record FileSliceResult(
            String file,
            int startLine,
            int endLine,
            int totalLines,
            boolean truncatedByLineLimit,
            String numberedContent
    ) {
    }
}
