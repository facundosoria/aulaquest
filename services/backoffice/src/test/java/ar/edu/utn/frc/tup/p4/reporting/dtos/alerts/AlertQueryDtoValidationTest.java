package ar.edu.utn.frc.tup.p4.reporting.dtos.alerts;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Bean validation of the pagination query bounds (S3 pagination).
 * The controller relies on these constraints to reject out-of-range
 * page/size values with a 400 instead of coercing them.
 */
@Tag("unit")
@DisplayName("AlertQueryDto pagination bounds validation")
class AlertQueryDtoValidationTest {

    private Validator validator;

    @BeforeEach
    void setUp() {
        final ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @Test
    @DisplayName("validate: default query is valid")
    void validate_defaults_isValid() {
        // GIVEN
        final AlertQueryDto query = new AlertQueryDto();

        // WHEN
        final Set<ConstraintViolation<AlertQueryDto>> violations = validator.validate(query);

        // THEN
        assertTrue(violations.isEmpty());
    }

    @Test
    @DisplayName("validate: size below the minimum is rejected")
    void validate_sizeBelowMinimum_isRejected() {
        // GIVEN
        final AlertQueryDto query = new AlertQueryDto();
        query.setSize(0);

        // WHEN
        final Set<ConstraintViolation<AlertQueryDto>> violations = validator.validate(query);

        // THEN
        assertEquals(1, violations.size());
    }

    @Test
    @DisplayName("validate: size above the maximum is rejected")
    void validate_sizeAboveMaximum_isRejected() {
        // GIVEN
        final AlertQueryDto query = new AlertQueryDto();
        query.setSize(101);

        // WHEN
        final Set<ConstraintViolation<AlertQueryDto>> violations = validator.validate(query);

        // THEN
        assertEquals(1, violations.size());
    }

    @Test
    @DisplayName("validate: negative page is rejected")
    void validate_negativePage_isRejected() {
        // GIVEN
        final AlertQueryDto query = new AlertQueryDto();
        query.setPage(-1);

        // WHEN
        final Set<ConstraintViolation<AlertQueryDto>> violations = validator.validate(query);

        // THEN
        assertEquals(1, violations.size());
    }

    @Test
    @DisplayName("validate: boundary sizes are accepted")
    void validate_boundarySizes_areValid() {
        // GIVEN
        final AlertQueryDto minimum = new AlertQueryDto();
        minimum.setSize(AlertQueryDto.MIN_SIZE);
        final AlertQueryDto maximum = new AlertQueryDto();
        maximum.setSize(AlertQueryDto.MAX_SIZE);

        // WHEN
        final int minimumViolations = validator.validate(minimum).size();
        final int maximumViolations = validator.validate(maximum).size();

        // THEN
        assertEquals(0, minimumViolations);
        assertEquals(0, maximumViolations);
    }
}
