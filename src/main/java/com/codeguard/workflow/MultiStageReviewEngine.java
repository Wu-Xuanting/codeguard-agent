package com.codeguard.workflow;

import com.codeguard.config.CodeguardProperties;
import com.codeguard.core.ReviewTask;
import com.codeguard.github.FilteredPrDiff;
import com.codeguard.review.ReviewEngine;
import com.codeguard.review.ReviewFinding;
import com.codeguard.review.ReviewMetrics;
import com.codeguard.review.ReviewResult;
import com.codeguard.tools.GitWorkspaceManager;
import com.codeguard.tools.RepoWorkspace;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

/**
 * Layer 2 多阶段代码审查引擎（Planner -> 并行 Analyzer -> Verifier）：
 * 通过 codeguard.review.engine=multi-stage 启用，与 Layer 1 单轮基线共存可一键切换。
 */
@Component
@ConditionalOnProperty(name = "codeguard.review.engine", havingValue = "multi-stage")
public class MultiStageReviewEngine implements ReviewEngine {

    private static final Logger log = LoggerFactory.getLogger(MultiStageReviewEngine.class);
    private static final String ENGINE_NAME = "multi-stage";

    private final ReviewPlanner planner;
    private final SubTaskAnalyzer analyzer;
    private final FindingVerifier verifier;
    private final Executor analyzerExecutor;
    private final GitWorkspaceManager gitWorkspaceManager;
    private final String githubToken;

    public MultiStageReviewEngine(
            ReviewPlanner planner,
            SubTaskAnalyzer analyzer,
            FindingVerifier verifier,
            @Qualifier("analyzerExecutor") Executor analyzerExecutor,
            GitWorkspaceManager gitWorkspaceManager,
            CodeguardProperties properties
    ) {
        this.planner = planner;
        this.analyzer = analyzer;
        this.verifier = verifier;
        this.analyzerExecutor = analyzerExecutor;
        this.gitWorkspaceManager = gitWorkspaceManager;
        this.githubToken = properties.github() == null ? null : properties.github().token();
    }

    @Override
    public ReviewResult review(ReviewTask task, FilteredPrDiff diff) {
        if (diff.keptFiles().isEmpty()) {
            return new ReviewResult(
                    "本次 PR 过滤后无可审查的代码改动，跳过多阶段审查。",
                    List.of(),
                    ReviewMetrics.skipped(ENGINE_NAME)
            );
        }

        try (GitWorkspaceManager.ManagedWorkspace managed = gitWorkspaceManager.checkoutGithubPr(
                task.owner(), task.repo(), task.prNumber(), githubToken)) {
            return reviewWithWorkspace(task, diff, managed.workspace());
        } catch (Exception e) {
            log.warn("Failed to checkout shallow workspace for {}#{}, degrading to diff-only multi-stage review: {}",
                    task.fullRepoName(), task.prNumber(), e.getMessage());
            return reviewWithWorkspace(task, diff, null);
        }
    }

    public ReviewResult reviewWithWorkspace(ReviewTask task, FilteredPrDiff diff, RepoWorkspace workspace) {
        if (diff.keptFiles().isEmpty()) {
            return new ReviewResult(
                    "本次 PR 过滤后无可审查的代码改动，跳过多阶段审查。",
                    List.of(),
                    ReviewMetrics.skipped(ENGINE_NAME)
            );
        }

        long startNanos = System.nanoTime();

        // Stage 1: Planner 拆解子任务
        List<AnalysisSubTask> subTasks = planner.plan(diff);
        log.info("Planner split {}#{} into {} subtask(s)", task.fullRepoName(), task.prNumber(), subTasks.size());

        // Stage 2: Analyzer 通过自定义线程池 + CompletableFuture 并行执行只读子任务
        List<CompletableFuture<SubTaskAnalysisResult>> futures = subTasks.stream()
                .map(subTask -> CompletableFuture.supplyAsync(
                        () -> analyzer.analyze(task, subTask, workspace, null),
                        analyzerExecutor
                ))
                .toList();

        List<SubTaskAnalysisResult> subResults = futures.stream()
                .map(CompletableFuture::join)
                .toList();

        List<ReviewFinding> allCandidates = new ArrayList<>();
        int totalPromptTokens = 0;
        int totalCompletionTokens = 0;
        int totalTokens = 0;
        String model = "unknown";

        for (SubTaskAnalysisResult sub : subResults) {
            allCandidates.addAll(sub.findings());
            totalPromptTokens += sub.promptTokens();
            totalCompletionTokens += sub.completionTokens();
            totalTokens += sub.totalTokens();
            if (!"unknown".equals(sub.model())) {
                model = sub.model();
            }
        }

        // Stage 3: Verifier 确定性核验文件路径与真实行号区间
        VerificationReport report = verifier.verify(allCandidates, workspace, diff);
        long totalLatencyMs = (System.nanoTime() - startNanos) / 1_000_000L;

        log.info("MultiStage review completed for {}#{}: subtasks={}, verified={}, rejected={}, latencyMs={}, totalTokens={}",
                task.fullRepoName(), task.prNumber(), subTasks.size(),
                report.verifiedFindings().size(), report.rejectedFindings().size(),
                totalLatencyMs, totalTokens);

        String combinedSummary = subResults.stream()
                .map(SubTaskAnalysisResult::summary)
                .filter(s -> s != null && !s.isBlank())
                .collect(Collectors.joining("；"));
        if (!report.rejectedFindings().isEmpty()) {
            combinedSummary = (combinedSummary.isBlank() ? "" : combinedSummary + " ")
                    + "（Verifier 已自动拦截 " + report.rejectedFindings().size() + " 条文件路径或行号未通过核验的疑点）";
        }

        ReviewMetrics metrics = new ReviewMetrics(
                ENGINE_NAME, model, totalLatencyMs, totalPromptTokens, totalCompletionTokens, totalTokens
        );
        return new ReviewResult(combinedSummary, report.verifiedFindings(), metrics);
    }
}
