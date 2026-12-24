package com.codeguard.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties(prefix = "codeguard")
public record CodeguardProperties(
        ReviewProperties review,
        WebhookProperties webhook,
        GithubProperties github,
        DiffProperties diff
) {
    public record ReviewProperties(
            String engine,
            String publisher
    ) {
        public ReviewProperties {
            if (engine == null || engine.isBlank()) {
                engine = "single-pass";
            }
            if (publisher == null || publisher.isBlank()) {
                publisher = "dry-run";
            }
        }
    }

    public record WebhookProperties(String secret) {
    }

    public record GithubProperties(
            String apiBaseUrl,
            String token,
            Duration connectTimeout,
            Duration readTimeout,
            int maxPages
    ) {
        public GithubProperties {
            if (apiBaseUrl == null || apiBaseUrl.isBlank()) {
                apiBaseUrl = "https://api.github.com";
            }
            if (connectTimeout == null) {
                connectTimeout = Duration.ofSeconds(5);
            }
            if (readTimeout == null) {
                readTimeout = Duration.ofSeconds(15);
            }
            if (maxPages <= 0) {
                maxPages = 3;
            }
        }
    }

    public record DiffProperties(
            int maxPatchChars,
            List<String> ignoredFileNames,
            List<String> ignoredExtensions,
            List<String> ignoredPathPrefixes
    ) {
        public DiffProperties {
            if (maxPatchChars <= 0) {
                maxPatchChars = 8000;
            }
            ignoredFileNames = ignoredFileNames == null ? List.of() : List.copyOf(ignoredFileNames);
            ignoredExtensions = ignoredExtensions == null ? List.of() : List.copyOf(ignoredExtensions);
            ignoredPathPrefixes = ignoredPathPrefixes == null ? List.of() : List.copyOf(ignoredPathPrefixes);
        }
    }
}
