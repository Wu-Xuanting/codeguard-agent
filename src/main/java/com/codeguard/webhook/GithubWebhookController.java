package com.codeguard.webhook;

import com.codeguard.core.ReviewTask;
import com.codeguard.core.ReviewTaskDispatcher;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/webhooks")
public class GithubWebhookController {

    private static final Logger log = LoggerFactory.getLogger(GithubWebhookController.class);
    private static final Set<String> SUPPORTED_ACTIONS = Set.of("opened", "synchronize", "reopened");

    private final WebhookSignatureVerifier signatureVerifier;
    private final ObjectMapper objectMapper;
    private final ReviewTaskDispatcher dispatcher;

    public GithubWebhookController(
            WebhookSignatureVerifier signatureVerifier,
            ObjectMapper objectMapper,
            ReviewTaskDispatcher dispatcher
    ) {
        this.signatureVerifier = signatureVerifier;
        this.objectMapper = objectMapper;
        this.dispatcher = dispatcher;
    }

    @PostMapping("/github")
    public ResponseEntity<Map<String, Object>> handleGithubWebhook(
            @RequestBody byte[] rawBody,
            @RequestHeader(value = "X-GitHub-Event", required = false) String eventType,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestHeader(value = "X-GitHub-Delivery", required = false) String deliveryId
    ) {
        String effectiveDeliveryId = (deliveryId == null || deliveryId.isBlank())
                ? "local-" + UUID.randomUUID()
                : deliveryId;

        if (!signatureVerifier.verify(rawBody, signature)) {
            log.warn("Rejected GitHub webhook [deliveryId={}]: invalid signature", effectiveDeliveryId);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of(
                            "status", "rejected",
                            "reason", "invalid_signature",
                            "deliveryId", effectiveDeliveryId
                    ));
        }

        if (!"pull_request".equals(eventType)) {
            log.info("Ignored GitHub event [deliveryId={}, event={}]", effectiveDeliveryId, eventType);
            return ResponseEntity.ok(Map.of(
                    "status", "ignored",
                    "reason", "unsupported_event",
                    "event", String.valueOf(eventType),
                    "deliveryId", effectiveDeliveryId
            ));
        }

        PullRequestWebhookPayload payload;
        try {
            payload = objectMapper.readValue(rawBody, PullRequestWebhookPayload.class);
        } catch (IOException e) {
            log.warn("Malformed pull_request payload [deliveryId={}]: {}", effectiveDeliveryId, e.getMessage());
            return ResponseEntity.badRequest()
                    .body(Map.of(
                            "status", "rejected",
                            "reason", "malformed_payload",
                            "deliveryId", effectiveDeliveryId
                    ));
        }

        if (payload.action() == null || !SUPPORTED_ACTIONS.contains(payload.action())) {
            log.info("Ignored pull_request action [deliveryId={}, action={}]", effectiveDeliveryId, payload.action());
            return ResponseEntity.ok(Map.of(
                    "status", "ignored",
                    "reason", "unsupported_action",
                    "action", String.valueOf(payload.action()),
                    "deliveryId", effectiveDeliveryId
            ));
        }

        if (payload.repository() == null || payload.repository().owner() == null
                || payload.repository().owner().login() == null || payload.repository().name() == null
                || payload.number() <= 0) {
            return ResponseEntity.badRequest()
                    .body(Map.of(
                            "status", "rejected",
                            "reason", "missing_repository_or_pr_number",
                            "deliveryId", effectiveDeliveryId
                    ));
        }

        String headSha = payload.pullRequest() != null && payload.pullRequest().head() != null
                ? payload.pullRequest().head().sha()
                : "";
        String baseSha = payload.pullRequest() != null && payload.pullRequest().base() != null
                ? payload.pullRequest().base().sha()
                : "";
        String title = payload.pullRequest() != null && payload.pullRequest().title() != null
                ? payload.pullRequest().title()
                : "";

        ReviewTask task = new ReviewTask(
                effectiveDeliveryId,
                payload.repository().owner().login(),
                payload.repository().name(),
                payload.number(),
                payload.action(),
                headSha,
                baseSha,
                title
        );

        dispatcher.dispatch(task);

        return ResponseEntity.accepted().body(Map.of(
                "status", "accepted",
                "deliveryId", effectiveDeliveryId,
                "repo", task.fullRepoName(),
                "prNumber", task.prNumber(),
                "headSha", task.headSha()
        ));
    }
}
