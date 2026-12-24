package com.codeguard.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

/**
 * 暴露给 Spring AI ChatClient 的受控只读代码工具集：
 * 1. listFiles：浏览目录结构
 * 2. searchCode：按关键词定位定义与调用方
 * 3. readFileLines：按行切片精确读码（带真实行号、单次上限 200 行）
 * 所有工具共享 WorkspacePathGuard 围栏，且异常收敛为受控提示文本，绝不向模型泄露宿主机堆栈。
 */
public class ReadonlyCodeTools {

    private final RepoWorkspace workspace;

    public ReadonlyCodeTools(RepoWorkspace workspace) {
        this.workspace = workspace;
    }

    @Tool(description = "List files in the repository under an optional relative directory (e.g. 'src/main'). "
            + "Skips .git, target, node_modules. Returns at most 200 paths.")
    public String listFiles(
            @ToolParam(description = "Relative subdirectory path, or empty/'.' for repository root", required = false)
            String subDir,
            @ToolParam(description = "Max directory depth (1-10, default 4)", required = false)
            Integer maxDepth
    ) {
        try {
            int depth = maxDepth == null ? LocalRepoWorkspace.DEFAULT_MAX_DEPTH : maxDepth;
            RepoWorkspace.FileTreeResult result = workspace.listFiles(subDir, depth);
            if (result.paths().isEmpty()) {
                return "(no files found)";
            }
            StringBuilder sb = new StringBuilder();
            for (String path : result.paths()) {
                sb.append(path).append('\n');
            }
            if (result.truncated()) {
                sb.append("... [TRUNCATED at ").append(LocalRepoWorkspace.MAX_LIST_RESULTS)
                        .append(" files; pass a narrower subDir]");
            }
            return sb.toString().trim();
        } catch (SecurityException | IllegalArgumentException e) {
            return "ERROR: " + e.getMessage();
        }
    }

    @Tool(description = "Search for a literal keyword across text files in the repository. "
            + "Returns matching 'file:line: snippet' entries (max 50 hits). Use this to locate symbol definitions or callers.")
    public String searchCode(
            @ToolParam(description = "Exact keyword, class name, or method name to search for")
            String keyword,
            @ToolParam(description = "Optional relative subdirectory to narrow search scope", required = false)
            String subDir
    ) {
        try {
            RepoWorkspace.SearchResult result = workspace.searchCode(keyword, subDir);
            if (result.hits().isEmpty()) {
                return "(no matches for '" + keyword + "')";
            }
            StringBuilder sb = new StringBuilder();
            for (RepoWorkspace.SearchHit hit : result.hits()) {
                sb.append(hit.file()).append(':').append(hit.line()).append(": ").append(hit.snippet()).append('\n');
            }
            if (result.truncated()) {
                sb.append("... [TRUNCATED at ").append(LocalRepoWorkspace.MAX_SEARCH_HITS)
                        .append(" hits; narrow subDir or keyword]");
            }
            return sb.toString().trim();
        } catch (SecurityException | IllegalArgumentException e) {
            return "ERROR: " + e.getMessage();
        }
    }

    @Tool(description = "Read a slice of lines from a repository file with 1-based real line numbers. "
            + "At most 200 lines per call. Use this after searchCode or Diff to inspect full method definitions.")
    public String readFileLines(
            @ToolParam(description = "Relative file path inside the repository, e.g. 'src/main/java/App.java'")
            String relativePath,
            @ToolParam(description = "1-based start line number (inclusive)")
            int startLine,
            @ToolParam(description = "1-based end line number (inclusive, max 200 lines per call)")
            int endLine
    ) {
        try {
            RepoWorkspace.FileSliceResult slice = workspace.readFileLines(relativePath, startLine, endLine);
            StringBuilder sb = new StringBuilder();
            sb.append("File: ").append(slice.file())
                    .append(" (lines ").append(slice.startLine()).append('-').append(slice.endLine())
                    .append(" of ").append(slice.totalLines()).append(")\n");
            sb.append(slice.numberedContent());
            if (slice.truncatedByLineLimit()) {
                sb.append("\n... [TRUNCATED to ").append(LocalRepoWorkspace.MAX_READ_LINES)
                        .append(" lines; call readFileLines with startLine=").append(slice.endLine() + 1)
                        .append(" to continue]");
            }
            return sb.toString();
        } catch (SecurityException | IllegalArgumentException e) {
            return "ERROR: " + e.getMessage();
        }
    }
}
