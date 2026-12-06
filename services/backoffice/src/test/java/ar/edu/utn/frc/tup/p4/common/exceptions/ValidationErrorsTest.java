package ar.edu.utn.frc.tup.p4.common.exceptions;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Path;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.metadata.ConstraintDescriptor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.validation.FieldError;

import java.lang.annotation.Annotation;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for ValidationErrors builder.
 */
@Tag("unit")
@DisplayName("Unit tests for ValidationErrors")
class ValidationErrorsTest {

    @Test
    @DisplayName("item builds map with field, code, and params")
    void item_validInputs_buildsStandardMap() {
        // GIVEN
        String field = "email";
        BackofficeErrorCode code = BackofficeErrorCode.VALIDATION_REQUIRED;
        Map<String, Object> params = Map.of("reason", "missing");

        // WHEN
        Map<String, Object> result = ValidationErrors.item(field, code, params);

        // THEN
        assertEquals("email", result.get("field"));
        assertEquals("VALIDATION_REQUIRED", result.get("code"));
        assertEquals(params, result.get("params"));
    }

    @Test
    @DisplayName("fromFieldError with null fieldError returns fallback item")
    void fromFieldError_nullInput_returnsFallback() {
        // GIVEN / WHEN
        Map<String, Object> result = ValidationErrors.fromFieldError(null);

        // THEN
        assertNotNull(result);
        assertEquals("VALIDATION_INVALID_VALUE", result.get("code"));
    }

    @Test
    @DisplayName("fromFieldError with binding failure returns invalid format")
    void fromFieldError_bindingFailure_returnsInvalidFormat() {
        // GIVEN
        FieldError fieldError = new FieldError("dto", "date", "bad-date", true,
                new String[] {"typeMismatch"}, null, "Type mismatch");

        // WHEN
        Map<String, Object> result = ValidationErrors.fromFieldError(fieldError);

        // THEN
        assertEquals("date", result.get("field"));
        assertEquals("VALIDATION_INVALID_FORMAT", result.get("code"));
    }

    @Test
    @DisplayName("fromConstraint with NotBlank constraint returns VALIDATION_REQUIRED")
    void fromConstraint_notBlank_returnsValidationRequired() {
        // GIVEN / WHEN
        Map<String, Object> result = ValidationErrors.fromConstraint("name", "NotBlank", Collections.emptyMap(), "");

        // THEN
        assertEquals("name", result.get("field"));
        assertEquals("VALIDATION_REQUIRED", result.get("code"));
    }

    @Test
    @DisplayName("fromConstraint with Email returns VALIDATION_INVALID_FORMAT")
    void fromConstraint_email_returnsInvalidFormat() {
        // GIVEN / WHEN
        Map<String, Object> result = ValidationErrors.fromConstraint("email", "Email", Collections.emptyMap(), "bad");

        // THEN
        assertEquals("email", result.get("field"));
        assertEquals("VALIDATION_INVALID_FORMAT", result.get("code"));
    }

    @Test
    @DisplayName("fromConstraint with Size too short returns VALIDATION_TOO_SHORT")
    void fromConstraint_sizeTooShort_returnsTooShort() {
        // GIVEN
        Map<String, Object> attributes = Map.of("min", 5, "max", 10);

        // WHEN
        Map<String, Object> result = ValidationErrors.fromConstraint("pwd", "Size", attributes, "abc");

        // THEN
        assertEquals("pwd", result.get("field"));
        assertEquals("VALIDATION_TOO_SHORT", result.get("code"));
        @SuppressWarnings("unchecked")
        Map<String, Object> params = (Map<String, Object>) result.get("params");
        assertEquals(5, params.get("min"));
        assertEquals("characters", params.get("unit"));
    }

    @Test
    @DisplayName("fromConstraint with Size too long returns VALIDATION_TOO_LONG")
    void fromConstraint_sizeTooLong_returnsTooLong() {
        // GIVEN
        Map<String, Object> attributes = Map.of("min", 2, "max", 4);

        // WHEN
        Map<String, Object> result = ValidationErrors.fromConstraint("code", "Size", attributes, "abcdef");

        // THEN
        assertEquals("code", result.get("field"));
        assertEquals("VALIDATION_TOO_LONG", result.get("code"));
        @SuppressWarnings("unchecked")
        Map<String, Object> params = (Map<String, Object>) result.get("params");
        assertEquals(4, params.get("max"));
        assertEquals("characters", params.get("unit"));
    }

    @Test
    @DisplayName("fromConstraint with Size on Collection uses items as unit")
    void fromConstraint_sizeOnCollection_usesItemsUnit() {
        // GIVEN
        Map<String, Object> attributes = Map.of("min", 1, "max", 3);
        List<String> list = List.of("a", "b", "c", "d");

        // WHEN
        Map<String, Object> result = ValidationErrors.fromConstraint("tags", "Size", attributes, list);

        // THEN
        assertEquals("VALIDATION_TOO_LONG", result.get("code"));
        @SuppressWarnings("unchecked")
        Map<String, Object> params = (Map<String, Object>) result.get("params");
        assertEquals("items", params.get("unit"));
    }

