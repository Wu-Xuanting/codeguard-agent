package com.codeguard.review;

import com.fasterxml.jackson.annotation.JsonCreator;

import java.util.Locale;

public enum ReviewSeverity {
    CRITICAL,
    HIGH,
    MEDIUM,
    LOW;

    @JsonCreator
    public static ReviewSeverity fromString(String value) {
        if (value == null || value.isBlank()) {
            return MEDIUM;
        }
        return switch (value.trim().toUpperCase(Locale.ROOT)) {
            case "CRITICAL", "BLOCKER", "严重" -> CRITICAL;
            case "HIGH", "MAJOR", "高" -> HIGH;
            case "MEDIUM", "MODERATE", "中" -> MEDIUM;
            case "LOW", "MINOR", "INFO", "低" -> LOW;
            default -> MEDIUM;
        };
    }
}
