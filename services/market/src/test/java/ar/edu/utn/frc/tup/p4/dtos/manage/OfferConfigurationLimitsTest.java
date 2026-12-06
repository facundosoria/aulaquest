package ar.edu.utn.frc.tup.p4.dtos.manage;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Limits of the mechanics of an offer, the same the front end shows (tpi-market#450). The goal
 * reward item validates the same DTO, so goals get them too.
 */
@DisplayName("Offer mechanics limits (tpi-market#450)")
class OfferConfigurationLimitsTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource({
        "charges, 99",
        "livesGranted, 10",
        "durationMinutes, 20160",
        "attempts, 99",
        "multiplier, 10.00"
    })
    void acceptsEachMechanicAtItsLimit(String field, String value) {
        assertThat(validator.validate(configuration(field, value))).isEmpty();
    }

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource({
        "charges, 100",
        "charges, 1000000",
        "livesGranted, 11",
        "livesGranted, 1000",
        "durationMinutes, 20161",
        "durationMinutes, 1000000000",
        "attempts, 100",
        "multiplier, 10.50",
        "multiplier, 10.01"
    })
    void rejectsEachMechanicPastItsLimit(String field, String value) {
        Set<ConstraintViolation<OfferConfigurationRequestDto>> violations =
                validator.validate(configuration(field, value));

        assertThat(violations).singleElement()
                .satisfies(violation -> assertThat(violation.getPropertyPath()).hasToString(field));
    }

    private static OfferConfigurationRequestDto configuration(String field, String value) {
        OfferConfigurationRequestDto.OfferConfigurationRequestDtoBuilder builder = OfferConfigurationRequestDto.builder();
        switch (field) {
            case "charges" -> builder.charges(Integer.valueOf(value));
            case "livesGranted" -> builder.livesGranted(Integer.valueOf(value));
            case "durationMinutes" -> builder.durationMinutes(Integer.valueOf(value));
            case "attempts" -> builder.attempts(Integer.valueOf(value));
            case "multiplier" -> builder.multiplier(new BigDecimal(value));
            default -> throw new IllegalArgumentException("Unknown mechanic " + field);
        }
        return builder.build();
    }
}
