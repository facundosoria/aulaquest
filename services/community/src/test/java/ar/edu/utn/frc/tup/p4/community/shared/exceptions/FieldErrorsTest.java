package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.hibernate.validator.constraints.Length;
import org.hibernate.validator.constraints.Range;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;

/**
 * Real Bean Validation violations go in, the stable {@code errors[]} entry comes out. The
 * violations come from a real validator so the constraint attributes are the ones production sees.
 */
class FieldErrorsTest {

    private static LocalValidatorFactoryBean validator;

    @BeforeAll
    static void startValidator() {
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
    }

    @AfterAll
    static void stopValidator() {
        validator.close();
    }

    /** Bean carrying one constraint per field, every field valid by default except {@code required}. */
    static class Sample {
        @NotNull Object required = "x";
        @NotBlank String name = "ok";
        @Size(min = 3, max = 5) String tag = "abcd";
        @Size(max = 2) List<String> items = List.of();
        @Length(max = 4) String title = "abc";
        @Min(10) int floor = 10;
        @Max(20) int ceiling = 20;
        @Range(min = 1, max = 5) int rating = 3;
        @Positive int positive = 1;
        @PositiveOrZero int nonNegative = 0;
        @Pattern(regexp = "[a-z]+") String slug = "abc";
        @Email String email = "a@b.co";
    }

    private static Map<String, Object> entryFor(final Sample sample, final String field) {
        final BeanPropertyBindingResult result = new BeanPropertyBindingResult(sample, "sample");
        validator.validate(sample, result);
        final FieldError error = result.getFieldError(field);
        assertThat(error).as("a violation on %s", field).isNotNull();
        return FieldErrors.of(field, error);
    }

    @Test
    @DisplayName("A missing value maps to VALIDATION_REQUIRED without params")
    void requiredFields() {
        final Sample sample = new Sample();
        sample.required = null;
        sample.name = " ";

        assertThat(entryFor(sample, "required")).containsEntry("code", "VALIDATION_REQUIRED")
                .containsEntry("params", Map.of());
        assertThat(entryFor(sample, "name")).containsEntry("code", "VALIDATION_REQUIRED");
    }

    @Test
    @DisplayName("Size tells too long from too short using the value and exposes the limit that was broken")
    void sizeDistinguishesLongFromShort() {
        final Sample sample = new Sample();
        sample.tag = "abcdef";
        assertThat(entryFor(sample, "tag")).containsEntry("code", "VALIDATION_TOO_LONG")
                .containsEntry("params", Map.of("max", 5));

        sample.tag = "ab";
        assertThat(entryFor(sample, "tag")).containsEntry("code", "VALIDATION_TOO_SHORT")
                .containsEntry("params", Map.of("min", 3));
    }

    @Test
    @DisplayName("Size also measures collections, and Length behaves like Size")
    void sizeMeasuresCollectionsAndLength() {
        final Sample sample = new Sample();
        sample.items = List.of("a", "b", "c");
        sample.title = "abcde";

        assertThat(entryFor(sample, "items")).containsEntry("code", "VALIDATION_TOO_LONG")
                .containsEntry("params", Map.of("max", 2));
        assertThat(entryFor(sample, "title")).containsEntry("code", "VALIDATION_TOO_LONG");
    }

    @Test
    @DisplayName("Min and Max expose a single limit under the matching key")
    void singleLimitRanges() {
        final Sample sample = new Sample();
        sample.floor = 1;
        sample.ceiling = 99;
        sample.nonNegative = -1;

        assertThat(entryFor(sample, "floor")).containsEntry("code", "VALIDATION_OUT_OF_RANGE")
                .containsEntry("params", Map.of("min", 10L));
        assertThat(entryFor(sample, "ceiling")).containsEntry("params", Map.of("max", 20L));
        assertThat(entryFor(sample, "nonNegative")).containsEntry("code", "VALIDATION_OUT_OF_RANGE")
                .containsEntry("params", Map.of("min", 0));
    }

    @Test
    @DisplayName("Range exposes both limits and Positive exposes none")
    void rangeAndPositive() {
        final Sample sample = new Sample();
        sample.rating = 9;
        sample.positive = 0;

        final Map<String, Object> range = entryFor(sample, "rating");
        assertThat(range).containsEntry("code", "VALIDATION_OUT_OF_RANGE");
        assertThat(range.get("params")).isEqualTo(Map.of("min", 1L, "max", 5L));
        assertThat(entryFor(sample, "positive")).containsEntry("code", "VALIDATION_OUT_OF_RANGE")
                .containsEntry("params", Map.of());
    }

    @Test
    @DisplayName("Pattern and Email map to VALIDATION_INVALID_FORMAT")
    void formatConstraints() {
        final Sample sample = new Sample();
        sample.slug = "NOT OK";
        sample.email = "nope";

        assertThat(entryFor(sample, "slug")).containsEntry("code", "VALIDATION_INVALID_FORMAT");
        assertThat(entryFor(sample, "email")).containsEntry("code", "VALIDATION_INVALID_FORMAT");
    }

    @Test
    @DisplayName("The entry keeps its documented key order and never echoes the rejected value")
    void entryShapeAndNoValueLeak() {
        final Sample sample = new Sample();
        sample.tag = "secret-value";

        final Map<String, Object> entry = entryFor(sample, "tag");

        assertThat(entry.keySet()).containsExactly("field", "code", "params", "message");
        assertThat(entry.toString()).doesNotContain("secret-value");
    }

    @Test
    @DisplayName("Without a descriptor, limits are rebuilt from the arguments and the value comes separately")
    void fallsBackToArgumentsForMethodParameters() {
        // Method validation hands over the resolvable without its ConstraintViolation; Bean Validation
        // sorts the arguments by attribute name, so max comes before min.
        final DefaultMessageSourceResolvable error = new DefaultMessageSourceResolvable(
                new String[] {"Size.name", "Size"}, new Object[] {"name", 5, 3}, "size must be between 3 and 5");

        assertThat(FieldErrors.of("name", error, "abcdefg")).containsEntry("code", "VALIDATION_TOO_LONG")
                .containsEntry("params", Map.of("max", 5));
        assertThat(FieldErrors.of("name", error, "ab")).containsEntry("code", "VALIDATION_TOO_SHORT")
                .containsEntry("params", Map.of("min", 3));
    }

    @Test
    @DisplayName("Unknown constraints degrade to VALIDATION_INVALID and a missing message to 'invalid'")
    void unknownConstraintsAreGeneric() {
        final DefaultMessageSourceResolvable unknown =
                new DefaultMessageSourceResolvable(new String[] {"Custom.field", "Custom"}, null, null);

        assertThat(FieldErrors.of("field", unknown)).containsEntry("code", "VALIDATION_INVALID")
                .containsEntry("params", Map.of())
                .containsEntry("message", "invalid");
    }
}
