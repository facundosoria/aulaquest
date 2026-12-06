package ar.edu.utn.frc.tup.p4.assistant;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.assistant.application.AssistantService;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The assistant routes through the real security chain: the gateway identity filter must resolve the session
 * principal for {@code ai/completions} and its cancel subpath, and enforce the {@code assessment.ai} scope.
 */
@SpringBootTest(properties = {"app.assessment.mock.enabled=true", "app.assessment.pairing-pepper-ref=inline:test",
        "eureka.client.enabled=false", "spring.datasource.url=jdbc:h2:mem:assistant-security;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class AssistantCompletionsSecurityIntegrationTest {

    private static final String STUDENT = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String ALL_SCOPES = "assessment.ingest,assessment.git,assessment.ai,assessment.submit";
    private static final String WITHOUT_AI = "assessment.ingest,assessment.git,assessment.submit";

    @Autowired private MockMvc mvc;
    @Autowired private ApplicationContext context;
    @Autowired private PairingCodeService codes;
    @Autowired private ConsentCatalog consent;
    @MockitoBean private PracticalChallengeCatalog catalog;
    @MockitoBean private AssistantService assistant;
    private AttemptEntity attempt;
    private SessionTestClient.Paired session;

    @BeforeEach
    void pair() throws Exception {
        attempt = new AttemptFixture(context).createAttempt(STUDENT);
        session = new SessionTestClient(mvc, codes, consent, Instant::now).pair(attempt);
        when(catalog.typeOf(any())).thenReturn(ChallengeType.BUG_HUNTING);
        when(assistant.complete(any(), any(), any(), anyString())).thenReturn("{\"id\":\"answer\"}");
        when(assistant.cancel(any(), anyString())).thenReturn(true);
    }

    @Test
    void theCompletionsRouteReceivesTheSessionPrincipalOfTheGatewayHeaders() throws Exception {
        UUID key = UUID.randomUUID();
        UUID turn = UUID.randomUUID();

        completions(ALL_SCOPES, key, turn).andExpect(status().isOk()).andExpect(jsonPath("$.id").value("answer"));

        ArgumentCaptor<SessionPrincipal> principal = ArgumentCaptor.forClass(SessionPrincipal.class);
        verify(assistant).complete(principal.capture(), eq(key), eq(turn), anyString());
        assertThat(principal.getValue().sessionId()).hasToString(session.sessionId());
        assertThat(principal.getValue().attemptId()).isEqualTo(attempt.getId());
        assertThat(principal.getValue().studentId()).isEqualTo(STUDENT);
    }

    @Test
    void theCompletionsRouteNeedsTheAiScope() throws Exception {
        completions(WITHOUT_AI, UUID.randomUUID(), UUID.randomUUID()).andExpect(status().isForbidden());

        verify(assistant, never()).complete(any(), any(), any(), anyString());
    }

    @Test
    void theCancelRouteReceivesTheSessionPrincipalOfTheGatewayHeaders() throws Exception {
        cancel(ALL_SCOPES, "step-1").andExpect(status().isAccepted());

        ArgumentCaptor<SessionPrincipal> principal = ArgumentCaptor.forClass(SessionPrincipal.class);
        verify(assistant).cancel(principal.capture(), eq("step-1"));
        assertThat(principal.getValue().sessionId()).hasToString(session.sessionId());
        assertThat(principal.getValue().attemptId()).isEqualTo(attempt.getId());
    }

    @Test
    void theCancelRouteNeedsTheAiScope() throws Exception {
        cancel(WITHOUT_AI, "step-1").andExpect(status().isForbidden());

        verifyNoInteractions(assistant);
    }

    private ResultActions completions(String scopes, UUID key, UUID turn) throws Exception {
        return mvc.perform(post(base() + "/ai/completions").header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", attempt.getId()).header("X-Assessment-Scopes", scopes)
                .header("X-Assessment-Contract", "1.0").header("Idempotency-Key", key.toString())
                .header("X-AI-Turn-Id", turn.toString()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}]}"));
    }

    private ResultActions cancel(String scopes, String stepId) throws Exception {
        return mvc.perform(post(base() + "/ai/completions/" + stepId + "/cancel")
                .header("X-Principal-Type", "assessment").header("X-Attempt-Id", attempt.getId())
                .header("X-Assessment-Scopes", scopes).header("X-Assessment-Contract", "1.0"));
    }

    private String base() {
        return "/api/practical-challenge/assessment/sessions/" + session.sessionId();
    }
}
