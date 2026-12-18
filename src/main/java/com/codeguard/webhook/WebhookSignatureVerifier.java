package com.codeguard.webhook;

import com.codeguard.config.CodeguardProperties;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;

@Component
public class WebhookSignatureVerifier {

    private static final String HMAC_SHA256 = "HmacSHA256";
    private static final String SIGNATURE_PREFIX = "sha256=";
    private static final int EXPECTED_HEX_LENGTH = 64;

    private final byte[] secretBytes;

    public WebhookSignatureVerifier(CodeguardProperties properties) {
        String secret = properties.webhook() == null ? null : properties.webhook().secret();
        this.secretBytes = (secret == null || secret.isBlank())
                ? null
                : secret.getBytes(StandardCharsets.UTF_8);
    }

    /**
     * 基于原始 HTTP 请求体字节流进行 HMAC-SHA256 常量时间验签，
     * 防止 JSON 反序列化重排导致误判，并抵御计时侧信道攻击。
     */
    public boolean verify(byte[] rawPayload, String signatureHeader) {
        if (secretBytes == null || rawPayload == null || signatureHeader == null) {
            return false;
        }
        if (!signatureHeader.startsWith(SIGNATURE_PREFIX)) {
            return false;
        }
        String providedHex = signatureHeader.substring(SIGNATURE_PREFIX.length());
        if (providedHex.length() != EXPECTED_HEX_LENGTH) {
            return false;
        }

        byte[] providedDigest;
        try {
            providedDigest = HexFormat.of().parseHex(providedHex);
        } catch (IllegalArgumentException e) {
            return false;
        }

        byte[] expectedDigest = computeHmacSha256(rawPayload);
        return MessageDigest.isEqual(expectedDigest, providedDigest);
    }

    public String sign(byte[] rawPayload) {
        if (secretBytes == null) {
            throw new IllegalStateException("Webhook secret is not configured");
        }
        return SIGNATURE_PREFIX + HexFormat.of().formatHex(computeHmacSha256(rawPayload));
    }

    private byte[] computeHmacSha256(byte[] rawPayload) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(secretBytes, HMAC_SHA256));
            return mac.doFinal(rawPayload);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to compute HMAC-SHA256", e);
        }
    }
}
