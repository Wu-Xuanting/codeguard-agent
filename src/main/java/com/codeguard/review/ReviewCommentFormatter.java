package com.codeguard.review;

import com.codeguard.core.ReviewTask;
import org.springframework.stereotype.Component;

@Component
public class ReviewCommentFormatter {

    public String format(ReviewTask task, ReviewResult result) {
        StringBuilder sb = new StringBuilder();
        sb.append("## CodeGuard-Agent PR Review\n\n");
        sb.append("- **PR**: `").append(task.fullRepoName()).append('#').append(task.prNumber()).append("`\n");
        sb.append("- **Engine**: `").append(result.metrics().engine())
                .append("` | **Model**: `").append(result.metrics().model()).append("`\n");
        sb.append("- **Cost**: `").append(result.metrics().latencyMs()).append(" ms` | **Tokens**: `")
                .append(result.metrics().totalTokens()).append("` (prompt=")
                .append(result.metrics().promptTokens()).append(", completion=")
                .append(result.metrics().completionTokens()).append(")\n\n");

        if (result.summary() != null && !result.summary().isBlank()) {
            sb.append("### 总结\n").append(result.summary()).append("\n\n");
        }

        if (result.findings().isEmpty()) {
            sb.append("### 审查结论\n未发现明显缺陷（LGTM）。\n");
            return sb.toString();
        }

        sb.append("### 发现的问题（共 ").append(result.findings().size()).append(" 条）\n\n");
        int idx = 1;
        for (ReviewFinding finding : result.findings()) {
            String location = finding.line() == null
                    ? finding.file()
                    : finding.file() + ":" + finding.line();
            sb.append(idx++).append(". **[").append(finding.severity()).append("] ")
                    .append(nullSafe(finding.title(), "未命名问题")).append("**\n");
            sb.append("   - **位置**: `").append(nullSafe(location, "unknown")).append("`");
            if (finding.category() != null && !finding.category().isBlank()) {
                sb.append(" (`").append(finding.category()).append("`)");
            }
            sb.append('\n');
            if (finding.description() != null && !finding.description().isBlank()) {
                sb.append("   - **原因**: ").append(finding.description()).append('\n');
            }
            if (finding.suggestion() != null && !finding.suggestion().isBlank()) {
                sb.append("   - **建议**: ").append(finding.suggestion()).append('\n');
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private String nullSafe(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value;
    }
}
