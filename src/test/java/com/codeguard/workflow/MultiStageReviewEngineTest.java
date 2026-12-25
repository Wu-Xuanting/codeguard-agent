package com.codeguard.workflow;

import com.codeguard.config.CodeguardProperties;
import com.codeguard.core.ReviewTask;
import com.codeguard.github.FilteredPrDiff;
import com.codeguard.github.PrFileChange;
import com.codeguard.review.ReviewResult;
import com.codeguard.skill.SkillLookupTool;
import com.codeguard.skill.SkillRegistry;
import com.codeguard.skill.SkillRouter;
import com.codeguard.tools.GitWorkspaceManager;
import com.codeguard.tools.LocalRepoWorkspace;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.MDC;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MultiStageReviewEngineTest {

    @TempDir
    Path tempDir;

    @Test
    void reviewWithWorkspace_shouldRunAnalyzersInCustomPoolPropagateMdcAndVerifyFindings() throws Exception {
        writeFile("src/order/OrderService.java", "class OrderService {\n  void pay() {}\n  void cancel() {}\n}\n");
        writeFile("src/auth/AuthController.java", "class AuthController {\n  void login() {}\n}\n");

        LocalRepoWorkspace workspace = new LocalRepoWorkspace(tempDir);

        Set<String> seenThreads = ConcurrentHashMap.newKeySet();
        Set<String> seenTraceIds = ConcurrentHashMap.newKeySet();

        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.call(any(Prompt.class))).thenAnswer(invocation -> {
            seenThreads.add(Thread.currentThread().getName());
            String traceId = MDC.get("traceId");
            if (traceId != null) {
                seenTraceIds.add(traceId);
            }

            Prompt prompt = invocation.getArgument(0);
            String text = prompt.getContents();
            String json;
            if (text.contains("OrderService.java")) {
                // 返回 1 条真实缺陷 + 1 条瞎编行号的幻觉缺陷
                json = """
                        {
                          "summary": "订单模块发现 1 处真实风险",
                          "findings": [
                            {
                              "file": "src/order/OrderService.java",
                              "line": 2,
                              "severity": "HIGH",
                              "category": "concurrency",
                              "title": "并发支付缺少锁保护",
                              "description": "pay() 未做并发控制",
                              "suggestion": "加分布式锁"
                            },
                            {
                              "file": "src/order/OrderService.java",
                              "line": 500,
                              "severity": "LOW",
                              "category": "bug",
                              "title": "瞎编的越界行号问题",
                              "description": "模型幻觉",
                              "suggestion": "无"
                            }
                          ]
                        }
                        """;
            } else {
                // 返回 1 条瞎编文件名的幻觉缺陷
                json = """
                        {
                          "summary": "鉴权模块检查完成",
                          "findings": [
                            {
                              "file": "src/auth/GhostFile.java",
                              "line": 1,
                              "severity": "MEDIUM",
                              "category": "security",
                              "title": "不存在的文件",
                              "description": "模型瞎编文件名",
                              "suggestion": "无"
                            }
                          ]
                        }
                        """;
            }
            ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                    .model("deepseek-chat")
                    .usage(new DefaultUsage(100, 50, 150))
                    .build();
            return new ChatResponse(List.of(new Generation(new AssistantMessage(json))), metadata);
        });

        SkillRegistry skillRegistry = new SkillRegistry();
        SkillRouter skillRouter = new SkillRouter(skillRegistry);
        SkillLookupTool skillLookupTool = new SkillLookupTool(skillRegistry);
        ReviewPlanner planner = new ReviewPlanner(skillRouter);
        SubTaskAnalyzer analyzer = new SubTaskAnalyzer(
                ChatClient.builder(chatModel), new ObjectMapper(), skillRegistry, skillRouter, skillLookupTool);
        FindingVerifier verifier = new FindingVerifier();

        AnalyzerExecutorConfig executorConfig = new AnalyzerExecutorConfig();
        ThreadPoolExecutor rawPool = executorConfig.analyzerThreadPoolExecutor();
        Executor mdcExecutor = executorConfig.analyzerExecutor(rawPool);

        try {
            MultiStageReviewEngine engine = new MultiStageReviewEngine(
                    planner, analyzer, verifier, mdcExecutor,
                    mock(GitWorkspaceManager.class),
                    new CodeguardProperties(null, null, null, null)
            );

            ReviewTask task = new ReviewTask("del-7", "acme", "demo", 77, "opened", "head7", "base7", "Multi-module PR");
            FilteredPrDiff diff = new FilteredPrDiff(
                    "acme", "demo", 77,
                    List.of(
                            new PrFileChange("src/order/OrderService.java", "modified", 5, 1, 6, "+@Transactional", null, false),
                            new PrFileChange("src/auth/AuthController.java", "modified", 4, 0, 4, "+@RestController", null, false)
                    ),
                    List.of(),
                    false
            );

            MDC.put("traceId", "trace-day7-test");
            ReviewResult result = engine.reviewWithWorkspace(task, diff, workspace);

            // 1. 仅真实合法缺陷通过 Verifier，2 条幻觉缺陷被拦截
            assertThat(result.findings()).hasSize(1);
            assertThat(result.findings().get(0).file()).isEqualTo("src/order/OrderService.java");
            assertThat(result.findings().get(0).line()).isEqualTo(2);
            assertThat(result.summary()).contains("已自动拦截 2 条");

            // 2. 两路子任务 Token 准确累加（150 * 2 = 300）
            assertThat(result.metrics().engine()).isEqualTo("multi-stage");
            assertThat(result.metrics().totalTokens()).isEqualTo(300);

            // 3. 均在自定义命名线程池执行且 MDC TraceID 成功透传
            assertThat(seenThreads).allMatch(name -> name.startsWith(AnalyzerExecutorConfig.THREAD_NAME_PREFIX));
            assertThat(seenTraceIds).containsExactly("trace-day7-test");
        } finally {
            MDC.clear();
            rawPool.shutdownNow();
        }
    }

    private void writeFile(String relPath, String content) throws Exception {
        Path p = tempDir.resolve(relPath);
        Files.createDirectories(p.getParent());
        Files.writeString(p, content);
    }
}
