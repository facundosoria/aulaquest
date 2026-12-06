package ar.edu.utn.frc.tup.p4.platform.web;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.shared.error.EngineErrorCode;
import ar.edu.utn.frc.tup.p4.shared.error.ValidationException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;

/** Verifies each errors[] entry of the common error contract: field, code and params (issue #270). */
class ValidationErrorsTest {

    /** The default message resolvable Spring puts before the constraint attributes. */
    private static final Object MESSAGE = new DefaultMessageSourceResolvable("message");

    // --- Required ----------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"NotNull", "NotBlank", "NotEmpty"})
    void aMissingValueIsRequired(String constraint) {
        Map<String, Object> entry = ValidationErrors.rule("title", constraint, new Object[] {MESSAGE}, null);

        assertThat(entry).containsEntry("field", "title").containsEntry("code", "VALIDATION_REQUIRED");
        assertThat(params(entry)).isEmpty();
    }

    @Test
    void aRequiredEntryCarriesExactlyFieldCodeAndParams() {
        Map<String, Object> entry = ValidationErrors.rule("title", "NotNull", new Object[] {MESSAGE}, null);

        assertThat(entry).containsOnlyKeys("field", "code", "params");
    }

    // --- Length ------------------------------------------------------------------------------

    @Test
    void aTextLongerThanItsMaximumIsTooLong() {
        Map<String, Object> entry = ValidationErrors.rule("title", "Size", new Object[] {MESSAGE, 120, 1},
                "x".repeat(121));

        assertThat(entry).containsEntry("code", "VALIDATION_TOO_LONG");
        assertThat(params(entry)).containsExactlyEntriesOf(Map.of("max", 120));
    }

    @Test
    void aTextShorterThanItsMinimumIsTooShort() {
        Map<String, Object> entry = ValidationErrors.rule("title", "Size", new Object[] {MESSAGE, 120, 3}, "ab");

        assertThat(entry).containsEntry("code", "VALIDATION_TOO_SHORT");
        assertThat(params(entry)).containsExactlyEntriesOf(Map.of("min", 3));
    }

    @Test
    void aListLongerThanItsMaximumIsTooLong() {
        Map<String, Object> entry = ValidationErrors.rule("effects", "Size", new Object[] {MESSAGE, 2, 0},
                List.of("A", "B", "C"));

        assertThat(entry).containsEntry("code", "VALIDATION_TOO_LONG");
        assertThat(params(entry)).containsEntry("max", 2);
    }

    @Test
    void anArrayLongerThanItsMaximumIsTooLong() {
        Map<String, Object> entry = ValidationErrors.rule("ids", "Size", new Object[] {MESSAGE, 1, 0},
                new String[] {"a", "b"});

        assertThat(entry).containsEntry("code", "VALIDATION_TOO_LONG");
    }

    @Test
    void aMapLongerThanItsMaximumIsTooLong() {
        Map<String, Object> entry = ValidationErrors.rule("labels", "Size", new Object[] {MESSAGE, 1, 0},
                Map.of("a", 1, "b", 2));

        assertThat(entry).containsEntry("code", "VALIDATION_TOO_LONG");
    }

    @Test
    void aLengthConstraintBehavesLikeSize() {
        Map<String, Object> entry = ValidationErrors.rule("title", "Length", new Object[] {MESSAGE, 5, 1},
                "abcdefg");

        assertThat(entry).containsEntry("code", "VALIDATION_TOO_LONG");
        assertThat(params(entry)).containsEntry("max", 5);
    }

    @Test
    void aLengthWithoutKnownBoundsIsTooShortWithoutParams() {
        Map<String, Object> entry = ValidationErrors.rule("title", "Size", new Object[] {MESSAGE}, null);

        assertThat(entry).containsEntry("code", "VALIDATION_TOO_SHORT");
        assertThat(params(entry)).isEmpty();
    }

    // --- Range -------------------------------------------------------------------------------

    @Test
    void aNumberBelowItsMinimumNamesTheMinimum() {
        Map<String, Object> entry = ValidationErrors.rule("retries", "Min", new Object[] {MESSAGE, 0L}, -1);

        assertThat(entry).containsEntry("code", "VALIDATION_OUT_OF_RANGE");
        assertThat(params(entry)).containsExactlyEntriesOf(Map.of("min", 0L));
    }

    @Test
    void aNumberAboveItsMaximumNamesTheMaximum() {
        Map<String, Object> entry = ValidationErrors.rule("retries", "Max", new Object[] {MESSAGE, 10L}, 11);

        assertThat(entry).containsEntry("code", "VALIDATION_OUT_OF_RANGE");
        assertThat(params(entry)).containsExactlyEntriesOf(Map.of("max", 10L));
    }

    @Test
    void aDecimalBelowItsMinimumNamesTheMinimumAsText() {
        Map<String, Object> entry = ValidationErrors.rule("score", "DecimalMin",
                new Object[] {MESSAGE, true, "0.00"}, new BigDecimal("-1"));

        assertThat(entry).containsEntry("code", "VALIDATION_OUT_OF_RANGE");
        assertThat(params(entry)).containsExactlyEntriesOf(Map.of("min", "0.00"));
    }

