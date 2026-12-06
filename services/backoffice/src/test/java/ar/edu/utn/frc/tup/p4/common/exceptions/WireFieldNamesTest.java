package ar.edu.utn.frc.tup.p4.common.exceptions;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterDefinitionRequestDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportRequestDto;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.validation.FieldError;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Unit tests for WireFieldNames and the wire names emitted by ValidationErrors.
 */
@Tag("unit")
@DisplayName("Unit tests for WireFieldNames")
class WireFieldNamesTest {

    private static ValidatorFactory validatorFactory;
    private static Validator validator;

    @BeforeAll
    static void setUpValidator() {
        validatorFactory = Validation.buildDefaultValidatorFactory();
        validator = validatorFactory.getValidator();
    }

    @AfterAll
    static void closeValidator() {
        validatorFactory.close();
    }

    @Test
    @DisplayName("resolveName returns the @JsonProperty name of a real DTO field")
    void resolveName_jsonPropertyField_returnsWireName() {
        // GIVEN
        Class<?> dtoType = ExportRequestDto.class;

        // WHEN
        String result = WireFieldNames.resolveName(dtoType, "exportType");

        // THEN
        assertEquals("export_type", result);
    }

    @Test
    @DisplayName("resolveName keeps the Java name when the field has no @JsonProperty")
    void resolveName_plainField_returnsJavaName() {
        // GIVEN
        Class<?> dtoType = ExportRequestDto.class;

        // WHEN
        String result = WireFieldNames.resolveName(dtoType, "format");

        // THEN
        assertEquals("format", result);
    }

    @Test
    @DisplayName("resolveName keeps unknown names and tolerates a null type")
    void resolveName_unknownFieldOrNullType_returnsInput() {
        // GIVEN
        String unknown = "doesNotExist";

        // WHEN
        String unknownResult = WireFieldNames.resolveName(ExportRequestDto.class, unknown);
        String nullTypeResult = WireFieldNames.resolveName(null, "exportType");

        // THEN
        assertEquals("doesNotExist", unknownResult);
        assertEquals("exportType", nullTypeResult);
    }

    @Test
    @DisplayName("resolvePath translates nested and indexed segments")
    void resolvePath_nestedIndexedPath_returnsWirePath() {
        // GIVEN
        String javaPath = "lineItems[0].paramKey";

        // WHEN
        String result = WireFieldNames.resolvePath(Envelope.class, javaPath);

        // THEN
        assertEquals("line_items[0].param_key", result);
    }

    @Test
    @DisplayName("resolvePath returns null or blank input unchanged")
    void resolvePath_nullOrBlankInput_returnsInput() {
        // GIVEN / WHEN
        String nullPath = WireFieldNames.resolvePath(Envelope.class, null);
        String blankPath = WireFieldNames.resolvePath(Envelope.class, " ");

        // THEN
        assertNull(nullPath);
        assertEquals(" ", blankPath);
    }

    @Test
    @DisplayName("fromConstraintViolation reports param_key for a real ParameterDefinitionRequestDto")
    void fromConstraintViolation_realDto_usesSerializedName() {
        // GIVEN
        ParameterDefinitionRequestDto dto = new ParameterDefinitionRequestDto();
        dto.setParamKey("invalid key!");
        Set<ConstraintViolation<ParameterDefinitionRequestDto>> violations = validator.validate(dto);
        ConstraintViolation<ParameterDefinitionRequestDto> paramKeyViolation = violations.stream()
                .filter(v -> "paramKey".equals(v.getPropertyPath().toString()))
                .findFirst()
                .orElseThrow();

        // WHEN
        Map<String, Object> result = ValidationErrors.fromConstraintViolation(paramKeyViolation);

        // THEN
        assertEquals("param_key", result.get("field"));
        assertEquals("VALIDATION_INVALID_FORMAT", result.get("code"));
        assertEquals(Map.of(), result.get("params"));
    }

    @Test
    @DisplayName("fromFieldError reports export_type when the DTO type is known")
    void fromFieldError_withTargetType_usesSerializedName() {
        // GIVEN
        FieldError fieldError = new FieldError("exportRequestDto", "exportType", null, false,
                new String[] {"NotNull"}, null, "export_type is mandatory");

        // WHEN
        Map<String, Object> result = ValidationErrors.fromFieldError(fieldError, ExportRequestDto.class);

        // THEN
        assertEquals("export_type", result.get("field"));
        assertEquals("VALIDATION_REQUIRED", result.get("code"));
    }

    /** Nested fixture exercising collection element resolution. */
    static class Envelope {
        @JsonProperty("line_items")
        private List<ParameterDefinitionRequestDto> lineItems;
    }
}