    @Test
    @DisplayName("fromConstraint with Min constraint returns out of range with min bound")
    void fromConstraint_minConstraint_returnsOutOfRange() {
        // GIVEN
        Map<String, Object> attributes = Map.of("value", 10L);

        // WHEN
        Map<String, Object> result = ValidationErrors.fromConstraint("age", "Min", attributes, 5);

        // THEN
        assertEquals("age", result.get("field"));
        assertEquals("VALIDATION_OUT_OF_RANGE", result.get("code"));
        @SuppressWarnings("unchecked")
        Map<String, Object> params = (Map<String, Object>) result.get("params");
        assertEquals(10L, params.get("min"));
    }

    @Test
    @DisplayName("fromConstraint with Range constraint returns out of range with min and max bounds")
    void fromConstraint_rangeConstraint_returnsOutOfRange() {
        // GIVEN
        Map<String, Object> attributes = Map.of("min", 1L, "max", 100L);

        // WHEN
        Map<String, Object> result = ValidationErrors.fromConstraint("pct", "Range", attributes, 150);

        // THEN
        assertEquals("pct", result.get("field"));
        assertEquals("VALIDATION_OUT_OF_RANGE", result.get("code"));
        @SuppressWarnings("unchecked")
        Map<String, Object> params = (Map<String, Object>) result.get("params");
        assertEquals(1L, params.get("min"));
        assertEquals(100L, params.get("max"));
    }

    @Test
    @DisplayName("fromConstraint with Positive constraint returns out of range with min 1")
    void fromConstraint_positiveConstraint_returnsOutOfRangeWithMinOne() {
        // GIVEN
        Map<String, Object> attributes = Collections.emptyMap();

        // WHEN
        Map<String, Object> result = ValidationErrors.fromConstraint("amount", "Positive", attributes, 0);

        // THEN
        assertEquals("amount", result.get("field"));
        assertEquals("VALIDATION_OUT_OF_RANGE", result.get("code"));
        @SuppressWarnings("unchecked")
        Map<String, Object> params = (Map<String, Object>) result.get("params");
        assertEquals(1, params.get("min"));
    }

    @Test
    @DisplayName("fromConstraint with NegativeOrZero constraint returns out of range with max 0")
    void fromConstraint_negativeOrZeroConstraint_returnsOutOfRangeWithMaxZero() {
        // GIVEN
        Map<String, Object> attributes = Collections.emptyMap();

        // WHEN
        Map<String, Object> result = ValidationErrors.fromConstraint("loss", "NegativeOrZero", attributes, 5);

        // THEN
        assertEquals("loss", result.get("field"));
        assertEquals("VALIDATION_OUT_OF_RANGE", result.get("code"));
        @SuppressWarnings("unchecked")
        Map<String, Object> params = (Map<String, Object>) result.get("params");
        assertEquals(0, params.get("max"));
    }

    @Test
    @DisplayName("fromConstraintViolation with valid violation resolves field and code")
    void fromConstraintViolation_validViolation_resolvesFieldAndCode() {
        // GIVEN
        @SuppressWarnings("unchecked")
        ConstraintViolation<Object> cv = mock(ConstraintViolation.class);
        @SuppressWarnings("unchecked")
        ConstraintDescriptor<Annotation> cd = mock(ConstraintDescriptor.class);
        Annotation annotation = mock(Annotation.class);
        Path path = mock(Path.class);
        Path.Node node = mock(Path.Node.class);

        doReturn(cd).when(cv).getConstraintDescriptor();
        doReturn(annotation).when(cd).getAnnotation();
        doReturn(NotNull.class).when(annotation).annotationType();
        when(cd.getAttributes()).thenReturn(Collections.emptyMap());
        when(cv.getInvalidValue()).thenReturn(null);
        when(cv.getPropertyPath()).thenReturn(path);
        when(path.iterator()).thenReturn(List.of(node).iterator());
        when(node.getName()).thenReturn("threshold");

        // WHEN
        Map<String, Object> result = ValidationErrors.fromConstraintViolation(cv);

        // THEN
        assertEquals("threshold", result.get("field"));
        assertNotNull(result.get("code"));
    }

    @Test
    @DisplayName("fromConstraintViolation with null violation returns fallback")
    void fromConstraintViolation_nullInput_returnsFallback() {
        // GIVEN / WHEN
        Map<String, Object> result = ValidationErrors.fromConstraintViolation(null);

        // THEN
        assertNotNull(result);
        assertEquals("VALIDATION_INVALID_VALUE", result.get("code"));
    }
}
