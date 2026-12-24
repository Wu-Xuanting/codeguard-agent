package com.codeguard.review;

import com.codeguard.core.ReviewTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "codeguard.review.publisher", havingValue = "dry-run", matchIfMissing = true)
public class DryRunReviewPublisher implements ReviewPublisher {

    private static final Logger log = LoggerFactory.getLogger(DryRunReviewPublisher.class);

    private final ReviewCommentFormatter formatter;

    public DryRunReviewPublisher(ReviewCommentFormatter formatter) {
        this.formatter = formatter;
    }

    @Override
    public void publish(ReviewTask task, ReviewResult result) {
        String markdown = formatter.format(task, result);
        log.info("\n================ [DRY-RUN PR COMMENT] ================\n{}\n======================================================", markdown);
    }
}
