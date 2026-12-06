package ar.edu.utn.frc.tup.p4.attempts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.config.CorrectionSignatureFilter;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.config.OrganizationContextInterceptor;
import ar.edu.utn.frc.tup.p4.platform.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.platform.web.EngineAuthzProblemFactory;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.ResultadoCorreccionRequest;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.error.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalDeliveryNotSupportedException;
import ar.edu.utn.frc.tup.p4.shared.events.ClosurePerformer;
import ar.edu.utn.frc.tup.p4.platform.web.GlobalExceptionHandler;
import ar.edu.utn.frc.tup.p4.platform.web.ProblemDetailsFactory;
import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptAnnulmentController;
import ar.edu.utn.frc.tup.p4.attempts.controller.AttemptDeliveryRejectionController;
import ar.edu.utn.frc.tup.p4.attempts.controller.CorrectionCallbackController;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptAnnulment;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptDeliveryRejection;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptCompletionService;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.context.annotation.Configuration;

/** HTTP contract tests for the new callback and annulment adapters. */
@SpringBootTest(classes = ClosureHttpTest.WebSlice.class)
@AutoConfigureMockMvc
class ClosureHttpTest {
    private static final String SECRET = "stub-secret-test";
    private static final UUID CHALLENGE_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID ATTEMPT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID STAFF_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final String CALLBACK_BODY = """
            {"nota":85.0,"score_uso_ia":null,"clave_idempotencia":"closure-http-key"}
            """;

    @Autowired MockMvc http;
    @MockitoBean AttemptCompletionService completion;
    @MockitoBean AttemptAnnulment annulment;
    @MockitoBean AttemptDeliveryRejection delivery;

    @Test
    void signedExactCallbackBytesAreAcceptedWithoutGatewayIdentity() throws Exception {
        http.perform(post("/api/intentos/{attemptId}/resultado", ATTEMPT_ID)
                        .header("X-Correction-Signature", signature(CALLBACK_BODY))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CALLBACK_BODY))
                .andExpect(status().isOk());

