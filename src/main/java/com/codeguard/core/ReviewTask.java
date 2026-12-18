package com.codeguard.core;

public record ReviewTask(
        String deliveryId,
        String owner,
        String repo,
        int prNumber,
        String action,
        String headSha,
        String baseSha,
        String title
) {
    public String fullRepoName() {
        return owner + "/" + repo;
    }
}