    @Test
    void aDecimalAboveItsMaximumNamesTheMaximumAsText() {
        Map<String, Object> entry = ValidationErrors.rule("score", "DecimalMax",
                new Object[] {MESSAGE, true, "100.00"}, new BigDecimal("101"));

        assertThat(params(entry)).containsExactlyEntriesOf(Map.of("max", "100.00"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"Positive", "PositiveOrZero", "Negative", "NegativeOrZero", "Range", "Digits"})
    void aSignOrDigitsConstraintIsOutOfRange(String constraint) {
        Map<String, Object> entry = ValidationErrors.rule("value", constraint, new Object[] {MESSAGE}, -5);

        assertThat(entry).containsEntry("code", "VALIDATION_OUT_OF_RANGE");
        assertThat(params(entry)).isEmpty();
    }

    // --- Format and other values -------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(strings = {"Pattern", "Email", "typeMismatch"})
    void aMalformedValueIsAnInvalidFormat(String constraint) {
        Map<String, Object> entry = ValidationErrors.rule("email", constraint, new Object[] {MESSAGE}, "nope");

        assertThat(entry).containsEntry("code", "VALIDATION_INVALID_FORMAT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"Future", "AssertTrue", "SomethingNew"})
    void anyOtherConstraintIsAnInvalidValue(String constraint) {
        Map<String, Object> entry = ValidationErrors.rule("dueDate", constraint, new Object[] {MESSAGE}, "x");

        assertThat(entry).containsEntry("code", "VALIDATION_INVALID_VALUE");
    }

    @Test
    void anUnnamedConstraintIsAnInvalidValue() {
        Map<String, Object> entry = ValidationErrors.rule("field", null, null, null);

        assertThat(entry).containsEntry("code", "VALIDATION_INVALID_VALUE");
        assertThat(params(entry)).isEmpty();
    }

    @Test
    void anEntryNeverCarriesTheValueTheUserSent() {
        Map<String, Object> entry = ValidationErrors.rule("title", "Size", new Object[] {MESSAGE, 3, 1},
                "secret-value");

        assertThat(entry.values()).doesNotContain("secret-value");
        assertThat(params(entry).values()).doesNotContain("secret-value");
    }

    @Test
    void aMissingFieldNameBecomesAnEmptyOne() {
        Map<String, Object> entry = ValidationErrors.rule(null, "NotNull", new Object[] {MESSAGE}, null);

        assertThat(entry).containsEntry("field", "");
    }

    // --- Spring errors -----------------------------------------------------------------------

    @Test
    void aFieldErrorUsesTheWireNameOfTheField() {
        FieldError error = new FieldError("request", "dueDate", null, false, new String[] {"NotNull"},
                new Object[] {MESSAGE}, "dueDate is required");

        Map<String, Object> entry = ValidationErrors.of(error, Object.class);

        assertThat(entry).containsEntry("field", "due_date").containsEntry("code", "VALIDATION_REQUIRED");
    }

    @Test
    void aFieldErrorWithBoundsKeepsThem() {
        FieldError error = new FieldError("request", "title", "x".repeat(130), false, new String[] {"Size"},
                new Object[] {MESSAGE, 120, 1}, "title too long");

        Map<String, Object> entry = ValidationErrors.of(error, Object.class);

        assertThat(entry).containsEntry("code", "VALIDATION_TOO_LONG");
        assertThat(params(entry)).containsEntry("max", 120);
    }

    @Test
    void aGlobalErrorIsAnInvalidValueOfTheWholeBody() {
        ObjectError error = new ObjectError("challengeCreateRequest", "dates are inconsistent");

        Map<String, Object> entry = ValidationErrors.of(error);

        assertThat(entry).containsEntry("field", "challengeCreateRequest")
                .containsEntry("code", "VALIDATION_INVALID_VALUE");
    }

    @Test
    void aMissingParameterIsRequired() {
        assertThat(ValidationErrors.required("page"))
                .containsEntry("field", "page").containsEntry("code", "VALIDATION_REQUIRED");
    }

    @Test
    void anUnconvertibleParameterIsAnInvalidFormat() {
        assertThat(ValidationErrors.invalidFormat("challengeId"))
                .containsEntry("field", "challengeId").containsEntry("code", "VALIDATION_INVALID_FORMAT");
    }

    // --- Domain failures ---------------------------------------------------------------------

    @Test
    void aDomainFailureBecomesOneEntryWithItsWireField() {
        ValidationException failure = ValidationException.outOfRange("size out of range", "pageSize", 0, 1, 100);

        List<Map<String, Object>> entries = ValidationErrors.of(failure);

        assertThat(entries).singleElement().satisfies(entry -> {
            assertThat(entry).containsEntry("field", "page_size").containsEntry("code", "VALIDATION_OUT_OF_RANGE");
            assertThat(params(entry)).containsEntry("min", 1).containsEntry("max", 100);
        });
    }

    @Test
    void aDomainFailureOnASettingKeepsItsDottedPath() {
        ValidationException failure = ValidationException.requires("requires items", "settings.maxItemsPerAttempt",
                2, "settings.items_allowed");

        assertThat(ValidationErrors.of(failure)).singleElement().satisfies(entry -> {
            assertThat(entry).containsEntry("field", "settings.max_items_per_attempt");
            assertThat(params(entry)).containsEntry("requires", "settings.items_allowed");
        });
    }

    @Test
    void aDomainFailureWithoutFieldHasNoEntry() {
        ValidationException failure = ValidationException.business(
                EngineErrorCode.ENGINE_PRACTICAL_CONTENT_UNCONFIRMED, "unconfirmed", null, null, Map.of());

        assertThat(ValidationErrors.of(failure)).isEmpty();
    }

    @Test
    void anUnhandledConstraintFallsBackToGenericValidationError() {
        Map<String, Object> entry = ValidationErrors.rule("customField", "CustomUnknownConstraint",
                new Object[] {MESSAGE}, "value");

        assertThat(entry).containsEntry("field", "customField")
                .containsEntry("code", "VALIDATION_INVALID_VALUE");
        assertThat(params(entry)).isEmpty();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> params(Map<String, Object> entry) {
        return (Map<String, Object>) entry.get("params");
    }
}
