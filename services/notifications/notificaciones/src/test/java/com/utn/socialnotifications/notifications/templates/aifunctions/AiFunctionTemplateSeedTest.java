package com.utn.socialnotifications.notifications.templates.aifunctions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import com.utn.socialnotifications.notifications.templates.sanitizer.TemplateVariableSanitizer;
import com.utn.socialnotifications.notifications.templates.validation.TemplateSyntaxValidator;
import com.utn.socialnotifications.notifications.templates.validation.TemplateValidationResult;
import com.utn.socialnotifications.notifications.templates.validation.VariableTypeCoercer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Coverage for the AI mode-per-function notices (ADR-032, addendum section 6) seeded by V137.
 */
class AiFunctionTemplateSeedTest {

    private static final String MIGRATION = "db/migration/V137__ai_function_mode_notices.sql";
    private static final List<String> EVENT_TYPES = List.of(
            "AI_TEACHER_KEY_SUSPENDED", "AI_TEACHER_KEY_NO_BALANCE", "AI_TEACHER_KEY_REPLACED",
            "AI_TEACHER_KEY_AUTO_DEACTIVATED", "AI_FALLBACK_USED", "AI_FALLBACK_CAP_REACHED",
            "AI_FUNCTION_MODE_CHANGE_SCHEDULED", "AI_FUNCTION_MODE_CHANGED",
            "AI_FUNCTION_RETURNED_TO_ORGANIZATION", "AI_GRADING_MOVED_TO_MANUAL");
    private static final Map<String, String[]> EXPECTED = Map.of(
            "AI_TEACHER_KEY_SUSPENDED", new String[] {
                "Key suspendida en %s",
                "Tu key de Tutor en %s quedó suspendida por errores repetidos hasta el 20/11. Podés probarla de nuevo desde el panel del curso."},
            "AI_TEACHER_KEY_NO_BALANCE", new String[] {
                "Sin saldo en tu key de %s",
                "Tu key de Tutor en %s no tiene saldo. Cargá saldo en tu proveedor y probala de nuevo desde el panel del curso."},
            "AI_TEACHER_KEY_REPLACED", new String[] {
                "Tu key fue reemplazada en %s",
                "Otro docente reemplazó tu key de Tutor en %s. Tu activación quedó desactivada."},
            "AI_TEACHER_KEY_AUTO_DEACTIVATED", new String[] {
                "Key desactivada en %s",
                "Tu key de Tutor en %s se desactivó porque dejaste el curso."},
            "AI_FALLBACK_USED", new String[] {
                "Se usó la key de la organización en %s",
                "La función Tutor de %s usó la key de la organización el 20/11 porque tu key no pudo responder."},
            "AI_FALLBACK_CAP_REACHED", new String[] {
                "Tope de respaldo alcanzado en %s",
                "Se alcanzó el tope de USD 50,00 de respaldo de Tutor en %s para este mes. La función queda cortada hasta el próximo período."},
            "AI_FUNCTION_MODE_CHANGE_SCHEDULED", new String[] {
                "Cambio programado en %s",
                "Tutor en %s pasará a solo con key del docente el 20/11. Si el cambio no corresponde, el admin de la organización lo puede cancelar."},
            "AI_FUNCTION_MODE_CHANGED", new String[] {
                "Cambió Tutor en %s",
                "Tutor en %s ahora está solo con key del docente."},
            "AI_FUNCTION_RETURNED_TO_ORGANIZATION", new String[] {
                "Volvió la key de la organización en %s",
                "Tutor en %s volvió a usar la key de la organización. Tu key sigue activa y tiene prioridad."},
            "AI_GRADING_MOVED_TO_MANUAL", new String[] {
                "Correcciones pasadas a manual en %s",
                "4 correcciones de %s pasaron a corrección manual porque no hubo IA disponible en el plazo."});
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() { };

    @Test
    void everyTemplateIsValid() throws IOException {
        for (String eventType : EVENT_TYPES) {
            final TemplateSeed seed = seed(eventType);
            final TemplateValidationResult validation = new TemplateSyntaxValidator().validate(
                    seed.title(), seed.body(), seed.requiredVariables(), seed.fallbackValues());
            assertTrue(validation.isValid(), () -> eventType + " " + validation.errors());
            assertFalse(seed.requiredVariables().contains("course_name"), eventType);
        }
    }

    @Test
    void everyTypeRendersExactCopyWithTheCourseName() throws IOException {
        for (String eventType : EVENT_TYPES) {
            final RenderedNotification rendered = render(eventType, payload("course_name", "Algoritmos"));
            assertEquals(EXPECTED.get(eventType)[0].formatted("Algoritmos"), rendered.title(), eventType);
            assertEquals(EXPECTED.get(eventType)[1].formatted("Algoritmos"), rendered.body(), eventType);
        }
    }

