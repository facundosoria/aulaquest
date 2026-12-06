package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.dtos.common.FieldErrorApi;
import ar.edu.utn.frc.tup.p4.exceptions.MarketErrorCode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.ObjectError;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit tests for {@link FieldErrorMapper}: every Bean Validation constraint
 * must map to a stable {@code VALIDATION_*} code with the right params, and
 * the rejected value must never leak into the response.
 */
class FieldErrorMapperTest {

    @SuppressWarnings("unused")
    private static final class Form {
        @NotBlank
        private String name;
        @Size(min = 3, max = 5)
        private String code;
        @Min(10)
        private Integer low = 1;
        @Max(20)
        private Integer high = 99;
        @Positive
        private Integer positiveInt = 0;
        @Positive
        private Double positiveDouble = -1.0;
        @PositiveOrZero
        private Integer nonNegative = -1;
        @Pattern(regexp = "[a-z]+")
        private String slug = "ABC";

        public String getName() {
            return name;
        }

        public String getCode() {
            return code;
        }

        public Integer getLow() {
            return low;
        }

        public Integer getHigh() {
            return high;
        }

        public Integer getPositiveInt() {
            return positiveInt;
        }

        public Double getPositiveDouble() {
            return positiveDouble;
        }

        public Integer getNonNegative() {
            return nonNegative;
        }

        public String getSlug() {
            return slug;
        }
    }

    private static FieldErrorApi errorFor(Form form, String field) {
        LocalValidatorFactoryBean validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(form, "form");
        validator.validate(form, result);
        List<FieldErrorApi> errors = FieldErrorMapper.fromBindingResult(result);
        return errors.stream().filter(e -> e.getField().equals(field)).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("NotBlank maps to VALIDATION_REQUIRED without params")
    void required() {
        FieldErrorApi error = errorFor(new Form(), "name");

        assertThat(error.getCode()).isEqualTo(MarketErrorCode.VALIDATION_REQUIRED);
        assertThat(error.getParams()).isEmpty();
    }

    @Test
    @DisplayName("Size below min is TOO_SHORT carrying min")
    void tooShort() {
        Form form = new Form();
        form.code = "ab";

        FieldErrorApi error = errorFor(form, "code");

        assertThat(error.getCode()).isEqualTo(MarketErrorCode.VALIDATION_TOO_SHORT);
        assertThat(error.getParams()).containsEntry("min", 3);
    }

    @Test
    @DisplayName("Size above max is TOO_LONG carrying max")
    void tooLong() {
        Form form = new Form();
        form.code = "abcdefgh";

        FieldErrorApi error = errorFor(form, "code");

        assertThat(error.getCode()).isEqualTo(MarketErrorCode.VALIDATION_TOO_LONG);
        assertThat(error.getParams()).containsEntry("max", 5);
    }

    @Test
    @DisplayName("Min and Max map to OUT_OF_RANGE with their bound")
    void minAndMax() {
        Form form = new Form();

        FieldErrorApi low = errorFor(form, "low");
        FieldErrorApi high = errorFor(form, "high");

        assertThat(low.getCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        assertThat(low.getParams()).containsEntry("min", 10L);
        assertThat(high.getCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        assertThat(high.getParams()).containsEntry("max", 20L);
    }

    @Test
    @DisplayName("Positive reports min 1 for integers but no min for decimals")
    void positive() {
        Form form = new Form();

        FieldErrorApi integer = errorFor(form, "positiveInt");
        FieldErrorApi decimal = errorFor(form, "positiveDouble");

        assertThat(integer.getParams()).containsEntry("min", 1);
        assertThat(decimal.getCode()).isEqualTo(MarketErrorCode.VALIDATION_OUT_OF_RANGE);
        assertThat(decimal.getParams()).doesNotContainKey("min");
    }

    @Test
    @DisplayName("PositiveOrZero reports min 0")
    void positiveOrZero() {
        assertThat(errorFor(new Form(), "nonNegative").getParams()).containsEntry("min", 0);
    }

    @Test
    @DisplayName("Pattern maps to INVALID_FORMAT and never echoes the rejected value")
    void patternDoesNotLeakValue() {
        FieldErrorApi error = errorFor(new Form(), "slug");

        assertThat(error.getCode()).isEqualTo(MarketErrorCode.VALIDATION_INVALID_FORMAT);
        assertThat(error.getParams()).isEmpty();
        assertThat(error.getParams().values()).doesNotContain("ABC");
    }

    @Test
    @DisplayName("a class-level check has its own business code instead of a generic one")
    void fieldOverride() {
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(new Form(), "form");
        result.addError(new ObjectError("stockSelectionValid", "stock mode conflict"));

        List<FieldErrorApi> errors = FieldErrorMapper.fromBindingResult(result);

        assertThat(errors).singleElement().satisfies(e -> {
            assertThat(e.getField()).isEqualTo("stockSelectionValid");
            assertThat(e.getCode()).isEqualTo(MarketErrorCode.MARKET_STOCK_MODE_EXCLUSIVE);
        });
    }

    @Test
    @DisplayName("an unknown constraint falls back to INVALID_VALUE")
    void unknownConstraint() {
        BeanPropertyBindingResult result = new BeanPropertyBindingResult(new Form(), "form");
        result.addError(new ObjectError("form", new String[] {"SomethingNew"}, null, "bad"));

        List<FieldErrorApi> errors = FieldErrorMapper.fromBindingResult(result);

        assertThat(errors).singleElement().satisfies(e -> {
            assertThat(e.getCode()).isEqualTo(MarketErrorCode.VALIDATION_INVALID_VALUE);
            assertThat(e.getMessage()).isEqualTo("bad");
        });
    }

    @Test
    @DisplayName("fromJackson ignores causes that are not field mismatches")
    void jacksonNonMismatch() {
        assertThat(FieldErrorMapper.fromJackson(new IllegalStateException("x"))).isEmpty();
        assertThat(FieldErrorMapper.fromJackson(null)).isEmpty();
    }

    @Test
    @DisplayName("toCamelCase converts snake_case wire names")
    void camelCase() {
        assertThat(FieldErrorMapper.toCamelCase("publication_duration_minutes"))
                .isEqualTo("publicationDurationMinutes");
        assertThat(FieldErrorMapper.toCamelCase("name")).isEqualTo("name");
        assertThat(FieldErrorMapper.toCamelCase("")).isEmpty();
    }
}
