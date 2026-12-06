package ar.edu.utn.frc.tup.p4.dtos.manage;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.json.JsonMapper;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The credits of an AI credits package arrive as an exact integer within the publication form's limit. */
class OfferConfigurationCreditsQuantityTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private static ValidatorFactory factory;

    private static Validator validator;

    @BeforeAll
    static void openValidator() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        factory.close();
    }

    @Test
    void creditsAtTheLimitAreValid() {
        assertThat(violations(read("{\"credits_quantity\":10000}"))).isEmpty();
    }

    @Test
    void creditsAboveTheLimitAreRejected() {
        assertThat(violations(read("{\"credits_quantity\":10010}")))
                .extracting(ConstraintViolation::getMessage)
                .containsExactly("La cantidad de créditos no puede superar los 10000.");
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"50\"", "50.0", "5e1", "true", "2147483650"})
    void creditsThatAreNotAnExactIntegerAreRejected(String value) {
        assertThatThrownBy(() -> read("{\"credits_quantity\":" + value + "}"))
                .isInstanceOf(MismatchedInputException.class);
    }

    private static OfferConfigurationRequestDto read(String json) {
        return JSON.readValue(json, OfferConfigurationRequestDto.class);
    }

    private static Set<ConstraintViolation<OfferConfigurationRequestDto>> violations(
            OfferConfigurationRequestDto dto) {
        return validator.validate(dto);
    }
}
