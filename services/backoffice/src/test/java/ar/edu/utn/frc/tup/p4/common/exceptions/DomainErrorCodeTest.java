package ar.edu.utn.frc.tup.p4.common.exceptions;

import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationError;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ValidationResult;
import ar.edu.utn.frc.tup.p4.administration.entities.ParameterDefinition;
import ar.edu.utn.frc.tup.p4.administration.exceptions.InvalidParameterValueException;
import ar.edu.utn.frc.tup.p4.administration.repositories.ParameterDefinitionRepository;
import ar.edu.utn.frc.tup.p4.administration.services.impl.ParameterValidationServiceImpl;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ParameterValidationStrategy;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.ValidationErrorCode;
import ar.edu.utn.frc.tup.p4.administration.services.strategies.impl.JsonStructureValidationStrategy;
import ar.edu.utn.frc.tup.p4.reporting.dtos.export.ExportJobResponseDto;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Unit tests verifying domain error code and parameter mapping across slices.
 */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
@DisplayName("Unit tests for domain error code mapping")
class DomainErrorCodeTest {

    @Mock
    private ParameterValidationStrategy validationStrategy;

    @Mock
    private ParameterDefinitionRepository definitionRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    @DisplayName("OutOfRange validation error maps to BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE")
    void validateOrThrow_outOfRange_mapsToSpecificErrorCode() {
        // GIVEN
        ParameterValidationServiceImpl service = new ParameterValidationServiceImpl(
                List.of(validationStrategy), definitionRepository);
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("PAR-03")
                .valueType("INTEGER")
                .build();
        ValidationError error = new ValidationError("value", ValidationErrorCode.OUT_OF_RANGE,
                "Value must be between 1 and 100");
        when(validationStrategy.supports("INTEGER")).thenReturn(true);
        when(validationStrategy.validate(eq("PAR-03"), eq(150), any()))
                .thenReturn(ValidationResult.invalid(error));

        // WHEN
        InvalidParameterValueException ex = assertThrows(
                InvalidParameterValueException.class,
                () -> service.validateOrThrow(definition, 150)
        );

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE, ex.getCode());
        assertEquals("PAR-03", ex.getParams().get("key"));
        assertEquals("value", ex.getParams().get("field"));
        assertEquals(1, ex.getErrors().size());
        assertEquals("BACKOFFICE_PARAMETER_VALUE_OUT_OF_RANGE", ex.getErrors().get(0).get("code"));
    }

    @Test
    @DisplayName("Structured domainCode on BUSINESS_RULE_VIOLATION is preserved regardless of message wording")
    void validateOrThrow_domainCodePresent_preservesDomainCodeRegardlessOfMessageWording() {
        // GIVEN
        ParameterValidationServiceImpl service = new ParameterValidationServiceImpl(
                List.of(validationStrategy), definitionRepository);
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("PAR-01")
                .valueType("OBJECT")
                .build();
        ValidationError firstWording = ValidationError.builder()
                .field("value")
                .code(ValidationErrorCode.BUSINESS_RULE_VIOLATION)
                .domainCode(BackofficeErrorCode.BACKOFFICE_PARAMETER_XP_NOT_INCREASING)
                .message("First wording mentioning difficulty")
                .build();
        ValidationError secondWording = ValidationError.builder()
                .field("value")
                .code(ValidationErrorCode.BUSINESS_RULE_VIOLATION)
                .domainCode(BackofficeErrorCode.BACKOFFICE_PARAMETER_XP_NOT_INCREASING)
                .message("Completely reworded message mentioning level")
                .build();
        when(validationStrategy.supports("OBJECT")).thenReturn(true);
        when(validationStrategy.validate(eq("PAR-01"), eq(Map.of("step", 1)), any()))
                .thenReturn(ValidationResult.invalid(firstWording));
        when(validationStrategy.validate(eq("PAR-01"), eq(Map.of("step", 2)), any()))
                .thenReturn(ValidationResult.invalid(secondWording));

        // WHEN
        BusinessRuleViolationException firstEx = assertThrows(
                BusinessRuleViolationException.class,
                () -> service.validateOrThrow(definition, Map.of("step", 1))
        );
        BusinessRuleViolationException secondEx = assertThrows(
                BusinessRuleViolationException.class,
                () -> service.validateOrThrow(definition, Map.of("step", 2))
        );

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_PARAMETER_XP_NOT_INCREASING, firstEx.getCode());
        assertEquals(BackofficeErrorCode.BACKOFFICE_PARAMETER_XP_NOT_INCREASING, secondEx.getCode());
        assertEquals(HttpStatus.UNPROCESSABLE_CONTENT, firstEx.getStatusCode());
        assertEquals("PAR-01", firstEx.getParams().get("key"));
    }

    @Test
    @DisplayName("BUSINESS_RULE_VIOLATION without domainCode falls back to VALIDATION_ERROR even when message has keywords")
    void validateOrThrow_businessRuleWithoutDomainCode_fallsBackToGenericValidationError() {
        // GIVEN
        ParameterValidationServiceImpl service = new ParameterValidationServiceImpl(
                List.of(validationStrategy), definitionRepository);
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("PAR-01")
                .valueType("OBJECT")
                .build();
        ValidationError error = new ValidationError("value", ValidationErrorCode.BUSINESS_RULE_VIOLATION,
                "XP values must increase for each difficulty level");
        when(validationStrategy.supports("OBJECT")).thenReturn(true);
        when(validationStrategy.validate(eq("PAR-01"), any(), any()))
                .thenReturn(ValidationResult.invalid(error));

        // WHEN
        BusinessRuleViolationException ex = assertThrows(
                BusinessRuleViolationException.class,
                () -> service.validateOrThrow(definition, Map.of())
        );

        // THEN
        assertEquals(BackofficeErrorCode.VALIDATION_ERROR, ex.getCode());
        assertEquals("PAR-01", ex.getParams().get("key"));
        assertEquals("VALIDATION_ERROR", ex.getErrors().get(0).get("code"));
    }

    @Test
    @DisplayName("Difficulty XP with duplicate XP values maps to BACKOFFICE_PARAMETER_XP_NOT_INCREASING with params")
    void validateOrThrow_duplicateXpRealRules_mapsToXpNotIncreasingWithParams() {
        // GIVEN
        JsonStructureValidationStrategy strategy = new JsonStructureValidationStrategy();
        ParameterValidationServiceImpl service = new ParameterValidationServiceImpl(
                List.of(strategy), definitionRepository);
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("PAR-01")
                .valueType("OBJECT")
                .validationRules(Map.of("rule", "difficulty_xp"))
                .build();
        Map<String, Object> invalidValue = Map.of(
                "easy", 100,
                "medium", 100,
                "hard", 300
        );

        // WHEN
        BusinessRuleViolationException ex = assertThrows(
                BusinessRuleViolationException.class,
                () -> service.validateOrThrow(definition, invalidValue)
        );

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_PARAMETER_XP_NOT_INCREASING, ex.getCode());
        assertEquals("PAR-01", ex.getParams().get("key"));
        assertEquals(1, ex.getErrors().size());
        Map<String, Object> item = ex.getErrors().get(0);
        assertEquals("value", item.get("field"));
        assertEquals("BACKOFFICE_PARAMETER_XP_NOT_INCREASING", item.get("code"));
        assertNotNull(item.get("params"));
        assertTrue(item.get("params") instanceof Map);
        assertNotNull(item.get("message"));
    }

    @Test
    @DisplayName("Difficulty XP with missing base difficulties maps to BACKOFFICE_PARAMETER_DIFFICULTIES_INVALID")
    void validateOrThrow_missingBaseDifficultiesRealRules_mapsToDifficultiesInvalid() {
        // GIVEN
        JsonStructureValidationStrategy strategy = new JsonStructureValidationStrategy();
        ParameterValidationServiceImpl service = new ParameterValidationServiceImpl(
                List.of(strategy), definitionRepository);
        ParameterDefinition definition = ParameterDefinition.builder()
                .paramKey("PAR-01")
                .valueType("OBJECT")
                .validationRules(Map.of("rule", "difficulty_xp"))
                .build();
        Map<String, Object> invalidValue = Map.of(
                "easy", 100
        );

        // WHEN
        BusinessRuleViolationException ex = assertThrows(
                BusinessRuleViolationException.class,
                () -> service.validateOrThrow(definition, invalidValue)
        );

        // THEN
        assertEquals(BackofficeErrorCode.BACKOFFICE_PARAMETER_DIFFICULTIES_INVALID, ex.getCode());
        assertEquals("PAR-01", ex.getParams().get("key"));
        assertEquals(1, ex.getErrors().size());
        Map<String, Object> item = ex.getErrors().get(0);
        assertEquals("BACKOFFICE_PARAMETER_DIFFICULTIES_INVALID", item.get("code"));
        assertNotNull(item.get("params"));
    }

    @Test
    @DisplayName("ExportJobResponseDto serializes error_code and error_params in snake_case")
    void exportJobResponseDto_withErrorFields_serializesToSnakeCase() throws Exception {
        // GIVEN
        UUID jobId = UUID.randomUUID();
        ExportJobResponseDto dto = ExportJobResponseDto.builder()
                .jobId(jobId)
                .errorMessage("Export processing failed")
                .errorCode("BACKOFFICE_EXPORT_FAILED")
                .errorParams(Collections.emptyMap())
                .build();

        // WHEN
        String json = objectMapper.writeValueAsString(dto);

        // THEN
        assertNotNull(json);
        assertTrue(json.contains("\"error_code\":\"BACKOFFICE_EXPORT_FAILED\""));
        assertTrue(json.contains("\"error_params\":{}"));
        assertTrue(json.contains("\"error_message\":\"Export processing failed\""));
    }

    @Test
    @DisplayName("BackofficeErrorCode enum has standard HTTP statuses")
    void backofficeErrorCode_verifyStatusMappings() {
        // GIVEN / WHEN / THEN
        assertEquals(HttpStatus.NOT_FOUND, BackofficeErrorCode.BACKOFFICE_PARAMETER_NOT_FOUND.getHttpStatus());
        assertEquals(HttpStatus.CONFLICT, BackofficeErrorCode.BACKOFFICE_ALERT_THRESHOLD_DUPLICATE.getHttpStatus());
        assertEquals(HttpStatus.NOT_FOUND, BackofficeErrorCode.BACKOFFICE_EXPORT_NOT_FOUND.getHttpStatus());
        assertEquals(HttpStatus.GONE, BackofficeErrorCode.BACKOFFICE_EXPORT_EXPIRED.getHttpStatus());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, BackofficeErrorCode.BACKOFFICE_LLM_NOT_CONFIGURED.getHttpStatus());
    }
}
