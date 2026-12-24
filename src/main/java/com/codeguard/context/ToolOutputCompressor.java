package com.codeguard.context;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 超长工具输出压缩器（三段式：头部上下文 + 中段关键异常/堆栈提取 + 尾部最终汇总）：
 * 压缩几千行单测/构建日志，大幅节省 Token 同时不丢关键报错堆栈。
 */
@Component
public class ToolOutputCompressor {

    public static final int DEFAULT_MAX_CHARS = 4000;
    private static final int MAX_EXTRACTED_ERROR_LINES = 40;
    private static final Pattern ERROR_LINE_PATTERN = Pattern.compile(
            "(?i)(exception|error|caused by:|assertionerror|failed|failure|stacktrace|panic|fatal|^\\s*at\\s+[a-z0-9_$.]+\\()"
    );

    public String compress(String rawOutput) {
        return compress(rawOutput, DEFAULT_MAX_CHARS);
    }

    public String compress(String rawOutput, int maxChars) {
        if (rawOutput == null || rawOutput.length() <= maxChars || maxChars < 200) {
            return rawOutput == null ? "" : rawOutput;
        }

        int headBudget = (int) (maxChars * 0.25);
        int tailBudget = (int) (maxChars * 0.35);
        int middleBudget = maxChars - headBudget - tailBudget;

        String head = rawOutput.substring(0, headBudget);
        int tailStart = Math.max(headBudget, rawOutput.length() - tailBudget);
        String tail = rawOutput.substring(tailStart);
        String middle = rawOutput.substring(headBudget, tailStart);

        List<String> keyLines = extractKeyErrorLines(middle, middleBudget);
        int omittedChars = middle.length();

        StringBuilder sb = new StringBuilder(maxChars + 256);
        sb.append(head).append('\n');
        sb.append("\n... [COMPRESSED by CodeGuard: middle section ")
                .append(omittedChars).append(" chars reduced");

        if (keyLines.isEmpty()) {
            sb.append(", no error/stacktrace patterns found] ...\n\n");
        } else {
            sb.append(", preserved ").append(keyLines.size()).append(" key error/stacktrace lines] ...\n");
            for (String line : keyLines) {
                sb.append(line).append('\n');
            }
            sb.append("... [END OF EXTRACTED ERRORS] ...\n\n");
        }

        sb.append(tail);
        return sb.toString();
    }

    private List<String> extractKeyErrorLines(String middle, int budgetChars) {
        if (middle.isBlank() || budgetChars <= 0) {
            return List.of();
        }
        String[] lines = middle.replace("\r\n", "\n").split("\n");
        Set<String> uniqueLines = new LinkedHashSet<>();
        List<String> selected = new ArrayList<>();
        int usedChars = 0;

        for (String line : lines) {
            if (selected.size() >= MAX_EXTRACTED_ERROR_LINES) {
                break;
            }
            if (!ERROR_LINE_PATTERN.matcher(line).find()) {
                continue;
            }
            String trimmed = line.length() > 240 ? line.substring(0, 240) + "..." : line;
            if (!uniqueLines.add(trimmed)) {
                continue;
            }
            if (usedChars + trimmed.length() + 1 > budgetChars) {
                break;
            }
            selected.add(trimmed);
            usedChars += trimmed.length() + 1;
        }
        return selected;
    }
}
