package com.codeguard.review;

import com.codeguard.core.ReviewTask;
import com.codeguard.github.FilteredPrDiff;
import com.codeguard.github.PrFileChange;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SinglePassReviewEngineTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    private ReviewTask sampleTask() {
        return new ReviewTask("del-1", "acme", "demo", 12, "opened", "head123", "base123", "Fix null check");
    }

    private FilteredPrDiff sampleDiff() {
        return new FilteredPrDiff(
                "acme", "demo", 12,
                List.of(new PrFileChange("src/UserService.java", "modified", 3, 1, 4, "@@ -10,2 +10,3 @@\n+user.getName().trim();", null, false)),
                List.of(new FilteredPrDiff.SkippedFile("package-lock.json", "IGNORED_PATH")),
                false
        );
    }

    @Test
    void review_shouldShortCircuitWhenNoReviewableFiles() {
        ChatModel chatModel = mock(ChatModel.class);
        SinglePassReviewEngine engine = new SinglePassReviewEngine(ChatClient.builder(chatModel), objectMapper);

        FilteredPrDiff emptyDiff = new FilteredPrDiff(
                "acme", "demo", 12,
                List.of(),
                List.of(new FilteredPrDiff.SkippedFile("yarn.lock", "IGNORED_PATH")),
                false
        );

        ReviewResult result = engine.review(sampleTask(), emptyDiff);

        assertThat(result.findings()).isEmpty();
        assertThat(result.metrics().totalTokens()).isZero();
        assertThat(result.metrics().model()).isEqualTo("none");
        verify(chatModel, never()).call(any(Prompt.class));
    }

    @Test
    void review_shouldParseValidJsonAndRecordTokenMetrics() {
        String json = """
                {
                  "summary": "发现 1 处空指针风险",
                  "findings": [
                    {
                      "file": "src/UserService.java",
                      "line": 12,
                      "severity": "HIGH",
                      "category": "bug",
                      "title": "未判空直接调用 trim()",
                      "description": "user.getName() 可能为 null，直接调用 trim 会抛出 NullPointerException",
                      "suggestion": "先判空或使用 Objects.requireNonNullElse"
                    }
                  ]
                }
                """;
        ChatModel chatModel = mockChatModelReturning(json, "deepseek-chat", 120, 45, 165);
        SinglePassReviewEngine engine = new SinglePassReviewEngine(ChatClient.builder(chatModel), objectMapper);

        ReviewResult result = engine.review(sampleTask(), sampleDiff());

        assertThat(result.summary()).isEqualTo("发现 1 处空指针风险");
        assertThat(result.findings()).hasSize(1);
        ReviewFinding finding = result.findings().get(0);
        assertThat(finding.file()).isEqualTo("src/UserService.java");
        assertThat(finding.line()).isEqualTo(12);
        assertThat(finding.severity()).isEqualTo(ReviewSeverity.HIGH);

        assertThat(result.metrics().engine()).isEqualTo("single-pass");
        assertThat(result.metrics().model()).isEqualTo("deepseek-chat");
        assertThat(result.metrics().promptTokens()).isEqualTo(120);
        assertThat(result.metrics().completionTokens()).isEqualTo(45);
        assertThat(result.metrics().totalTokens()).isEqualTo(165);
    }

    @Test
    void review_shouldStripMarkdownFenceFallback() {
        String wrappedJson = """
                ```json
                {
                  "summary": "代码逻辑清晰",
                  "findings": []
                }
                ```
                """;
        ChatModel chatModel = mockChatModelReturning(wrappedJson, "deepseek-chat", 80, 20, 100);
        SinglePassReviewEngine engine = new SinglePassReviewEngine(ChatClient.builder(chatModel), objectMapper);

        ReviewResult result = engine.review(sampleTask(), sampleDiff());

        assertThat(result.summary()).isEqualTo("代码逻辑清晰");
        assertThat(result.findings()).isEmpty();
    }

    @Test
    void review_shouldThrowReviewParseExceptionOnInvalidJson() {
        ChatModel chatModel = mockChatModelReturning("sorry I cannot return json", "deepseek-chat", 50, 10, 60);
        SinglePassReviewEngine engine = new SinglePassReviewEngine(ChatClient.builder(chatModel), objectMapper);

        assertThatThrownBy(() -> engine.review(sampleTask(), sampleDiff()))
                .isInstanceOf(ReviewParseException.class)
                .hasMessageContaining("Failed to parse LLM JSON response");
    }

    private ChatModel mockChatModelReturning(String text, String model, int promptTokens, int completionTokens, int totalTokens) {
        ChatModel chatModel = mock(ChatModel.class);
        ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                .model(model)
                .usage(new DefaultUsage(promptTokens, completionTokens, totalTokens))
                .build();
        ChatResponse response = new ChatResponse(List.of(new Generation(new AssistantMessage(text))), metadata);
        when(chatModel.call(any(Prompt.class))).thenReturn(response);
        return chatModel;
    }
}
