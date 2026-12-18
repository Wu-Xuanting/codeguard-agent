package com.codeguard.webhook;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

@JsonIgnoreProperties(ignoreUnknown = true)
public record PullRequestWebhookPayload(
        String action,
        int number,
        @JsonProperty("pull_request") PullRequestInfo pullRequest,
        RepositoryInfo repository
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PullRequestInfo(
            String title,
            GitRef head,
            GitRef base
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GitRef(String sha, String ref) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RepositoryInfo(
            String name,
            @JsonProperty("full_name") String fullName,
            OwnerInfo owner
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record OwnerInfo(String login) {
    }
}
