package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.reporting.dtos.alerts.AlertThresholdRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertIndicator;
import ar.edu.utn.frc.tup.p4.reporting.entities.AlertThreshold;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Unit tests for {@link AlertThresholdValidator}.
 */
@Tag("unit")
@DisplayName("Unit tests for AlertThresholdValidator")
class AlertThresholdValidatorTest {

    private AlertThresholdValidator validator;

    @BeforeEach
    void setUp() {
        validator = new AlertThresholdValidator();
    }

    @Test
    @DisplayName("validateRequest: null request throws IllegalArgumentException")
    void validateRequest_nullRequest_throwsException() {
        // GIVEN
        final AlertThresholdRequestDto request = null;

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        final IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                call
        );
        assertEquals("Threshold request payload must not be null", ex.getMessage());
    }

    @Test
    @DisplayName("validateRequest: null indicator throws IllegalArgumentException")
    void validateRequest_nullIndicator_throwsException() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .minValue(BigDecimal.valueOf(10))
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        final IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                call
        );
        assertEquals("Indicator is mandatory", ex.getMessage());
    }

    @Test
    @DisplayName("validateRequest: both boundaries null throws IllegalArgumentException")
    void validateRequest_bothBoundariesNull_throwsException() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.CSAT_SATISFACTION)
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        final IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                call
        );
        assertEquals("At least one boundary (min_value or max_value) must be provided", ex.getMessage());
    }

    @Test
    @DisplayName("validateRequest: negative minValue throws IllegalArgumentException")
    void validateRequest_negativeMinValue_throwsException() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.CSAT_SATISFACTION)
                .minValue(BigDecimal.valueOf(-1))
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        final IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                call
        );
        assertEquals("Minimum value cannot be negative", ex.getMessage());
    }

    @Test
    @DisplayName("validateRequest: negative maxValue throws IllegalArgumentException")
    void validateRequest_negativeMaxValue_throwsException() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.CSAT_SATISFACTION)
                .maxValue(BigDecimal.valueOf(-5))
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        final IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                call
        );
        assertEquals("Maximum value cannot be negative", ex.getMessage());
    }

    @Test
    @DisplayName("validateRequest: min greater than max throws IllegalArgumentException")
    void validateRequest_minGreaterThanMax_throwsException() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.CSAT_SATISFACTION)
                .minValue(BigDecimal.valueOf(80))
                .maxValue(BigDecimal.valueOf(20))
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        final IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                call
        );
        assertEquals("Minimum value cannot be greater than maximum value", ex.getMessage());
    }

    @Test
    @DisplayName("validateRequest: valid request passes successfully")
    void validateRequest_validRequest_doesNotThrow() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.CSAT_SATISFACTION)
                .minValue(BigDecimal.valueOf(10))
                .maxValue(BigDecimal.valueOf(90))
                .build();

        // WHEN
        validator.validateRequest(request);

        // THEN - no exception thrown
        assertNotNull(request);
    }

    @Test
    @DisplayName("validateUpdate: modifying indicator throws IllegalArgumentException")
    void validateUpdate_differentIndicator_throwsException() {
        // GIVEN
        final AlertThreshold existing = new AlertThreshold();
        existing.setIndicator(AlertIndicator.CSAT_SATISFACTION);
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.DROPOUT_RATE)
                .build();

        // WHEN
        final Executable call = () -> validator.validateUpdate(existing, request, null);

        // THEN
        final IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                call
        );
        assertEquals(
                "Cannot modify indicator of an existing threshold; create a new threshold instead",
                ex.getMessage()
        );
    }

    @Test
    @DisplayName("validateUpdate: modifying courseId throws IllegalArgumentException")
    void validateUpdate_differentCourseId_throwsException() {
        // GIVEN
        final AlertThreshold existing = new AlertThreshold();
        existing.setIndicator(AlertIndicator.CSAT_SATISFACTION);
        existing.setCourseId("COURSE-A");
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .courseId("COURSE-B")
                .build();

        // WHEN
        final Executable call = () -> validator.validateUpdate(existing, request, "COURSE-B");

        // THEN
        final IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                call
        );
        assertEquals(
                "Cannot modify course_id of an existing threshold; create a new threshold instead",
                ex.getMessage()
        );
    }

    @Test
    @DisplayName("sanitizeCourseId: null or blank returns null")
    void sanitizeCourseId_nullOrBlank_returnsNull() {
        // GIVEN
        final String nullCourse = null;
        final String emptyCourse = "";
        final String whitespaceCourse = "   ";

        // WHEN
        final String res1 = validator.sanitizeCourseId(nullCourse);
        final String res2 = validator.sanitizeCourseId(emptyCourse);
        final String res3 = validator.sanitizeCourseId(whitespaceCourse);

        // THEN
        assertNull(res1);
        assertNull(res2);
        assertNull(res3);
    }

    @Test
    @DisplayName("sanitizeCourseId: ALL scope marker throws IllegalArgumentException")
    void sanitizeCourseId_allMarker_throwsException() {
        // GIVEN
        final String uppercaseAll = "ALL";
        final String lowercaseAll = "all";

        // WHEN
        final Executable callUppercase = () -> validator.sanitizeCourseId(uppercaseAll);
        final Executable callLowercase = () -> validator.sanitizeCourseId(lowercaseAll);

        // THEN
        final IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                callUppercase
        );
        assertEquals("Course ID cannot be the reserved scope marker 'ALL'", ex.getMessage());

        assertThrows(
                IllegalArgumentException.class,
                callLowercase
        );
    }

    @Test
    @DisplayName("sanitizeCourseId: length exceeding 64 characters throws IllegalArgumentException")
    void sanitizeCourseId_exceedingMaxLength_throwsException() {
        // GIVEN
        final String longCourseId = "A".repeat(65);

        // WHEN
        final Executable call = () -> validator.sanitizeCourseId(longCourseId);

        // THEN
        final IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                call
        );
        assertEquals("Course ID must not exceed 64 characters", ex.getMessage());
    }

    @Test
    @DisplayName("sanitizeCourseId: valid course ID is trimmed and returned")
    void sanitizeCourseId_validCourse_returnsTrimmed() {
        // GIVEN
        final String raw = "  COURSE-101  ";

        // WHEN
        final String sanitized = validator.sanitizeCourseId(raw);

        // THEN
        assertEquals("COURSE-101", sanitized);
    }

    @Test
    @DisplayName("validateUpdate: matching courseId and null indicator is accepted")
    void validateUpdate_matchingCourseId_doesNotThrow() {
        // GIVEN
        final AlertThreshold existing = new AlertThreshold();
        existing.setIndicator(AlertIndicator.CSAT_SATISFACTION);
        existing.setCourseId("COURSE-A");
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .courseId("COURSE-A")
                .build();

        // WHEN
        final Executable call = () -> validator.validateUpdate(existing, request, "COURSE-A");

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("validateUpdate: null courseId is ignored and does not throw")
    void validateUpdate_nullCourseId_doesNotThrow() {
        // GIVEN
        final AlertThreshold existing = new AlertThreshold();
        existing.setIndicator(AlertIndicator.CSAT_SATISFACTION);
        existing.setCourseId("COURSE-A");
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder().build();

        // WHEN
        final Executable call = () -> validator.validateUpdate(existing, request, null);

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("validateUpdate: identical non-null indicator and courseId does not throw")
    void validateUpdate_sameIndicatorAndCourseId_doesNotThrow() {
        // GIVEN
        final AlertThreshold existing = new AlertThreshold();
        existing.setIndicator(AlertIndicator.CSAT_SATISFACTION);
        existing.setCourseId("COURSE-A");
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.CSAT_SATISFACTION)
                .courseId("COURSE-A")
                .build();

        // WHEN
        final Executable call = () -> validator.validateUpdate(existing, request, "COURSE-A");

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("validateRequest: positive maxValue without minValue does not throw")
    void validateRequest_maxOnlyPositive_doesNotThrow() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.CSAT_SATISFACTION)
                .maxValue(BigDecimal.valueOf(90))
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("validateRequest: positive minValue without maxValue does not throw")
    void validateRequest_minOnlyPositive_doesNotThrow() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.CSAT_SATISFACTION)
                .minValue(BigDecimal.valueOf(10))
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("sanitizeCourseId: exactly 64 characters is accepted (upper length boundary)")
    void sanitizeCourseId_exactlyMaxLength_returnsSame() {
        // GIVEN
        final String courseId = "A".repeat(64);

        // WHEN
        final String sanitized = validator.sanitizeCourseId(courseId);

        // THEN
        assertEquals(courseId, sanitized);
    }

    @Test
    @DisplayName("sanitizeCourseId: mixed-case ALL marker is rejected case-insensitively")
    void sanitizeCourseId_mixedCaseAllMarker_throwsException() {
        // GIVEN
        final String mixedCase = "AlL";

        // WHEN
        final Executable call = () -> validator.sanitizeCourseId(mixedCase);

        // THEN
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, call);
        assertEquals("Course ID cannot be the reserved scope marker 'ALL'", ex.getMessage());
    }

    @Test
    @DisplayName("sanitizeCourseId: a tab-only string is treated as blank and returns null")
    void sanitizeCourseId_tabOnly_returnsNull() {
        // GIVEN
        final String tabOnly = "\t";

        // WHEN
        final String sanitized = validator.sanitizeCourseId(tabOnly);

        // THEN
        assertNull(sanitized);
    }

    @Test
    @DisplayName("validateRequest: min equal to max is accepted (closed boundary)")
    void validateRequest_minEqualsMax_doesNotThrow() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .minValue(BigDecimal.valueOf(50))
                .maxValue(BigDecimal.valueOf(50))
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("validateRequest: both boundaries at zero are accepted")
    void validateRequest_bothZero_doesNotThrow() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.DROPOUT_RATE)
                .minValue(BigDecimal.ZERO)
                .maxValue(BigDecimal.ZERO)
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        assertDoesNotThrow(call);
    }

    @Test
    @DisplayName("validateRequest: negative min is reported before a negative max")
    void validateRequest_bothNegative_reportsMinimumFirst() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .minValue(BigDecimal.valueOf(-1))
                .maxValue(BigDecimal.valueOf(-2))
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, call);
        assertEquals("Minimum value cannot be negative", ex.getMessage());
    }

    @Test
    @DisplayName("validateRequest: duration less than 15 throws IllegalArgumentException")
    void validateRequest_durationLessThan15_throwsException() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .minValue(BigDecimal.valueOf(10))
                .durationMinutes(10)
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, call);
        assertEquals("Duration minutes must be at least 15 and a multiple of 15", ex.getMessage());
    }

    @Test
    @DisplayName("validateRequest: duration not multiple of 15 throws IllegalArgumentException")
    void validateRequest_durationNotMultipleOf15_throwsException() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .minValue(BigDecimal.valueOf(10))
                .durationMinutes(20)
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, call);
        assertEquals("Duration minutes must be at least 15 and a multiple of 15", ex.getMessage());
    }

    @Test
    @DisplayName("validateRequest: duration null or valid multiple of 15 succeeds")
    void validateRequest_validDuration_succeeds() {
        // GIVEN
        final AlertThresholdRequestDto requestNull = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .minValue(BigDecimal.valueOf(10))
                .durationMinutes(null)
                .build();
        final AlertThresholdRequestDto request15 = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .minValue(BigDecimal.valueOf(10))
                .durationMinutes(15)
                .build();
        final AlertThresholdRequestDto request60 = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .minValue(BigDecimal.valueOf(10))
                .durationMinutes(60)
                .build();

        // WHEN / THEN
        assertDoesNotThrow(() -> validator.validateRequest(requestNull));
        assertDoesNotThrow(() -> validator.validateRequest(request15));
        assertDoesNotThrow(() -> validator.validateRequest(request60));
    }

    @Test
    @DisplayName("validateRequest: percentage indicator exceeding 100 on min throws IllegalArgumentException")
    void validateRequest_percentageMinExceeds100_throwsException() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.FAILURE_RATE)
                .minValue(new BigDecimal("100.01"))
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, call);
        assertEquals("Minimum value cannot exceed 100%", ex.getMessage());
    }

    @Test
    @DisplayName("validateRequest: percentage indicator exceeding 100 on max throws IllegalArgumentException")
    void validateRequest_percentageMaxExceeds100_throwsException() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.HIGH_RISK_STUDENTS_RATE)
                .maxValue(new BigDecimal("150.00"))
                .build();

        // WHEN
        final Executable call = () -> validator.validateRequest(request);

        // THEN
        final IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, call);
        assertEquals("Maximum value cannot exceed 100%", ex.getMessage());
    }

    @Test
    @DisplayName("validateRequest: percentage indicator exactly 100 succeeds")
    void validateRequest_percentageAt100_succeeds() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.DROPOUT_RATE)
                .minValue(BigDecimal.ZERO)
                .maxValue(new BigDecimal("100.00"))
                .build();

        // WHEN / THEN
        assertDoesNotThrow(() -> validator.validateRequest(request));
    }

    @Test
    @DisplayName("validateRequest: non percentage indicator exceeding 100 succeeds")
    void validateRequest_inactivityDaysExceeding100_succeeds() {
        // GIVEN
        final AlertThresholdRequestDto request = AlertThresholdRequestDto.builder()
                .indicator(AlertIndicator.INACTIVITY_DAYS)
                .minValue(new BigDecimal("120"))
                .maxValue(new BigDecimal("365"))
                .build();

        // WHEN / THEN
        assertDoesNotThrow(() -> validator.validateRequest(request));
    }
}
