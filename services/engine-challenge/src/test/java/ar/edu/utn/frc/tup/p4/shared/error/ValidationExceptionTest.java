package ar.edu.utn.frc.tup.p4.shared.error;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Verifies the codes and params a domain validation failure carries (issue #270, part 3). */
class ValidationExceptionTest {

    // --- Field constructor keeps the generic codes ---------------------------------------------

    @Test
    void aFieldFailureKeepsItsFieldAndValueWithTheGenericCodes() {
        ValidationException failure = new ValidationException("page no puede ser negativo", "page", -1);

        assertThat(failure.getField()).isEqualTo("page");
        assertThat(failure.getRejectedValue()).isEqualTo(-1);
        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_INVALID_VALUE);
    }

    // --- Named factories ---------------------------------------------------------------------

    @Test
    void aMissingFieldIsRequiredWithoutValueOrParams() {
        ValidationException failure = ValidationException.required("dueDate is required", "dueDate");

        assertThat(failure.getMessage()).isEqualTo("dueDate is required");
        assertThat(failure.getField()).isEqualTo("dueDate");
        assertThat(failure.getRejectedValue()).isNull();
        assertThat(failure.getCode()).isEqualTo(EngineErrorCode.VALIDATION_ERROR);
        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_REQUIRED);
        assertThat(failure.getParams()).isEmpty();
    }

    @Test
    void aTooLongTextNamesItsMaximumLength() {
        ValidationException failure = ValidationException.tooLong("search too long", "search", 301, 300);

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_TOO_LONG);
        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("max", 300));
        assertThat(failure.getRejectedValue()).isEqualTo(301);
    }

    @Test
    void anOutOfRangeNumberNamesBothBounds() {
        ValidationException failure = ValidationException.outOfRange("size out of range", "size", 0, 1, 100);

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_OUT_OF_RANGE);
        assertThat(failure.getParams()).containsEntry("min", 1).containsEntry("max", 100).hasSize(2);
    }

    @Test
    void anOutOfRangeNumberWithoutUpperBoundNamesOnlyItsMinimum() {
        ValidationException failure = ValidationException.outOfRange("page negative", "page", -1, 0, null);

        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("min", 0));
    }

    @Test
    void anOutOfRangeNumberWithoutLowerBoundNamesOnlyItsMaximum() {
        ValidationException failure = ValidationException.outOfRange("too high", "score", 120, null, 100);

        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("max", 100));
    }

    @Test
    void anOutOfRangeDecimalKeepsItsDecimalBounds() {
        ValidationException failure = ValidationException.outOfRange("xp out of range", "settings.xp",
                new BigDecimal("12"), BigDecimal.ZERO, BigDecimal.TEN);

        assertThat(failure.getParams()).containsEntry("min", BigDecimal.ZERO).containsEntry("max", BigDecimal.TEN);
    }

    @Test
    void aValueOutsideTheAcceptedOnesListsThem() {
        ValidationException failure = ValidationException.notAllowed("opening inválido", "opening", "LATER",
                List.of("NOW", "SCHEDULED"));

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_INVALID_VALUE);
        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("allowed", List.of("NOW", "SCHEDULED")));
    }

    @Test
    void theAcceptedValuesAreCopiedNotShared() {
        List<String> allowed = new ArrayList<>(List.of("NOW"));
        ValidationException failure = ValidationException.notAllowed("opening inválido", "opening", "X", allowed);

        allowed.add("LATER");

        assertThat(failure.getParams().get("allowed")).isEqualTo(List.of("NOW"));
    }

    @Test
    void aValueOutsideTheAcceptedOnesCanKeepItsParsingCause() {
        IllegalArgumentException cause = new IllegalArgumentException("No enum constant");

        ValidationException failure = ValidationException.notAllowed("status inválido", "status", "DONE",
                List.of("PUBLISHED", "ARCHIVED"), cause);

        assertThat(failure).hasCause(cause);
        assertThat(failure.getParams()).containsEntry("allowed", List.of("PUBLISHED", "ARCHIVED"));
    }

    @Test
    void aValueThatDependsOnAnotherFieldNamesThatField() {
        ValidationException failure = ValidationException.requires("requires items", "settings.maxItemsPerAttempt",
                2, "settings.items_allowed");

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_INVALID_VALUE);
        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("requires", "settings.items_allowed"));
    }

    @Test
    void aGenericInvalidValueCarriesNoParams() {
        ValidationException failure = ValidationException.invalidValue("dueDate must be in the future",
                "dueDate", "2020-01-01");

        assertThat(failure.getFieldCode()).isEqualTo(EngineErrorCode.VALIDATION_INVALID_VALUE);
        assertThat(failure.getParams()).isEmpty();
    }

    @Test
    void aBusinessRuleCarriesItsOwnProblemCodeAndParams() {
        ValidationException failure = ValidationException.business(EngineErrorCode.ENGINE_SCORE_ABOVE_MAXIMUM,
                "Score exceeds 100", "score", new BigDecimal("120"), Map.of("max", 100));

        assertThat(failure.getCode()).isEqualTo(EngineErrorCode.ENGINE_SCORE_ABOVE_MAXIMUM);
        assertThat(failure.getField()).isEqualTo("score");
        assertThat(failure.getParams()).containsExactlyEntriesOf(Map.of("max", 100));
    }

    @Test
    void aBusinessRuleMayNameNoField() {
        ValidationException failure = ValidationException.business(
                EngineErrorCode.ENGINE_PRACTICAL_CONTENT_UNCONFIRMED, "Practical content must be confirmed",
                null, null, Map.of());

        assertThat(failure.getCode()).isEqualTo(EngineErrorCode.ENGINE_PRACTICAL_CONTENT_UNCONFIRMED);
        assertThat(failure.getField()).isNull();
        assertThat(failure.getParams()).isEmpty();
    }

    @Test
    void theParamsCannotBeChangedFromOutside() {
        ValidationException failure = ValidationException.tooLong("too long", "search", 301, 300);

        assertThatThrownBy(() -> failure.getParams().put("max", 1))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(failure.getParams()).containsEntry("max", 300);
    }

    @Test
    void theFactoriesKeepTheReadableMessageForLogs() {
        assertThat(ValidationException.tooLong("search no puede superar 300 caracteres", "search", 301, 300))
                .hasMessage("search no puede superar 300 caracteres");
        assertThat(ValidationException.outOfRange("size debe ser al menos 1", "size", 0, 1, 100))
                .hasMessage("size debe ser al menos 1");
    }
}
