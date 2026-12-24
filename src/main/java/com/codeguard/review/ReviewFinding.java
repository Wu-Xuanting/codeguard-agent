package com.codeguard.review;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record ReviewFinding(
        String file,
        Integer line,
        ReviewSeverity severity,
        String category,
        String title,
        String description,
        String suggestion
) {
}