        ArgumentCaptor<ResultadoCorreccionRequest> request =
                ArgumentCaptor.forClass(ResultadoCorreccionRequest.class);
        verify(completion).process(eq(ATTEMPT_ID), request.capture());
        assertEquals("closure-http-key", request.getValue().idempotencyKey());
    }

    @Test
    void callbackReturns200OkWhenDeferredAwaitingFinalization() throws Exception {
        when(completion.deferIfAwaitingFinalization(eq(ATTEMPT_ID), any())).thenReturn(true);

        http.perform(post("/api/intentos/{attemptId}/resultado", ATTEMPT_ID)
                        .header("X-Correction-Signature", signature(CALLBACK_BODY))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CALLBACK_BODY))
                .andExpect(status().isOk());

        verify(completion).deferIfAwaitingFinalization(eq(ATTEMPT_ID), any());
        verify(completion, never()).process(any(), any());
    }

    @Test
    void callbackRejectsAValidSignatureForDifferentSerializedBytes() throws Exception {
        String signed = "{\"nota\":85.0,\"clave_idempotencia\":\"closure-http-key\"}";
        String sent = "{ \"nota\":85.0, \"clave_idempotencia\":\"closure-http-key\" }";
        http.perform(post("/api/intentos/{attemptId}/resultado", ATTEMPT_ID)
                        .header("X-Correction-Signature", signature(signed))
                        .header(IdentityHeaders.REQUEST_ID, "req-callback-signature")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sent))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/signature-invalid"))
                .andExpect(jsonPath("$.title").value("Invalid callback signature"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.detail")
                        .value("The correction callback does not contain a valid HMAC signature."))
                .andExpect(jsonPath("$.instance").value("/api/intentos/" + ATTEMPT_ID + "/resultado"))
                .andExpect(jsonPath("$.request_id").value("req-callback-signature"));

        verify(completion, never()).process(any(), any());
    }

    @Test
    void callbackWithoutSignatureIsRejectedWithoutCallingTheUseCase() throws Exception {
        http.perform(post("/api/intentos/{attemptId}/resultado", ATTEMPT_ID)
                        .header(IdentityHeaders.REQUEST_ID, "req-callback-missing-signature")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CALLBACK_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/signature-invalid"))
                .andExpect(jsonPath("$.title").value("Invalid callback signature"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.instance").value("/api/intentos/" + ATTEMPT_ID + "/resultado"))
                .andExpect(jsonPath("$.request_id").value("req-callback-missing-signature"));

        verify(completion, never()).process(any(), any());
    }

    @Test
    void callbackWithoutSignatureAnswersTheEngineSignatureCode() throws Exception {
        http.perform(post("/api/intentos/{attemptId}/resultado", ATTEMPT_ID)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CALLBACK_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("ENGINE_CALLBACK_SIGNATURE_INVALID"))
                .andExpect(jsonPath("$.params").isEmpty())
                .andExpect(jsonPath("$.errors").isEmpty())
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/signature-invalid"));

        verify(completion, never()).process(any(), any());
    }

    @Test
    void callbackWithMalformedSignatureIsRejectedWithoutCallingTheUseCase() throws Exception {
        http.perform(post("/api/intentos/{attemptId}/resultado", ATTEMPT_ID)
                        .header("X-Correction-Signature", "not-a-hex-signature")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(CALLBACK_BODY))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/signature-invalid"))
                .andExpect(jsonPath("$.title").value("Invalid callback signature"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.instance").value("/api/intentos/" + ATTEMPT_ID + "/resultado"));

        verify(completion, never()).process(any(), any());
    }

    @Test
    void callbackValidatesTheSignedBodyBeforeCallingTheUseCase() throws Exception {
        String body = "{\"nota\":85.0}";
        http.perform(post("/api/intentos/{attemptId}/resultado", ATTEMPT_ID)
                        .header("X-Correction-Signature", signature(body))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.title").value("Validation failed"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("The request is invalid."))
                .andExpect(jsonPath("$.violations[0].field").value("clave_idempotencia"))
                .andExpect(jsonPath("$.violations[0].code").value("NotBlank"));

        verify(completion, never()).process(any(), any());
    }

    @Test
    void callbackRejectsMalformedJsonWithInvalidRequestProblem() throws Exception {
        String body = "{not-json";
        http.perform(post("/api/intentos/{attemptId}/resultado", ATTEMPT_ID)
                        .header("X-Correction-Signature", signature(body))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/invalid-request"))
                .andExpect(jsonPath("$.title").value("Invalid request"))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value("The request is invalid."));

        verify(completion, never()).process(any(), any());
    }

    @Test
    void studentDeliveryRoutePreservesTheTypeSpecificRejection() throws Exception {
        String route = "/api/engine-challenge/challenges/" + CHALLENGE_ID
                + "/intentos/" + ATTEMPT_ID + "/entrega";
        when(delivery.reject(CHALLENGE_ID, ATTEMPT_ID, STAFF_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenThrow(new PracticalDeliveryNotSupportedException());

        http.perform(asUser(post(route), "STUDENT")
                        .content("{\"resolution\":{\"source\":\"ignored\"}}"))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type")
                        .value("https://tpi.utn.frc/errors/practical-delivery-not-supported"))
                .andExpect(jsonPath("$.title").value("Conflict"))
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.detail")
                        .value("The request conflicts with the current resource state."));

        verify(delivery).reject(CHALLENGE_ID, ATTEMPT_ID, STAFF_ID, TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    void missingAttemptReturnsNotFoundProblem() throws Exception {
        String route = "/api/engine-challenge/challenges/" + CHALLENGE_ID
                + "/intentos/" + ATTEMPT_ID + "/entrega";
        when(delivery.reject(CHALLENGE_ID, ATTEMPT_ID, STAFF_ID, TestOrganizations.TEST_ORGANIZATION))
                .thenThrow(new AttemptNotFoundException(ATTEMPT_ID));

        http.perform(asUser(post(route), "STUDENT")
                        .content("{\"resolution\":{\"source\":\"ignored\"}}"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/attempt-not-found"))
                .andExpect(jsonPath("$.title").value("Not Found"))
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.detail").value("The requested resource was not found."));
    }

    @Test
    void annulmentPreservesStaffPerformerAndResponseContract() throws Exception {
        AttemptEntity attempt = AttemptEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(ATTEMPT_ID)
                .status(AttemptStatus.FAILED)
                .closureReason("CANCELLED")
                .completedAt(LocalDateTime.of(2026, 9, 20, 20, 0))
                .build();
        when(annulment.annul(any(), any(), any(), any(), any())).thenReturn(attempt);
        String route = "/api/engine-challenge/challenges/" + CHALLENGE_ID
                + "/intentos/" + ATTEMPT_ID + "/anulacion";

        http.perform(asUser(post(route), "PROFESSOR")
                        .content("{\"reason\":\"Roadmap node removed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempt_id").value(ATTEMPT_ID.toString()))
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.closure_reason").value("CANCELLED"));

        verify(annulment).annul(CHALLENGE_ID, ATTEMPT_ID, "Roadmap node removed",
                ClosurePerformer.staff(STAFF_ID, false), TestOrganizations.TEST_ORGANIZATION);
    }

    @Test
    void annulmentKeepsTheStaffRoleGuard() throws Exception {
        String route = "/api/engine-challenge/challenges/" + CHALLENGE_ID
                + "/intentos/" + ATTEMPT_ID + "/anulacion";

        http.perform(asUser(post(route), "STUDENT").content("{\"reason\":\"Not allowed\"}"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/access-denied"))
                .andExpect(jsonPath("$.title").value("Access denied"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail")
                        .value("You do not have permission for this operation."))
                .andExpect(jsonPath("$.request_id").value("req-staff-guard"));

        verify(annulment, never()).annul(any(), any(), any(), any(), any());
    }

    @Test
    void annulmentRejectsValidationFailuresWithViolations() throws Exception {
        String route = "/api/engine-challenge/challenges/" + CHALLENGE_ID
                + "/intentos/" + ATTEMPT_ID + "/anulacion";

        http.perform(asUser(post(route), "PROFESSOR").content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/validation-failed"))
                .andExpect(jsonPath("$.violations[0].field").value("reason"));

        verify(annulment, never()).annul(any(), any(), any(), any(), any());
    }

    private MockHttpServletRequestBuilder asUser(MockHttpServletRequestBuilder request, String role) {
        return request.header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, STAFF_ID)
                .header(IdentityHeaders.USER_ROLES, role)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                .header(IdentityHeaders.REQUEST_ID, "req-staff-guard")
                .contentType(MediaType.APPLICATION_JSON);
    }

    private static String signature(String body) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({SecurityConfig.class, GatewayIdentityFilter.class, CorrectionSignatureFilter.class,
            OrganizationContextInterceptor.class,
            ProblemDetailsFactory.class, GlobalExceptionHandler.class, EngineAuthzProblemFactory.class,
            CorrectionCallbackController.class, AttemptAnnulmentController.class,
            AttemptDeliveryRejectionController.class})
    static class WebSlice {
    }
}
