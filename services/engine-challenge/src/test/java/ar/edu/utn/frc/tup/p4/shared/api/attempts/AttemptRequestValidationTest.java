package ar.edu.utn.frc.tup.p4.shared.api.attempts;

import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests validating constraints and constructors for {@link AttemptStartRequest}
 * and {@link AttemptDeliveryRequest}.
 */
class AttemptRequestValidationTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("AttemptStartRequest passes validation when all mandatory fields are present")
    void startRequestValidWhenFieldsPresent() {
        AttemptStartRequest request = new AttemptStartRequest(
                UUID.randomUUID(),
                UUID.randomUUID(),
                AttemptType.NORMAL);

        assertThat(validator.validate(request)).isEmpty();
        assertThat(request.isMandatory()).isNull();
    }

    @Test
    @DisplayName("AttemptStartRequest reports constraint violations when required fields are null")
    void startRequestFailsValidationOnNulls() {
        AttemptStartRequest nullCourse = new AttemptStartRequest(null, UUID.randomUUID(), AttemptType.NORMAL);
        assertThat(validator.validate(nullCourse)).hasSize(1);

        AttemptStartRequest nullNode = new AttemptStartRequest(UUID.randomUUID(), null, AttemptType.NORMAL);
        assertThat(validator.validate(nullNode)).hasSize(1);

        AttemptStartRequest nullType = new AttemptStartRequest(UUID.randomUUID(), UUID.randomUUID(), null);
        assertThat(validator.validate(nullType)).hasSize(1);

        AttemptStartRequest allNull = new AttemptStartRequest(null, null, null, null);
        assertThat(validator.validate(allNull)).hasSize(3);
    }

    @Test
    @DisplayName("AttemptDeliveryRequest validates non-null resolution node")
    void deliveryRequestValidatesNonNullResolution() {
        AttemptDeliveryRequest invalid = new AttemptDeliveryRequest(null);
        assertThat(validator.validate(invalid)).hasSize(1);
    }

    @Test
    @DisplayName("ManualGradeRequest validates non-null and decimal range 0 to 1000")
    void manualGradeRequestValidatesRange() {
        ManualGradeRequest valid = new ManualGradeRequest(new java.math.BigDecimal("85.5"));
        assertThat(validator.validate(valid)).isEmpty();

        ManualGradeRequest nullScore = new ManualGradeRequest(null);
        assertThat(validator.validate(nullScore)).hasSize(1);

        ManualGradeRequest negative = new ManualGradeRequest(new java.math.BigDecimal("-0.01"));
        assertThat(validator.validate(negative)).hasSize(1);

        ManualGradeRequest tooHigh = new ManualGradeRequest(new java.math.BigDecimal("1000.01"));
        assertThat(validator.validate(tooHigh)).hasSize(1);
    }

    @Test
    @DisplayName("AttemptAnnulmentRequest validates non-blank reason")
    void attemptAnnulmentRequestValidatesNotBlankReason() {
        AttemptAnnulmentRequest valid = new AttemptAnnulmentRequest("Abandono justificado");
        assertThat(validator.validate(valid)).isEmpty();

        AttemptAnnulmentRequest nullReason = new AttemptAnnulmentRequest(null);
        assertThat(validator.validate(nullReason)).hasSize(1);

        AttemptAnnulmentRequest blankReason = new AttemptAnnulmentRequest("   ");
        assertThat(validator.validate(blankReason)).hasSize(1);
    }
}
