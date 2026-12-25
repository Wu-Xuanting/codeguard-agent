package com.codeguard.workflow;

import com.codeguard.core.ReviewTask;
import com.codeguard.github.PrFileChange;
import com.codeguard.review.ReviewFinding;
import com.codeguard.review.ReviewParseException;
import com.codeguard.skill.SkillLookupTool;
import com.codeguard.skill.SkillRegistry;
import com.codeguard.skill.SkillRouter;
import com.codeguard.tools.ReadonlyCodeTools;
import com.codeguard.tools.RepoWorkspace;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 第 2 阶段 Analyzer（分析员）：
 * 负责单个只读子任务的深度审查，结合按需激活的 Skill 规范与只读读码工具，
 * 强制每个缺陷绑定精确文件路径与真实行号。
 */
@Component
public class SubTaskAnalyzer {

    private static final Logger log = LoggerFactory.getLogger(SubTaskAnalyzer.class);

    private static final String SYSTEM_PROMPT = """
            You are a senior backend & security code reviewer analyzing one focused subtask of a Pull Request.
            You have access to readonly code tools (listFiles, searchCode, readFileLines) and loadReviewSkill.
            Use readFileLines/searchCode whenever you need cross-file definitions or callers instead of guessing.
            Every finding MUST cite an exact existing repository file path and real 1-based line number.
            If a file patch ends with "[TRUNCATED by CodeGuard]", do NOT report syntax errors caused by truncation.

            You MUST respond with a single valid JSON object (no markdown, no extra prose):
            {
              "summary": "Brief summary for this subtask in Chinese (1 sentence)",
              "findings": [
                {
                  "file": "exact repository relative file path",
                  "line": 42,
                  "severity": "CRITICAL | HIGH | MEDIUM | LOW",
                  "category": "bug | security | concurrency | performance | reliability | maintainability",
                  "title": "Short issue title in Chinese",
                  "description": "Concrete explanation backed by code evidence",
                  "suggestion": "Actionable fix suggestion"
                }
              ]
            }
            If no concrete issues are found, return an empty "findings" array.
            """;

    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final SkillRegistry skillRegistry;
    private final SkillRouter skillRouter;
    private final SkillLookupTool skillLookupTool;

    public SubTaskAnalyzer(
            ChatClient.Builder chatClientBuilder,
            ObjectMapper objectMapper,
            SkillRegistry skillRegistry,
            SkillRouter skillRouter,
            SkillLookupTool skillLookupTool
    ) {
        this.chatClient = chatClientBuilder.build();
        this.objectMapper = objectMapper;
        this.skillRegistry = skillRegistry;
        this.skillRouter = skillRouter;
        this.skillLookupTool = skillLookupTool;
    }

    public SubTaskAnalysisResult analyze(
            ReviewTask task,
            AnalysisSubTask subTask,
            RepoWorkspace workspace,
            String extraGuidance
    ) {
        String workerThread = Thread.currentThread().getName();
        String userPrompt = buildUserPrompt(task, subTask, extraGuidance);
        long startNanos = System.nanoTime();

        ChatClient.ChatClientRequestSpec request = chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(userPrompt);

        if (workspace != null) {
            request = request.tools(new ReadonlyCodeTools(workspace), skillLookupTool);
        } else {
            request = request.tools(skillLookupTool);
        }

        ChatResponse response = request.call().chatResponse();
        long latencyMs = (System.nanoTime() - startNanos) / 1_000_000L;

        String rawContent = extractContent(response);
        SubTaskPayload parsed = parsePayload(rawContent);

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

        log.info("Analyzer completed [subTask={}, focus={}, thread={}, findings={}, latencyMs={}, tokens={}]",
                subTask.subTaskId(), subTask.focusArea(), workerThread,
                parsed.findings() == null ? 0 : parsed.findings().size(), latencyMs, totalTokens);

        return new SubTaskAnalysisResult(
                subTask.subTaskId(),
                parsed.summary() == null ? "" : parsed.summary(),
                parsed.findings(),
                model,
                latencyMs,
                promptTokens,
                completionTokens,
                totalTokens,
                workerThread
        );
    }

    private String buildUserPrompt(ReviewTask task, AnalysisSubTask subTask, String extraGuidance) {
        StringBuilder sb = new StringBuilder();
        sb.append("Repository: ").append(task.fullRepoName()).append('\n');
        sb.append("PR #").append(task.prNumber()).append(": ").append(task.title()).append('\n');
        sb.append("SubTask: ").append(subTask.subTaskId())
                .append(" (focusArea=").append(subTask.focusArea()).append(")\n\n");

        String catalog = skillRegistry.formatCatalogForPrompt();
        if (!catalog.isBlank()) {
            sb.append("=== AVAILABLE SKILLS CATALOG (call loadReviewSkill if needed) ===\n")
                    .append(catalog).append("\n\n");
        }

        String activeSkillsBlock = skillRouter.formatActiveSkillsForPrompt(subTask.activeSkills());
        if (!activeSkillsBlock.isBlank()) {
            sb.append(activeSkillsBlock).append("\n\n");
        }

        if (extraGuidance != null && !extraGuidance.isBlank()) {
            sb.append("=== ADDITIONAL VERIFICATION GUIDANCE ===\n")
                    .append(extraGuidance).append("\n\n");
        }

        sb.append("=== SUBTASK DIFFS ===\n");
        for (PrFileChange file : subTask.files()) {
            sb.append("\n--- File: ").append(file.filename())
                    .append(" (status=").append(file.status())
                    .append(", +").append(file.additions())
                    .append("/-").append(file.deletions())
                    .append(") ---\n");
            sb.append(file.patch()).append('\n');
        }
        return sb.toString();
    }

    private String extractContent(ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            throw new ReviewParseException("Analyzer LLM returned empty response", null);
        }
        String text = response.getResult().getOutput().getText();
        if (text == null || text.isBlank()) {
            throw new ReviewParseException("Analyzer LLM returned blank content", null);
        }
        return text;
    }

    private SubTaskPayload parsePayload(String rawContent) {
        String trimmed = rawContent.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
            trimmed = trimmed.trim();
        }
        try {
            return objectMapper.readValue(trimmed, SubTaskPayload.class);
        } catch (Exception e) {
            String preview = rawContent.length() > 500 ? rawContent.substring(0, 500) + "..." : rawContent;
            throw new ReviewParseException("Failed to parse Analyzer JSON response: " + preview, e);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SubTaskPayload(String summary, List<ReviewFinding> findings) {
    }
}
