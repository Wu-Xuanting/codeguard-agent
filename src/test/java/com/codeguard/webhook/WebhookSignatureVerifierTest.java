package com.codeguard.webhook;

import com.codeguard.config.CodeguardProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class WebhookSignatureVerifierTest {

    private WebhookSignatureVerifier verifier;

    @BeforeEach
    void setUp() {
        CodeguardProperties props = new CodeguardProperties(
                null,
                new CodeguardProperties.WebhookProperties("test-secret-123"),
                null,
                null
        );
        verifier = new WebhookSignatureVerifier(props);
    }

    @Test
    void verify_shouldPassForValidSignature() {
        byte[] payload = "{\"action\":\"opened\",\"number\":42}".getBytes(StandardCharsets.UTF_8);
        String signature = verifier.sign(payload);

        assertThat(signature).startsWith("sha256=").hasSize(71);
        assertThat(verifier.verify(payload, signature)).isTrue();
    }

    @Test
    void verify_shouldFailWhenPayloadIsTampered() {
        byte[] original = "{\"action\":\"opened\",\"number\":42}".getBytes(StandardCharsets.UTF_8);
        byte[] tampered = "{\"action\":\"opened\",\"number\":43}".getBytes(StandardCharsets.UTF_8);
        String signature = verifier.sign(original);

        assertThat(verifier.verify(tampered, signature)).isFalse();
    }

    @Test
    void verify_shouldFailWhenSignedWithDifferentSecret() {
        CodeguardProperties otherProps = new CodeguardProperties(
                null,
                new CodeguardProperties.WebhookProperties("wrong-secret"),
                null,
                null
        );
        WebhookSignatureVerifier otherVerifier = new WebhookSignatureVerifier(otherProps);

        byte[] payload = "{\"action\":\"opened\"}".getBytes(StandardCharsets.UTF_8);
        String wrongSignature = otherVerifier.sign(payload);

        assertThat(verifier.verify(payload, wrongSignature)).isFalse();
    }

    @Test
    void verify_shouldFailForMalformedOrMissingHeader() {
        byte[] payload = "{}".getBytes(StandardCharsets.UTF_8);
        String validHex = verifier.sign(payload).substring("sha256=".length());

        assertThat(verifier.verify(payload, null)).isFalse();
        assertThat(verifier.verify(payload, "")).isFalse();
        assertThat(verifier.verify(payload, validHex)).isFalse();
        assertThat(verifier.verify(payload, "sha1=" + validHex)).isFalse();
        assertThat(verifier.verify(payload, "sha256=not-valid-hex-length")).isFalse();
        assertThat(verifier.verify(payload, "sha256=" + "z".repeat(64))).isFalse();
    }
}
