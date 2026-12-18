package com.codeguard.core;

import com.codeguard.github.FilteredPrDiff;
import com.codeguard.github.GithubDiffClient;
import com.codeguard.github.PrFileChange;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Day 3 默认同步分发实现：收到合法 PR Webhook 后直接拉取并打印清洗后的结构化 Diff。
 * Day 4 将接入单轮 DeepSeek Review 引擎；Layer 4 切换为 Kafka 异步投递。
 */
@Component
public class LoggingReviewTaskDispatcher implements ReviewTaskDispatcher {

    private static final Logger log = LoggerFactory.getLogger(LoggingReviewTaskDispatcher.class);

    private final GithubDiffClient githubDiffClient;

    public LoggingReviewTaskDispatcher(GithubDiffClient githubDiffClient) {
        this.githubDiffClient = githubDiffClient;
    }

    @Override
    public void dispatch(ReviewTask task) {
        log.info("Accepted PR review task [deliveryId={}, repo={}, pr=#{}, action={}, headSha={}]",
                task.deliveryId(), task.fullRepoName(), task.prNumber(), task.action(), task.headSha());

        FilteredPrDiff diff = githubDiffClient.fetchFilteredDiff(task.owner(), task.repo(), task.prNumber());

        log.info("Fetched & filtered diff for {}#{}: kept={} (+{}/-{}), skipped={}, pageLimitHit={}",
                task.fullRepoName(), task.prNumber(),
                diff.keptFiles().size(), diff.totalAdditions(), diff.totalDeletions(),
                diff.skippedFiles().size(), diff.truncatedByPageLimit());

        for (PrFileChange file : diff.keptFiles()) {
            log.info("  [KEPT] {} ({}, +{}/-{}, patchChars={}, truncated={})",
                    file.filename(), file.status(), file.additions(), file.deletions(),
                    file.patch().length(), file.truncated());
        }
        for (FilteredPrDiff.SkippedFile skipped : diff.skippedFiles()) {
            log.info("  [SKIP] {} (reason={})", skipped.filename(), skipped.reason());
        }
    }
}
