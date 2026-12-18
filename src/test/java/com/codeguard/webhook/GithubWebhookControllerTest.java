package com.codeguard.webhook;

import com.codeguard.core.ReviewTask;
import com.codeguard.core.ReviewTaskDispatcher;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
class GithubWebhookControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private WebhookSignatureVerifier signatureVerifier;

    @MockitoBean
    private ReviewTaskDispatcher dispatcher;

    @Test
    void webhook_shouldReturn401OnInvalidSignature() throws Exception {
        byte[] body = "{\"action\":\"opened\"}".getBytes(StandardCharsets.UTF_8);

        mockMvc.perform(post("/api/webhooks/github")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-GitHub-Event", "pull_request")
                        .header("X-Hub-Signature-256", "sha256=" + "0".repeat(64))
                        .content(body))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.reason").value("invalid_signature"));

        verify(dispatcher, never()).dispatch(any());
    }

    @Test
    void webhook_shouldIgnorePingEvent() throws Exception {
        byte[] body = "{\"zen\":\"Keep it logically awesome.\"}".getBytes(StandardCharsets.UTF_8);
        String signature = signatureVerifier.sign(body);

        mockMvc.perform(post("/api/webhooks/github")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-GitHub-Event", "ping")
                        .header("X-Hub-Signature-256", signature)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ignored"));

        verify(dispatcher, never()).dispatch(any());
    }

    @Test
    void webhook_shouldIgnoreClosedPullRequestAction() throws Exception {
        byte[] body = """
                {
                  "action": "closed",
                  "number": 12,
                  "repository": { "name": "demo", "owner": { "login": "acme" } }
                }
                """.getBytes(StandardCharsets.UTF_8);
        String signature = signatureVerifier.sign(body);

        mockMvc.perform(post("/api/webhooks/github")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-GitHub-Event", "pull_request")
                        .header("X-Hub-Signature-256", signature)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ignored"))
                .andExpect(jsonPath("$.reason").value("unsupported_action"));

        verify(dispatcher, never()).dispatch(any());
    }

    @Test
    void webhook_shouldAcceptAndDispatchOpenedPullRequest() throws Exception {
        byte[] body = """
                {
                  "action": "opened",
                  "number": 101,
                  "pull_request": {
                    "title": "Fix NPE in parser",
                    "head": { "sha": "abc123head", "ref": "fix/npe" },
                    "base": { "sha": "def456base", "ref": "main" }
                  },
                  "repository": {
                    "name": "demo-repo",
                    "full_name": "acme/demo-repo",
                    "owner": { "login": "acme" }
                  }
                }
                """.getBytes(StandardCharsets.UTF_8);
        String signature = signatureVerifier.sign(body);

        mockMvc.perform(post("/api/webhooks/github")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-GitHub-Event", "pull_request")
                        .header("X-GitHub-Delivery", "delivery-001")
                        .header("X-Hub-Signature-256", signature)
                        .content(body))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("accepted"))
                .andExpect(jsonPath("$.repo").value("acme/demo-repo"))
                .andExpect(jsonPath("$.prNumber").value(101));

        ArgumentCaptor<ReviewTask> captor = ArgumentCaptor.forClass(ReviewTask.class);
        verify(dispatcher).dispatch(captor.capture());

        ReviewTask dispatched = captor.getValue();
        assertThat(dispatched.deliveryId()).isEqualTo("delivery-001");
        assertThat(dispatched.owner()).isEqualTo("acme");
        assertThat(dispatched.repo()).isEqualTo("demo-repo");
        assertThat(dispatched.prNumber()).isEqualTo(101);
        assertThat(dispatched.headSha()).isEqualTo("abc123head");
        assertThat(dispatched.title()).isEqualTo("Fix NPE in parser");
    }
}
