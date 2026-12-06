package com.utn.socialnotifications.notifications.templates.validation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class TemplateSyntaxValidatorTest {

    private static final String TITLE = "Tu desafío vence pronto";
    private static final String BODY = "Hola {{nombre_usuario}}, tu desafío {{titulo_curso}} vence en 24hs";
    private static final List<String> REQUIRED = List.of("nombre_usuario", "titulo_curso");

    private final TemplateSyntaxValidator validator = new TemplateSyntaxValidator();

    private static TemplateValidationError only(final TemplateValidationResult result) {
        assertEquals(1, result.errors().size(), () -> "expected one error, got " + result.errors());
        return result.errors().get(0);
    }

    // ---- acceptance criteria from Taiga ----

    @Test
    void unclosedPlaceholderIsRejectedWithItsPosition() {
        TemplateValidationResult result = validator.validate(TITLE, "Hola {{nombre_usuario", REQUIRED, Map.of());
        assertFalse(result.isValid());
        TemplateValidationError error = only(result);
        assertEquals(TemplateValidationError.UNCLOSED_PLACEHOLDER, error.code());
        assertEquals(TemplateValidationError.FIELD_BODY, error.field());
        assertEquals(5, error.position());
    }

    @Test
    void undeclaredVariableIsRejected() {
        TemplateValidationResult result = validator.validate(
                TITLE, "Hola {{nombre_usuario}}, curso {{curso_id}}", List.of("nombre_usuario"), Map.of());
        assertFalse(result.isValid());
        TemplateValidationError error = only(result);
        assertEquals(TemplateValidationError.UNDECLARED_VARIABLE, error.code());
        assertEquals("Hola {{nombre_usuario}}, curso ".length(), error.position());
        assertTrue(error.message().contains("curso_id"));
    }

    @Test
    void validTemplateWithAllVariablesDeclaredHasNoErrorsNorWarnings() {
        TemplateValidationResult result = validator.validate(TITLE, BODY, REQUIRED, Map.of());
        assertTrue(result.isValid());
        assertTrue(result.warnings().isEmpty());
        assertEquals(List.of("nombre_usuario", "titulo_curso"), List.copyOf(result.referencedVariables()));
    }

    // ---- delimiter and name rules (BR-01, BR-07) ----

    @Test
    void nestedPlaceholderIsRejected() {
        TemplateValidationResult result = validator.validate(TITLE, "Hola {{a{{b}}}}", List.of("a", "b"), Map.of());
        assertFalse(result.isValid());
        assertTrue(result.errors().stream()
                .anyMatch(error -> TemplateValidationError.NESTED_PLACEHOLDER.equals(error.code())
                        && error.position() == 8));
    }

    @Test
    void closingWithoutOpeningIsRejected() {
        TemplateValidationResult result = validator.validate(TITLE, "Hola }} mundo", REQUIRED, Map.of());
        TemplateValidationError error = only(result);
        assertEquals(TemplateValidationError.UNEXPECTED_CLOSE, error.code());
        assertEquals(5, error.position());
    }

    @Test
    void emptyPlaceholderIsRejected() {
        TemplateValidationResult result = validator.validate(TITLE, "Hola {{ }} mundo", REQUIRED, Map.of());
        TemplateValidationError error = only(result);
        assertEquals(TemplateValidationError.EMPTY_VARIABLE, error.code());
        assertEquals(5, error.position());
    }

    @Test
    void variableNameMustBeSnakeCase() {
        TemplateValidationResult result = validator.validate(TITLE, "Hola {{NombreUsuario}}", REQUIRED, Map.of());
        TemplateValidationError error = only(result);
        assertEquals(TemplateValidationError.INVALID_VARIABLE_NAME, error.code());
        assertTrue(error.message().contains("NombreUsuario"));
    }

    @Test
    void whitespaceAroundTheNameIsTolerated() {
        TemplateValidationResult result = validator.validate(TITLE, "Hola {{ nombre_usuario }}", REQUIRED, Map.of());
        assertTrue(result.isValid());
        assertTrue(result.referencedVariables().contains("nombre_usuario"));
    }

    @Test
    void singleBracesArePlainText() {
        TemplateValidationResult result = validator.validate(TITLE, "Set {a} and {b}", REQUIRED, Map.of());
        assertTrue(result.isValid());
        assertTrue(result.referencedVariables().isEmpty());
    }

    // ---- declaration cross-check (BR-02, BR-03) ----

    @Test
    void fallbackVariablesCountAsDeclared() {
        TemplateValidationResult result = validator.validate(
                TITLE, BODY, List.of("nombre_usuario"), Map.of("titulo_curso", "tu curso"));
        assertTrue(result.isValid());
    }

    @Test
    void declaredButUnusedVariableIsOnlyAWarning() {
        TemplateValidationResult result = validator.validate(
                TITLE, "Hola {{nombre_usuario}}", REQUIRED, Map.of("fecha_limite", "pronto"));
        assertTrue(result.isValid());
        assertEquals(2, result.warnings().size());
        assertTrue(result.warnings().get(0).contains("titulo_curso"));
        assertTrue(result.warnings().get(1).contains("fecha_limite"));
    }

    @Test
    void undeclaredVariableIsReportedOncePerName() {
        TemplateValidationResult result = validator.validate(
                "{{curso_id}}", "{{curso_id}} y {{curso_id}}", List.of(), Map.of());
        TemplateValidationError error = only(result);
        assertEquals(TemplateValidationError.FIELD_TITLE, error.field());
        assertEquals(0, error.position());
    }

    @Test
    void titleAndBodyAreValidatedWithTheirOwnField() {
        TemplateValidationResult result = validator.validate("Hola {{x", "Chau }}", List.of("x"), Map.of());
        assertEquals(2, result.errors().size());
        assertEquals(TemplateValidationError.FIELD_TITLE, result.errors().get(0).field());
        assertEquals(TemplateValidationError.UNCLOSED_PLACEHOLDER, result.errors().get(0).code());
        assertEquals(TemplateValidationError.FIELD_BODY, result.errors().get(1).field());
        assertEquals(TemplateValidationError.UNEXPECTED_CLOSE, result.errors().get(1).code());
    }

    @Test
    void nullTextsAndDeclarationsAreTreatedAsEmpty() {
        TemplateValidationResult result = validator.validate(null, null, null, null);
        assertTrue(result.isValid());
        assertTrue(result.referencedVariables().isEmpty());
    }

    // ---- forbidden variable names (G02-T09, BR-02) ----

    @Test
    void variableMatchingAForbiddenTermIsRejected() {
        TemplateValidationResult result = validator.validate(
                "Hola", "Hola {{access_token}}", List.of("access_token"), Map.of());
        assertFalse(result.isValid());
        TemplateValidationError error = only(result);
        assertEquals(TemplateValidationError.PROHIBITED_VARIABLE_NAME, error.code());
        assertEquals(TemplateValidationError.FIELD_VARIABLE, error.field());
        assertTrue(error.message().contains("access_token"));
    }

    @Test
    void forbiddenTermInAFallbackVariableIsRejected() {
        TemplateValidationResult result = validator.validate(
                "Hola", "Hola {{client_secret}}", List.of(), Map.of("client_secret", "x"));
        assertFalse(result.isValid());
        assertEquals(TemplateValidationError.PROHIBITED_VARIABLE_NAME, only(result).code());
    }

    @Test
    void harmlessVariableNamesAreAccepted() {
        assertTrue(validator.validate(TITLE, BODY, REQUIRED, Map.of()).isValid());
    }

    // ---- domain overload and extraction ----

    @Test
    void validatesADomainTemplateAgainstItsOwnDeclarations() {
        NotificationTemplate template = NotificationTemplate.builder()
                .templateId("TPL_OK")
                .eventType("EVT")
                .titleTemplate(TITLE)
                .bodyTemplate(BODY)
                .requiredVariables(REQUIRED)
                .fallbackValues(Map.of())
                .version(1)
                .status(TemplateStatus.BORRADOR)
                .updatedByAdminId("admin-1")
                .updatedAt(Instant.parse("2026-09-21T10:00:00Z"))
                .build();
        assertTrue(validator.validate(template).isValid());
    }

    @Test
    void extractVariablesReturnsNamesInOrderWithoutDuplicates() {
        Set<String> names = validator.extractVariables("{{b}} {{a}} {{b}} {{ c }}");
        assertEquals(List.of("b", "a", "c"), List.copyOf(names));
        assertThrows(UnsupportedOperationException.class, () -> names.add("d"));
        assertTrue(validator.extractVariables(null).isEmpty());
    }

    @Test
    void extractVariablesIgnoresBrokenPlaceholders() {
        assertEquals(Set.of("a"), validator.extractVariables("{{a}} {{Bad}} {{unclosed"));
    }

    // ---- result and exception ----

    @Test
    void resultCollectionsAreImmutable() {
        TemplateValidationResult result = validator.validate(TITLE, BODY, REQUIRED, Map.of());
        assertThrows(UnsupportedOperationException.class, () -> result.errors().add(null));
        assertThrows(UnsupportedOperationException.class, () -> result.warnings().add("x"));
        assertThrows(UnsupportedOperationException.class, () -> result.referencedVariables().add("x"));
    }

    @Test
    void exceptionSummarizesTheFirstError() {
        TemplateValidationResult result = validator.validate("Hola {{x", "Chau }}", List.of("x"), Map.of());
        TemplateValidationException exception = new TemplateValidationException(result);
        assertEquals(result, exception.getResult());
        assertTrue(exception.getMessage().contains("UNCLOSED_PLACEHOLDER"));
        assertTrue(exception.getMessage().contains("title"));
        assertTrue(exception.getMessage().contains("2 error(s)"));
    }

    @Test
    void exceptionWithoutErrorsHasGenericMessage() {
        TemplateValidationResult valid = validator.validate(TITLE, BODY, REQUIRED, Map.of());
        assertEquals("Template validation failed", new TemplateValidationException(valid).getMessage());
    }
}