    @Test
    void everyTypeFallsBackToTuCursoWithoutTheCourseName() throws IOException {
        for (String eventType : EVENT_TYPES) {
            final RenderedNotification rendered = render(eventType, payload());
            assertEquals(EXPECTED.get(eventType)[0].formatted("tu curso"), rendered.title(), eventType);
            assertEquals(EXPECTED.get(eventType)[1].formatted("tu curso"), rendered.body(), eventType);
            assertFalse(rendered.title().contains("{{") || rendered.body().contains("{{"), eventType);
        }
    }

    @Test
    void missingSuspensionDateFallsBackToANeutralPhrase() throws IOException {
        final Map<String, Object> payload = payload();
        payload.remove("suspended_until_label");
        final RenderedNotification rendered = render("AI_TEACHER_KEY_SUSPENDED", payload);

        assertEquals("Tu key de Tutor en tu curso quedó suspendida por errores repetidos hasta el día en que la "
                + "pruebes de nuevo. Podés probarla de nuevo desde el panel del curso.", rendered.body());
    }

    @Test
    void everyEventHasAMandatoryInAppTriggerAndIsShownUnderSystem() throws IOException {
        final String sql = sql();
        for (String eventType : EVENT_TYPES) {
            final Matcher matcher = Pattern.compile(
                    "'" + eventType + "',\\s*'[^']+',\\s*'(?<template>[A-Z_]+)',\\s*'ACTIVO',\\s*'IN_APP',"
                            + "\\s*'system',[^,]+,[^,]+,\\s*0,\\s*TRUE\\)",
                    Pattern.DOTALL).matcher(sql);
            assertTrue(matcher.find(), "Missing mandatory IN_APP trigger for " + eventType);
            assertEquals("TPL_" + eventType, matcher.group("template"));
            assertTrue(sql.contains("('" + eventType + "', 'SYSTEM',"), eventType);
        }
        assertFalse(sql.contains("'EMAIL'") || sql.contains("'TELEGRAM'"), "in-app only");
    }

    private static Map<String, Object> payload(final Object... pairs) {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("recipient_user_id", "3fa85f64-5717-4562-b3fc-2c963f66afa6");
        payload.put("function_name", "Tutor");
        payload.put("suspended_until_label", "20/11");
        payload.put("reason_label", "dejaste el curso");
        payload.put("date_label", "20/11");
        payload.put("cap_amount_usd", "50,00");
        payload.put("cap_period_label", "este mes");
        payload.put("new_mode_label", "solo con key del docente");
        payload.put("effective_date_label", "20/11");
        payload.put("pending_count", 4);
        for (int i = 0; i < pairs.length; i += 2) {
            payload.put((String) pairs[i], pairs[i + 1]);
        }
        return payload;
    }

    private static RenderedNotification render(final String eventType, final Map<String, Object> payload)
            throws IOException {
        final RenderedNotification rendered = new NotificationTemplateEngine(
                type -> Optional.of(seed(eventType).toTemplate()).filter(t -> t.getEventType().equals(type)),
                new TemplateVariableSanitizer(),
                new VariableTypeCoercer()).render(eventType, payload);
        assertTrue(rendered.templateFound(), eventType);
        assertEquals("TPL_" + eventType, rendered.templateId());
        return rendered;
    }

    private static TemplateSeed seed(final String eventType) {
        try {
            final String templateId = "TPL_" + eventType;
            final Pattern pattern = Pattern.compile("\\('" + templateId + "',\\s*1,\\s*'" + eventType
                    + "',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'APROBADA'",
                    Pattern.DOTALL);
            final Matcher matcher = pattern.matcher(sql());
            if (!matcher.find()) {
                fail("Missing approved template seed " + templateId);
            }
            final Map<String, VariableType> types = new LinkedHashMap<>();
            OBJECT_MAPPER.readValue(matcher.group(5), STRING_MAP)
                    .forEach((key, value) -> types.put(key, VariableType.valueOf(value)));
            return new TemplateSeed(templateId, eventType, matcher.group(1), matcher.group(2),
                    OBJECT_MAPPER.readValue(matcher.group(3), STRING_LIST),
                    OBJECT_MAPPER.readValue(matcher.group(4), STRING_MAP), types);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static String sql() throws IOException {
        return new ClassPathResource(MIGRATION).getContentAsString(StandardCharsets.UTF_8);
    }

    private record TemplateSeed(String templateId, String eventType, String title, String body,
                                List<String> requiredVariables, Map<String, String> fallbackValues,
                                Map<String, VariableType> variableTypes) {

        NotificationTemplate toTemplate() {
            return NotificationTemplate.builder()
                    .templateId(templateId)
                    .eventType(eventType)
                    .titleTemplate(title)
                    .bodyTemplate(body)
                    .requiredVariables(requiredVariables)
                    .fallbackValues(fallbackValues)
                    .variableTypes(variableTypes)
                    .version(1)
                    .status(TemplateStatus.APROBADA)
                    .updatedByAdminId("system")
                    .updatedAt(Instant.parse("2026-10-18T00:00:00Z"))
                    .build();
        }
    }
}
