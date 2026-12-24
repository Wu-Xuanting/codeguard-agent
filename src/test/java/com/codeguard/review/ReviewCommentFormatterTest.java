package com.codeguard.review;

import com.codeguard.core.ReviewTask;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ReviewCommentFormatterTest {

    private final ReviewCommentFormatter formatter = new ReviewCommentFormatter();

    private ReviewTask sampleTask() {
        return new ReviewTask("del-2", "acme", "demo", 99, "opened", "abc", "def", "Update auth");
    }

    @Test
    void format_shouldRenderLgtmWhenNoFindings() {
        ReviewResult result = new ReviewResult(
                "未发现问题",
                List.of(),
                new ReviewMetrics("single-pass", "deepseek-chat", 850, 200, 30, 230)
        );

        String markdown = formatter.format(sampleTask(), result);

        assertThat(markdown).contains("acme/demo#99");
        assertThat(markdown).contains("deepseek-chat");
        assertThat(markdown).contains("230");
        assertThat(markdown).contains("LGTM");
    }

    @Test
    void format_shouldRenderFindingsList() {
        ReviewFinding finding = new ReviewFinding(
                "src/Auth.java", 45, ReviewSeverity.CRITICAL, "security",
                "SQL 拼接注入风险", "直接拼接用户输入到 SQL", "改用 PreparedStatement 占位符"
        );
        ReviewResult result = new ReviewResult(
                "存在严重安全缺陷",
                List.of(finding),
                new ReviewMetrics("single-pass", "deepseek-chat", 1200, 300, 80, 380)
        );

        String markdown = formatter.format(sampleTask(), result);

        assertThat(markdown).contains("[CRITICAL]");
        assertThat(markdown).contains("src/Auth.java:45");
        assertThat(markdown).contains("SQL 拼接注入风险");
        assertThat(markdown).contains("PreparedStatement");
    }
}
