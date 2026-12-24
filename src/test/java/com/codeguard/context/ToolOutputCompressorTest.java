package com.codeguard.context;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ToolOutputCompressorTest {

    private final ToolOutputCompressor compressor = new ToolOutputCompressor();

    @Test
    void compress_shouldPassThroughShortOutputUnchanged() {
        String shortLog = "[INFO] Tests run: 5, Failures: 0";
        assertThat(compressor.compress(shortLog, 4000)).isEqualTo(shortLog);
    }

    @Test
    void compress_shouldShrinkHugeLogWhilePreservingHeadTailAndMiddleStacktrace() {
        StringBuilder raw = new StringBuilder();
        raw.append("[INFO] Starting Maven Surefire Test Suite\n");
        for (int i = 0; i < 120; i++) {
            raw.append("[INFO] Initializing bean #").append(i).append(" with standard configuration...\n");
        }
        raw.append("java.lang.NullPointerException: Cannot invoke \"User.getName()\" because \"user\" is null\n");
        raw.append("\tat com.codeguard.OrderService.placeOrder(OrderService.java:42)\n");
        raw.append("Caused by: java.lang.IllegalStateException: Missing user context\n");
        for (int i = 120; i < 240; i++) {
            raw.append("[INFO] Cleaning up context resource #").append(i).append(" successfully...\n");
        }
        raw.append("[ERROR] Tests run: 20, Failures: 0, Errors: 1, Skipped: 0\n");
        raw.append("[INFO] BUILD FAILURE\n");

        String rawLog = raw.toString();
        assertThat(rawLog.length()).isGreaterThan(10_000);

        String compressed = compressor.compress(rawLog, 3000);

        assertThat(compressed.length()).isLessThan(rawLog.length() / 2);
        assertThat(compressed).contains("[INFO] Starting Maven Surefire Test Suite");
        assertThat(compressed).contains("COMPRESSED by CodeGuard");
        assertThat(compressed).contains("java.lang.NullPointerException");
        assertThat(compressed).contains("OrderService.java:42");
        assertThat(compressed).contains("Caused by: java.lang.IllegalStateException");
        assertThat(compressed).contains("[INFO] BUILD FAILURE");
    }
}
