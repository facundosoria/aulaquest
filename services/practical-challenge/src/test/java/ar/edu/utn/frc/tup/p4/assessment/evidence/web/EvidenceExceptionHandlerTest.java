package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.EvidenceErasureException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.TelemetryQueryException;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.ValidationFixtures;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import static org.assertj.core.api.Assertions.assertThat;

/** Code, params and errors emitted by the evidence advice. */
class EvidenceExceptionHandlerTest {

    private static final String TYPE_PREFIX = "https://tpi.utn.frc/errors/";

    private final EvidenceExceptionHandler handler = new EvidenceExceptionHandler();

    @Test
    void mapsEveryTelemetryFailureToItsCode() {
        assertTelemetry(TelemetryQueryException.Code.INVALID_RANGE, HttpStatus.BAD_REQUEST,
                "PRACTICAL_TELEMETRY_RANGE_INVALID", "invalid-telemetry-range");
        assertTelemetry(TelemetryQueryException.Code.INVALID_BUCKET, HttpStatus.BAD_REQUEST,
                "PRACTICAL_TELEMETRY_BUCKET_INVALID", "invalid-telemetry-bucket");
        assertTelemetry(TelemetryQueryException.Code.BUDGET_EXCEEDED, HttpStatus.UNPROCESSABLE_ENTITY,
                "PRACTICAL_TELEMETRY_BUDGET_EXCEEDED", "telemetry-budget-exceeded");
    }

    @Test
    void keepsTheRetryHintOfABusyTelemetryRead() {
        ResponseEntity<ErrorApi> response = handler.telemetryFailure(
                new TelemetryQueryException(TelemetryQueryException.Code.BUSY));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("private, no-store");
        assertThat(response.getBody().getCode()).isEqualTo("RATE_LIMITED");
        assertThat(response.getBody().getType()).isEqualTo(TYPE_PREFIX + "telemetry-busy");
        assertThat(response.getBody().getParams()).containsEntry("retryAfterSeconds", 1);
    }

    @Test
    void keepsTheRetryHintOfAnUnavailableTelemetryRead() {
        ResponseEntity<ErrorApi> response = handler.telemetryFailure(
                new TelemetryQueryException(TelemetryQueryException.Code.UNAVAILABLE));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getHeaders().getFirst("Retry-After")).isEqualTo("1");
        assertThat(response.getBody().getCode()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(response.getBody().getParams()).containsEntry("retryAfterSeconds", 1);
    }

    @Test
    void reportsEveryInvalidFieldOfAnInvalidBodyAndKeepsTheFixedText() throws Exception {
        ResponseEntity<ErrorApi> response = handler.invalidBody(ValidationFixtures.invalidBody());

        assertThat(response.getBody().getCode()).isEqualTo("VALIDATION_ERROR");
        assertThat(response.getBody().getMessage()).isEqualTo("The submitted data is not valid");
        assertThat(response.getBody().getErrors()).extracting("field")
                .containsExactlyInAnyOrder("name", "code", "quantity", "email");
    }

    @Test
    void mapsAnUnreadableBodyAndABadQueryToTheirCodes() {
        assertThat(handler.unreadableBody(null).getBody().getCode()).isEqualTo("BAD_REQUEST");
        assertThat(handler.invalidQuery(new IllegalArgumentException("secret cursor")).getBody().getCode())
                .isEqualTo("PRACTICAL_EVIDENCE_QUERY_INVALID");
        assertThat(handler.invalidQuery(new IllegalArgumentException("secret cursor")).getBody().getMessage())
                .doesNotContain("secret");
    }

    @Test
    void mapsAMistypedBucketToTheTelemetryBucketCode() {
        MethodArgumentTypeMismatchException mismatch = new MethodArgumentTypeMismatchException(
                "abc", Integer.class, "bucket_seconds", null, null);

        assertThat(handler.invalidQuery(mismatch).getBody().getCode())
                .isEqualTo("PRACTICAL_TELEMETRY_BUCKET_INVALID");
    }

    @Test
    void mapsAnInvalidErasureReasonToAValidationErrorOnTheReasonField() {
        ErrorApi body = handler.erasureFailure(
                new EvidenceErasureException(EvidenceErasureException.Code.INVALID_REASON)).getBody();

        assertThat(body.getCode()).isEqualTo("VALIDATION_ERROR");
        assertThat(body.getType()).isEqualTo(TYPE_PREFIX + "validation-error");
        assertThat(body.getErrors()).singleElement().satisfies(error -> {
            assertThat(error.getField()).isEqualTo("reason");
            assertThat(error.getCode()).isEqualTo("VALIDATION_REQUIRED");
        });
    }

    @Test
    void mapsTheOtherErasureFailuresToTheirCodes() {
        assertErasure(EvidenceErasureException.Code.ALREADY_ERASED, "PRACTICAL_PAYLOAD_ALREADY_ERASED",
                "payload-already-erased");
        assertErasure(EvidenceErasureException.Code.NOT_ERASABLE, "PRACTICAL_EVENT_NOT_ERASABLE",
                "event-not-erasable");
        assertErasure(EvidenceErasureException.Code.CLEARING_FAILED, "PRACTICAL_ERASURE_FAILED", "erasure-failed");
    }

    @Test
    void marksTheCourseDependencyOfAnUnavailableMembership() {
        ErrorApi body = handler.teachingMembershipUnavailable(
                new TeachingMembershipUnavailableException(new RuntimeException("down"))).getBody();

        assertThat(body.getCode()).isEqualTo("SERVICE_UNAVAILABLE");
        assertThat(body.getType()).isEqualTo(TYPE_PREFIX + "teaching-membership-unavailable");
        assertThat(body.getParams()).containsEntry("dependency", "courses");
    }

    private void assertTelemetry(TelemetryQueryException.Code failure, HttpStatus status, String code, String slug) {
        ResponseEntity<ErrorApi> response = handler.telemetryFailure(new TelemetryQueryException(failure));

        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody().getCode()).isEqualTo(code);
        assertThat(response.getBody().getType()).isEqualTo(TYPE_PREFIX + slug);
        assertThat(response.getHeaders().getCacheControl()).isEqualTo("private, no-store");
        assertThat(response.getHeaders().containsHeader("Retry-After")).isFalse();
    }

    private void assertErasure(EvidenceErasureException.Code failure, String code, String slug) {
        ErrorApi body = handler.erasureFailure(new EvidenceErasureException(failure)).getBody();

        assertThat(body.getCode()).isEqualTo(code);
        assertThat(body.getType()).isEqualTo(TYPE_PREFIX + slug);
    }
}
