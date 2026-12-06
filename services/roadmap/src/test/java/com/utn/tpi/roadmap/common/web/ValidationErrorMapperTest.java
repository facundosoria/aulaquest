package com.utn.tpi.roadmap.common.web;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Traducción de cada restricción de Bean Validation al contrato {@code {field, code, params}} (#214),
 * con los parámetros leídos de la anotación del campo y sin exponer el valor rechazado.
 */
class ValidationErrorMapperTest {

    /** Objeto validado: cada campo tiene la restricción que se prueba. */
    @SuppressWarnings("unused")
    static final class Form {

        @Size(min = 3, max = 5)
        private String name;

        @Size(max = 2)
        private List<String> tags;

        @Min(1)
        private Integer count;

        @Max(9)
        private Integer top;

        @DecimalMin("2")
        private BigDecimal low;

        @DecimalMax("0.5")
        private BigDecimal fraction;

        private String plain;
    }

    private static Map<String, Object> detail(String field, Object rejected, String code) {
        return detail(new Form(), field, rejected, code);
    }

    private static Map<String, Object> detail(Object target, String field, Object rejected, String code) {
        BeanPropertyBindingResult binding = new BeanPropertyBindingResult(target, "form");
        String[] codes = code == null ? null : new String[] {code};
        binding.addError(new FieldError("form", field, rejected, false, codes, null, "inválido"));
        List<Map<String, Object>> details = ValidationErrorMapper.details(binding);
        assertThat(details).hasSize(1);
        assertThat(details.get(0)).containsOnlyKeys("field", "code", "params").containsEntry("field", field);
        return details.get(0);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> params(Map<String, Object> detail) {
        return (Map<String, Object>) detail.get("params");
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({
        "NotBlank, VALIDATION_REQUIRED",
        "NotNull, VALIDATION_REQUIRED",
        "NotEmpty, VALIDATION_REQUIRED",
        "Pattern, VALIDATION_INVALID_FORMAT",
        "Email, VALIDATION_INVALID_FORMAT",
        "AssertTrue, VALIDATION_INVALID_VALUE"
    })
    @DisplayName("códigos sin parámetros")
    void codesWithoutParams(String springCode, String expected) {
        Map<String, Object> detail = detail("plain", "x", springCode);

        assertThat(detail).containsEntry("code", expected);
        assertThat(params(detail)).isEmpty();
    }

    @Test
    @DisplayName("sin código de Spring: valor inválido")
    void nullCodeIsInvalidValue() {
        assertThat(detail("plain", "x", null)).containsEntry("code", "VALIDATION_INVALID_VALUE");
    }

    @Test
    @DisplayName("Size: corto o largo según el largo rechazado, con min y max de la anotación")
    void sizeShortAndLong() {
        Map<String, Object> tooShort = detail("name", "ab", "Size");
        assertThat(tooShort).containsEntry("code", "VALIDATION_TOO_SHORT");
        assertThat(params(tooShort)).containsEntry("min", 3L).containsEntry("max", 5L);

        assertThat(detail("name", "abcdefg", "Length")).containsEntry("code", "VALIDATION_TOO_LONG");
        assertThat(detail("name", null, "Size")).containsEntry("code", "VALIDATION_TOO_SHORT");
    }

    @Test
    @DisplayName("Size dentro de rango (p. ej. medido de otra forma): cae en corto")
    void sizeWithinBoundsFallsBackToShort() {
        assertThat(detail("name", "abcd", "Size")).containsEntry("code", "VALIDATION_TOO_SHORT");
    }

    @Test
    @DisplayName("Size en un elemento indexado lee la anotación de la colección")
    void indexedFieldUsesCollectionAnnotation() {
        Map<String, Object> detail = detail("tags[3]", "abc", "Size");

        assertThat(detail).containsEntry("code", "VALIDATION_TOO_LONG");
        assertThat(params(detail)).containsEntry("max", 2L);
    }

    @Test
    @DisplayName("Min/Max/DecimalMin/DecimalMax: fuera de rango con el límite de la anotación")
    void numericBounds() {
        assertThat(params(detail("count", 0, "Min"))).containsExactly(Map.entry("min", 1L));
        assertThat(params(detail("top", 10, "Max"))).containsExactly(Map.entry("max", 9L));
        assertThat(params(detail("low", 1, "DecimalMin"))).containsExactly(Map.entry("min", 2L));
        assertThat(detail("count", 0, "Min")).containsEntry("code", "VALIDATION_OUT_OF_RANGE");
    }

    @Test
    @DisplayName("un límite decimal que no es entero no se informa como parámetro")
    void nonIntegerDecimalBoundIsOmitted() {
        Map<String, Object> detail = detail("fraction", 1, "DecimalMax");

        assertThat(detail).containsEntry("code", "VALIDATION_OUT_OF_RANGE");
        assertThat(params(detail)).isEmpty();
    }

    @ParameterizedTest(name = "{0} -> {1} 0")
    @CsvSource({"Positive, min", "PositiveOrZero, min", "Negative, max", "NegativeOrZero, max"})
    @DisplayName("signos: el límite es 0")
    void signConstraints(String springCode, String key) {
        Map<String, Object> detail = detail("plain", -1, springCode);

        assertThat(detail).containsEntry("code", "VALIDATION_OUT_OF_RANGE");
        assertThat(params(detail)).containsExactly(Map.entry(key, 0L));
    }

    @Test
    @DisplayName("campo que no existe en el objeto o sin objeto: código sin parámetros")
    void unknownFieldOrTargetHasNoParams() {
        Map<String, Object> unknown = detail("missing", 0, "Min");
        assertThat(unknown).containsEntry("code", "VALIDATION_OUT_OF_RANGE");
        assertThat(params(unknown)).isEmpty();

        Map<String, Object> noAnnotation = detail("plain", 0, "Max");
        assertThat(params(noAnnotation)).isEmpty();
    }

    @Test
    @DisplayName("nunca expone el valor rechazado")
    void neverLeaksRejectedValue() {
        Map<String, Object> detail = detail("name", "secreto-largo", "Size");

        assertThat(detail.toString()).doesNotContain("secreto-largo");
    }
}
