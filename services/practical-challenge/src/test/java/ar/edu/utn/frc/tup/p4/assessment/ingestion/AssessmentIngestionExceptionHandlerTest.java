package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.mock.http.MockHttpInputMessage;
import org.springframework.mock.web.MockHttpServletRequest;

import ar.edu.utn.frc.tup.p4.assessment.session.application.SessionPrincipal;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.SessionScope;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.SourceRateLimitedException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class AssessmentIngestionExceptionHandlerTest {

    private static final UUID SESSION_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private final AssessmentRejectionEvidencePort rejectionEvidence = mock(AssessmentRejectionEvidencePort.class);
    private final AssessmentIngestionExceptionHandler handler = new AssessmentIngestionExceptionHandler(
            Optional.of(rejectionEvidence));

    @Test
    void chainBreakProblemIncludesTheAuthoritativeClientAndReceiptHeads() {
        AssessmentIngestionException exception = new AssessmentIngestionException(
                AssessmentIngestionFailure.CHAIN_BREAK, 42, "a".repeat(64), "b".repeat(64));

        var response = handler.handle(exception);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isInstanceOf(ErrorApi.class);
        ErrorApi body = response.getBody();
        assertThat(body.getLastAcceptedSeq()).isEqualTo(42L);
        assertThat(body.getLastAcceptedHash()).isEqualTo("a".repeat(64));
        assertThat(body.getLastReceiptHash()).isEqualTo("b".repeat(64));
        assertThat(body.getType()).isEqualTo("https://tpi.utn.frc/errors/chain-break");
        assertThat(body.getCode()).isEqualTo("PRACTICAL_BATCH_CHAIN_BREAK");
        assertThat(body.getParams()).containsEntry("lastAcceptedSeq", 42L)
                .containsEntry("lastAcceptedHash", "a".repeat(64))
                .containsEntry("lastReceiptHash", "b".repeat(64));
    }

    @Test
    void rateLimitedProblemCarriesTheRetryAfterHeaderAndTheRateLimitedSlug() {
        var response = handler.handleRateLimited(new SourceRateLimitedException(7));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("7");
        ErrorApi body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType()).isEqualTo("https://tpi.utn.frc/errors/rate-limited");
        assertThat(body.getCode()).isEqualTo("RATE_LIMITED");
        assertThat(body.getParams()).containsEntry("retryAfterSeconds", 7L);
    }

    @Test
    void recordsBoundedEvidenceForATooLargeBodyInAnAuthenticatedSession() {
        MockHttpServletRequest request = authenticatedRequest();

        var response = handler.handleBodyFailure(new HttpMessageNotReadableException("too large",
                new AssessmentRequestBodyTooLargeException(), new MockHttpInputMessage(new byte[0])), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        verify(rejectionEvidence).record(any(AuthenticatedAssessmentSession.class), isNull(),
                eq(AssessmentIngestionFailure.BATCH_TOO_LARGE));
    }

    @Test
    void recordsBoundedEvidenceForAnUnreadableBodyInAnAuthenticatedSession() {
        MockHttpServletRequest request = authenticatedRequest();

        var response = handler.handleBodyFailure(new HttpMessageNotReadableException("bad json",
                new IllegalArgumentException("unexpected token"), new MockHttpInputMessage(new byte[0])), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verify(rejectionEvidence).record(any(AuthenticatedAssessmentSession.class), isNull(),
                eq(AssessmentIngestionFailure.MALFORMED));
    }

    @Test
    void recordsNoEvidenceWithoutAnAuthenticatedSession() {
        MockHttpServletRequest request = new MockHttpServletRequest();

        handler.handleBodyFailure(new HttpMessageNotReadableException("bad json",
                new IllegalArgumentException("unexpected token"), new MockHttpInputMessage(new byte[0])), request);

        verify(rejectionEvidence, never()).record(any(), any(), any());
    }

    @ParameterizedTest
    @CsvSource({
            "SIGNATURE_INVALID, 401, signature-invalid, PRACTICAL_SIGNATURE_INVALID",
            "DEVICE_KEY_MISMATCH, 401, signature-invalid, PRACTICAL_SIGNATURE_INVALID",
            "SESSION_MISMATCH, 401, session-revoked, PRACTICAL_SESSION_REVOKED",
            "IDEMPOTENCY_CONFLICT, 409, idempotency-conflict, PRACTICAL_IDEMPOTENCY_CONFLICT",
            "EVENT_ID_CONFLICT, 409, event-id-conflict, PRACTICAL_EVENT_ID_CONFLICT",
            "SESSION_NOT_ACTIVE, 409, session-not-active, PRACTICAL_SESSION_NOT_ACTIVE",
            "BATCH_TOO_LARGE, 413, batch-too-large, PRACTICAL_BATCH_TOO_LARGE",
            "BATCH_HASH_INVALID, 400, malformed, PRACTICAL_BATCH_MALFORMED",
            "MALFORMED, 400, malformed, PRACTICAL_BATCH_MALFORMED",
            "CHAIN_BREAK, 409, chain-break, PRACTICAL_BATCH_CHAIN_BREAK",
            "REPLAY, 409, chain-break, PRACTICAL_BATCH_CHAIN_BREAK",
            "WORKSPACE_NOT_READY, 409, workspace-not-ready, PRACTICAL_WORKSPACE_NOT_READY"
    })
    void mapsEveryVerdictToItsDocumentedProblemType(AssessmentIngestionFailure failure, int status,
            String typeSlug, String code) {
        var response = handler.handle(new AssessmentIngestionException(failure));

        assertThat(response.getStatusCode().value()).isEqualTo(status);
        ErrorApi body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType()).isEqualTo("https://tpi.utn.frc/errors/" + typeSlug);
        assertThat(body.getCode()).isEqualTo(code);
    }

    @Test
    void usesTheBaseChainBreakProblemWhenTheClientHeadsAreAbsent() {
        var response = handler.handle(new AssessmentIngestionException(AssessmentIngestionFailure.CHAIN_BREAK));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isInstanceOf(ErrorApi.class);
        ErrorApi body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.getType()).isEqualTo("https://tpi.utn.frc/errors/chain-break");
    }

    @Test
    void keepsTheRejectionWhenTheEvidenceRecorderThrows() {
        MockHttpServletRequest request = authenticatedRequest();
        doThrow(new IllegalStateException("evidence store is down"))
                .when(rejectionEvidence).record(any(), any(), any());

        var response = handler.handleBodyFailure(new HttpMessageNotReadableException("too large",
                new AssessmentRequestBodyTooLargeException(), new MockHttpInputMessage(new byte[0])), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
    }

    private MockHttpServletRequest authenticatedRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(SessionPrincipal.ATTRIBUTE, new SessionPrincipal(SESSION_ID, "attempt-1",
                "student-1", "key-1", "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=",
                Set.of(SessionScope.INGEST)));
        return request;
    }
}
