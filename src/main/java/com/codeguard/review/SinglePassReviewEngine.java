package com.codeguard.review;

import com.codeguard.core.ReviewTask;
import com.codeguard.github.FilteredPrDiff;
import com.codeguard.github.PrFileChange;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Layer 1 单轮基线审查引擎（Baseline）：
 * 直接把清洗后的 PR Diff 一次喂给 DeepSeek，输出结构化 JSON 审查报告并记录耗时与 Token 消耗。
 */
@Component
@ConditionalOnProperty(name = "codeguard.review.engine", havingValue = "single-pass", matchIfMissing = true)
public class SinglePassReviewEngine implements ReviewEngine {

    private static final Logger log = LoggerFactory.getLogger(SinglePassReviewEngine.class);
    private static final String ENGINE_NAME = "single-pass";

    private static final String SYSTEM_PROMPT = """
            You are a senior backend & security code reviewer.
            Review the provided GitHub Pull Request diff and identify real bugs, security vulnerabilities,
            concurrency hazards, resource leaks, or logic defects.
            Avoid nitpicking code style unless it causes a concrete defect.
            If a file patch ends with "[TRUNCATED by CodeGuard]", do NOT report syntax errors caused by truncation.

            You MUST respond with a single valid JSON object matching this exact schema (no markdown, no extra prose):
            {
              "summary": "Brief overall assessment in Chinese (1-2 sentences)",
              "findings": [
                {
                  "file": "exact file path from diff",
                  "line": 42,
                  "severity": "CRITICAL | HIGH | MEDIUM | LOW",
                  "category": "bug | security | concurrency | performance | reliability | maintainability",
                  "title": "Short issue title in Chinese",
                  "description": "Concrete explanation of what goes wrong and why",
                  "suggestion": "Actionable fix suggestion"
                }
              ]
            }
            If no concrete issues are found, return an empty "findings" array.
            """;

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;

    public SinglePassReviewEngine(ChatClient.Builder chatClientBuilder, ObjectMapper objectMapper) {
        this.chatClient = chatClientBuilder.build();
        this.objectMapper = objectMapper;
    }

    @Override
    public ReviewResult review(ReviewTask task, FilteredPrDiff diff) {
        if (diff.keptFiles().isEmpty()) {
            log.info("Skipping LLM review for {}#{}: no reviewable files after filtering (skipped={})",
                    task.fullRepoName(), task.prNumber(), diff.skippedFiles().size());
            return new ReviewResult(
                    "本次 PR 过滤后无可审查的代码改动（已跳过锁文件/二进制或生成物），跳过模型审查。",
                    List.of(),
                    ReviewMetrics.skipped(ENGINE_NAME)
            );
        }

        String userPrompt = buildUserPrompt(task, diff);
        long startNanos = System.nanoTime();

        ChatResponse response = chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(userPrompt)
                .call()
                .chatResponse();

        long latencyMs = (System.nanoTime() - startNanos) / 1_000_000L;

        String rawContent = extractContent(response);
        LlmReviewPayload parsed = parsePayload(rawContent);
        ReviewMetrics metrics = extractMetrics(response, latencyMs);

        log.info("SinglePass review completed for {}#{}: findings={}, latencyMs={}, tokens(prompt={}, completion={}, total={})",
                task.fullRepoName(), task.prNumber(),
                parsed.findings() == null ? 0 : parsed.findings().size(),
                metrics.latencyMs(), metrics.promptTokens(), metrics.completionTokens(), metrics.totalTokens());

        return new ReviewResult(
                parsed.summary() == null ? "" : parsed.summary(),
                parsed.findings(),
                metrics
        );
    }

    String buildUserPrompt(ReviewTask task, FilteredPrDiff diff) {
        StringBuilder sb = new StringBuilder();
        sb.append("Repository: ").append(task.fullRepoName()).append('\n');
        sb.append("PR #").append(task.prNumber()).append(": ").append(task.title()).append('\n');
        sb.append("Stats: ").append(diff.keptFiles().size()).append(" reviewable files (+")
                .append(diff.totalAdditions()).append("/-").append(diff.totalDeletions()).append(")\n");

        if (!diff.skippedFiles().isEmpty()) {
            sb.append("Skipped non-reviewable files:\n");
            for (FilteredPrDiff.SkippedFile skipped : diff.skippedFiles()) {
                sb.append("- ").append(skipped.filename()).append(" (").append(skipped.reason()).append(")\n");
            }
        }

        sb.append("\n=== DIFFS ===\n");
        for (PrFileChange file : diff.keptFiles()) {
            sb.append("\n--- File: ").append(file.filename())
                    .append(" (status=").append(file.status())
                    .append(", +").append(file.additions())
                    .append("/-").append(file.deletions())
                    .append(") ---\n");
            sb.append(file.patch()).append('\n');
        }
        return sb.toString();
    }

    String stripMarkdownFence(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
            return trimmed.trim();
        }
        return trimmed;
    }

    private String extractContent(ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            throw new ReviewParseException("LLM returned empty response", null);
        }
        String text = response.getResult().getOutput().getText();
        if (text == null || text.isBlank()) {
            throw new ReviewParseException("LLM returned blank content", null);
        }
        return text;
    }

    private LlmReviewPayload parsePayload(String rawContent) {
        String cleaned = stripMarkdownFence(rawContent);
        try {
            return objectMapper.readValue(cleaned, LlmReviewPayload.class);
        } catch (Exception e) {
            String preview = rawContent.length() > 500 ? rawContent.substring(0, 500) + "..." : rawContent;
            throw new ReviewParseException("Failed to parse LLM JSON response: " + preview, e);
        }
    }

    private ReviewMetrics extractMetrics(ChatResponse response, long latencyMs) {
        String model = "unknown";
        int promptTokens = 0;
        int completionTokens = 0;
        int totalTokens = 0;

        if (response != null && response.getMetadata() != null) {
            if (response.getMetadata().getModel() != null) {
                model = response.getMetadata().getModel();
            }
            Usage usage = response.getMetadata().getUsage();
            if (usage != null) {
                promptTokens = usage.getPromptTokens() == null ? 0 : usage.getPromptTokens();
                completionTokens = usage.getCompletionTokens() == null ? 0 : usage.getCompletionTokens();
                totalTokens = usage.getTotalTokens() == null
                        ? (promptTokens + completionTokens)
                        : usage.getTotalTokens();
            }
        }
        return new ReviewMetrics(ENGINE_NAME, model, latencyMs, promptTokens, completionTokens, totalTokens);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record LlmReviewPayload(String summary, List<ReviewFinding> findings) {
    }
}
