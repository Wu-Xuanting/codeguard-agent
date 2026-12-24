package com.codeguard.core;

import com.codeguard.github.FilteredPrDiff;
import com.codeguard.github.GithubDiffClient;
import com.codeguard.review.ReviewEngine;
import com.codeguard.review.ReviewPublisher;
import com.codeguard.review.ReviewResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Layer 1 同步审查分发器：串起“拉取清洗 Diff -> 审查引擎 -> 结果发布”。
 * Layer 4 将无缝切换为 Kafka 异步投递，Controller 无需改动。
 */
@Component
public class SyncReviewTaskDispatcher implements ReviewTaskDispatcher {

    private static final Logger log = LoggerFactory.getLogger(SyncReviewTaskDispatcher.class);

    private final GithubDiffClient githubDiffClient;
    private final ReviewEngine reviewEngine;
    private final ReviewPublisher reviewPublisher;

    public SyncReviewTaskDispatcher(
            GithubDiffClient githubDiffClient,
            ReviewEngine reviewEngine,
            ReviewPublisher reviewPublisher
    ) {
        this.githubDiffClient = githubDiffClient;
        this.reviewEngine = reviewEngine;
        this.reviewPublisher = reviewPublisher;
    }

    @Override
    public void dispatch(ReviewTask task) {
        log.info("Processing PR review task [deliveryId={}, repo={}, pr=#{}, action={}, headSha={}]",
                task.deliveryId(), task.fullRepoName(), task.prNumber(), task.action(), task.headSha());

        FilteredPrDiff diff = githubDiffClient.fetchFilteredDiff(task.owner(), task.repo(), task.prNumber());
        log.info("Diff ready for {}#{}: kept={} (+{}/-{}), skipped={}, pageLimitHit={}",
                task.fullRepoName(), task.prNumber(),
                diff.keptFiles().size(), diff.totalAdditions(), diff.totalDeletions(),
                diff.skippedFiles().size(), diff.truncatedByPageLimit());

        ReviewResult result = reviewEngine.review(task, diff);
        reviewPublisher.publish(task, result);
    }
}
