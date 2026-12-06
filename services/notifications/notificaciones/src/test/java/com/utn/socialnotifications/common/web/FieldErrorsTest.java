package com.utn.socialnotifications.common.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.validation.FieldError;

class FieldErrorsTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "NotNull,VALIDATION_REQUIRED",
        "NotBlank,VALIDATION_REQUIRED",
        "NotEmpty,VALIDATION_REQUIRED",
        "Size,VALIDATION_TOO_LONG",
        "Length,VALIDATION_TOO_LONG",
        "Min,VALIDATION_OUT_OF_RANGE",
        "Max,VALIDATION_OUT_OF_RANGE",
        "Positive,VALIDATION_OUT_OF_RANGE",
        "Past,VALIDATION_OUT_OF_RANGE",
        "FutureOrPresent,VALIDATION_OUT_OF_RANGE",
        "Pattern,VALIDATION_INVALID_FORMAT",
        "Email,VALIDATION_INVALID_FORMAT",
        "typeMismatch,VALIDATION_INVALID_FORMAT",
        "SomethingCustom,VALIDATION_INVALID_VALUE"
    })
    @DisplayName("codeOf maps each constraint family to its field code")
    void codeOfMapsConstraintFamilies(final String constraint, final NotificationsErrorCode expected) {
        assertEquals(expected, FieldErrors.codeOf(constraint));
    }

    @Test
    @DisplayName("codeOf falls back to INVALID_VALUE for a null constraint")
    void codeOfNull() {
        assertEquals(NotificationsErrorCode.VALIDATION_INVALID_VALUE, FieldErrors.codeOf(null));
    }

    @Test
    @DisplayName("wireName snake-cases every segment and keeps indexes and dots")
    void wireNameKeepsStructure() {
        assertEquals("items[0].first_name", FieldErrors.wireName("items[0].firstName"));
        assertEquals("page_size", FieldErrors.wireName("pageSize"));
        assertEquals("a.b_c.d_e", FieldErrors.wireName("a.bC.dE"));
    }

    @Test
    @DisplayName("entry defaults params to an empty map and keeps insertion order")
    void entryDefaultsParams() {
        final Map<String, Object> entry =
                FieldErrors.entry("title", NotificationsErrorCode.VALIDATION_REQUIRED, null);
        assertEquals(List.of("field", "code", "params"), List.copyOf(entry.keySet()));
        assertEquals("VALIDATION_REQUIRED", entry.get("code"));
        assertEquals(Map.of(), entry.get("params"));
        assertEquals(Map.of(),
                FieldErrors.entry("title", NotificationsErrorCode.VALIDATION_REQUIRED).get("params"));
    }

    @Test
    @DisplayName("from() snake-cases JSON body fields but leaves query parameter names untouched")
    void fromHonoursJsonBodyFlag() {
        final FieldError error = new FieldError("req", "pageSize", null, false,
                new String[] {"NotNull"}, null, "must not be null");

        assertEquals("page_size", FieldErrors.from(List.of(error), true).get(0).get("field"));
        assertEquals("pageSize", FieldErrors.from(List.of(error), false).get(0).get("field"));
        assertEquals("VALIDATION_REQUIRED", FieldErrors.from(List.of(error), true).get(0).get("code"));
    }

    @Test
    @DisplayName("Errors that did not come from Bean Validation carry no params")
    void nonConstraintErrorsHaveNoParams() {
        final FieldError error = new FieldError("req", "x", "abc", true,
                new String[] {"typeMismatch"}, null, "bad type");
        final Map<String, Object> entry = FieldErrors.from(List.of(error), false).get(0);
        assertEquals("VALIDATION_INVALID_FORMAT", entry.get("code"));
        assertTrue(((Map<?, ?>) entry.get("params")).isEmpty());
    }

    @Test
    @DisplayName("from() of an empty list is empty")
    void fromEmpty() {
        assertTrue(FieldErrors.from(List.of(), true).isEmpty());
    }
}
