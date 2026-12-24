package com.codeguard.review;

import com.codeguard.config.CodeguardProperties;
import com.codeguard.core.ReviewTask;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Component
@ConditionalOnProperty(name = "codeguard.review.publisher", havingValue = "github")
public class GithubCommentReviewPublisher implements ReviewPublisher {

    private static final Logger log = LoggerFactory.getLogger(GithubCommentReviewPublisher.class);

    private final RestClient githubRestClient;
    private final ReviewCommentFormatter formatter;
    private final String githubToken;

    public GithubCommentReviewPublisher(
            RestClient githubRestClient,
            ReviewCommentFormatter formatter,
            CodeguardProperties properties
    ) {
        this.githubRestClient = githubRestClient;
        this.formatter = formatter;
        this.githubToken = properties.github() == null ? null : properties.github().token();
    }

    @Override
    public void publish(ReviewTask task, ReviewResult result) {
        if (githubToken == null || githubToken.isBlank()) {
            throw new IllegalStateException("GITHUB_TOKEN is required when codeguard.review.publisher=github");
        }

        String markdown = formatter.format(task, result);

        githubRestClient.post()
                .uri("/repos/{owner}/{repo}/issues/{prNumber}/comments",
                        task.owner(), task.repo(), task.prNumber())
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("body", markdown))
                .retrieve()
                .toBodilessEntity();

        log.info("Published GitHub PR comment for {}#{} (findings={}, totalTokens={})",
                task.fullRepoName(), task.prNumber(), result.findings().size(), result.metrics().totalTokens());
    }
}
