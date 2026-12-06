package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * BDD scenario 1 of HU14 (14-T4): configuring a threshold, on the limits of
 * its validation. A boundary that touches the rule is accepted and the
 * smallest step past it (0.01, the scale of the column) is rejected.
 */
@Tag("unit")
@DisplayName("HU14 threshold configuration on its validation limits (14-T4)")
class AlertThresholdLimitsValidationTest {

    private static final int COURSE_ID_MAX_LENGTH = 64;

    private final AlertThresholdValidator validator = new AlertThresholdValidator();

    @ParameterizedTest(name = "min {0}, max {1} is accepted")
    @CsvSource({"50, 50", "0, 0", "0, 100", "49.99, 50"})
    @DisplayName("Equal boundaries and zero are valid limits")
    void validateRequest_boundariesOnTheRule_isAccepted(String min, String max) {
        // GIVEN
        AlertThresholdRequestDto request = request(new BigDecimal(min), new BigDecimal(max));

        // WHEN
        Executable validation = () -> validator.validateRequest(request);

        // THEN
        assertDoesNotThrow(validation);
    }

    @ParameterizedTest(name = "min {0}, max {1} is rejected: {2}")
    @CsvSource({
        "50.01, 50, Minimum value cannot be greater than maximum value",
        "-0.01, 50, Minimum value cannot be negative",
        "0, -0.01, Maximum value cannot be negative"
    })
    @DisplayName("The smallest step past a rule is rejected with its reason")
    void validateRequest_oneStepPastTheRule_isRejected(String min, String max, String reason) {
        // GIVEN
        AlertThresholdRequestDto request = request(new BigDecimal(min), new BigDecimal(max));

        // WHEN
        Executable validation = () -> validator.validateRequest(request);

        // THEN
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class, validation);
        assertEquals(reason, rejected.getMessage());
    }

    @Test
    @DisplayName("Only a minimum boundary is a valid threshold")
    void validateRequest_onlyMinimumProvided_isAccepted() {
        // GIVEN
        AlertThresholdRequestDto onlyMinimum = request(BigDecimal.TEN, null);

        // WHEN
        Executable validation = () -> validator.validateRequest(onlyMinimum);

        // THEN
        assertDoesNotThrow(validation);
    }

    @Test
    @DisplayName("Only a maximum boundary is a valid threshold")
    void validateRequest_onlyMaximumProvided_isAccepted() {
        // GIVEN
        AlertThresholdRequestDto onlyMaximum = request(null, BigDecimal.TEN);

        // WHEN
        Executable validation = () -> validator.validateRequest(onlyMaximum);

        // THEN
        assertDoesNotThrow(validation);
    }

    @Test
    @DisplayName("A course id of exactly 64 characters is accepted")
    void sanitizeCourseId_exactlyTheMaximumLength_isAccepted() {
        // GIVEN
        String courseId = "C".repeat(COURSE_ID_MAX_LENGTH);

        // WHEN
        String sanitized = validator.sanitizeCourseId(courseId);

        // THEN
        assertEquals(courseId, sanitized);
    }

    @Test
    @DisplayName("A course id of 65 characters, one past the column, is rejected")
    void sanitizeCourseId_onePastTheMaximumLength_isRejected() {
        // GIVEN
        String courseId = "C".repeat(COURSE_ID_MAX_LENGTH + 1);

        // WHEN
        Executable sanitize = () -> validator.sanitizeCourseId(courseId);

        // THEN
        IllegalArgumentException rejected = assertThrows(IllegalArgumentException.class, sanitize);
        assertEquals("Course ID must not exceed 64 characters", rejected.getMessage());
    }

    @Test
    @DisplayName("Spaces around a 64 character course id do not count against its length")
    void sanitizeCourseId_maximumLengthWithSpaces_isTrimmedAndAccepted() {
        // GIVEN
        String courseId = "C".repeat(COURSE_ID_MAX_LENGTH);

        // WHEN
        String sanitized = validator.sanitizeCourseId("  " + courseId + "  ");

        // THEN
        assertEquals(courseId, sanitized);
    }

    private static AlertThresholdRequestDto request(BigDecimal min, BigDecimal max) {
        return AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .courseId("CURS-LIMIT")
                .minValue(min)
                .maxValue(max)
                .build();
    }
}
