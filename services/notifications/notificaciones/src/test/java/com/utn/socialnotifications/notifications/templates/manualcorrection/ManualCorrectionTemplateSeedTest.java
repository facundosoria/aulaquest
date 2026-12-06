package com.utn.socialnotifications.notifications.templates.manualcorrection;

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
 * Coverage for the manual correction deadline notices (G04) seeded by V62.
 */
class ManualCorrectionTemplateSeedTest {

    private static final String MIGRATION = "db/migration/V62__manual_correction_deadline_triggers.sql";
    private static final String DUE_SOON = "MANUAL_CORRECTION_DUE_SOON";
    private static final String HANDED_TO_AI = "MANUAL_CORRECTION_HANDED_TO_AI";
    private static final String WITHOUT_SUGGESTION = "MANUAL_CORRECTION_WITHOUT_SUGGESTION";
    private static final List<String> EVENT_TYPES = List.of(DUE_SOON, HANDED_TO_AI, WITHOUT_SUGGESTION);
    private static final String LABEL = "20/10 a las 12:00";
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
        }
    }

    @Test
    void dueSoonShowsCountAndLabelExactly() throws IOException {
        final RenderedNotification rendered = render(DUE_SOON, payload("pending_count", 3,
                "teacher_due_at", "2026-10-20T15:00:00Z", "teacher_due_at_label", LABEL));

        assertEquals("Correcciones por vencer", rendered.title());
        assertEquals("Respuestas por corregir: 3. Tu plazo vence el 20/10 a las 12:00.", rendered.body());
    }

    @Test
    void handedToAiShowsCountAndLabelExactly() throws IOException {
        final RenderedNotification rendered = render(HANDED_TO_AI, payload("with_suggestion_count", 1,
                "editable_until", "2026-10-21T13:50:00Z", "editable_until_label", LABEL));

        assertEquals("Venció tu plazo de corrección", rendered.title());
        assertEquals("Respuestas con nota sugerida por la IA: 1. Podés revisarlas y cambiar la nota hasta el "
                + "20/10 a las 12:00.", rendered.body());
    }

    @Test
    void withoutSuggestionShowsCountAndLabelExactly() throws IOException {
        final RenderedNotification rendered = render(WITHOUT_SUGGESTION, payload("without_suggestion_count", 2,
                "editable_until", "2026-10-21T13:50:00Z", "editable_until_label", LABEL));

        assertEquals("Respuestas sin nota sugerida", rendered.title());
        assertEquals("Respuestas sin sugerencia de la IA: 2. Corregilas antes del 20/10 a las 12:00: si no, la "
                + "entrega a la que pertenece cada una vence sin nota, aunque sus otras respuestas tengan sugerencia.",
                rendered.body());
    }

    @Test
    void missingLabelFallsBackToANeutralPhrase() throws IOException {
        final RenderedNotification rendered = render(DUE_SOON, payload("pending_count", 3,
                "teacher_due_at", "2026-10-20T15:00:00Z"));

        assertEquals("Respuestas por corregir: 3. Tu plazo vence el día indicado en la cola de corrección.",
                rendered.body());
        assertFalse(rendered.body().contains("{{"), rendered.body());
    }

    @Test
    void everyEventHasAMandatoryInAppTriggerAndIsShownUnderChallenges() throws IOException {
        final String sql = sql();
        for (String eventType : EVENT_TYPES) {
            final Matcher matcher = Pattern.compile(
                    "'" + eventType + "',\\s*'[^']+',\\s*'(?<template>[A-Z_]+)',\\s*'ACTIVO',\\s*'IN_APP',"
                            + "\\s*'system',[^,]+,[^,]+,\\s*0,\\s*TRUE\\)",
                    Pattern.DOTALL).matcher(sql);
            assertTrue(matcher.find(), "Missing mandatory IN_APP trigger for " + eventType);
            assertEquals("TPL_" + eventType, matcher.group("template"));
            assertTrue(sql.contains("('" + eventType + "', 'CHALLENGES',"), eventType);
        }
    }

    private static Map<String, Object> payload(final Object... pairs) {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("recipient_user_id", "3fa85f64-5717-4562-b3fc-2c963f66afa6");
        payload.put("challenge_id", "9b1d7c3e-2222-4a8b-8c1d-000000000010");
        payload.put("content_id", "a3e4f5b6-3333-4d5e-9f6a-000000000020");
        payload.put("target_url", "/challenges/theoretical/corrections");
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
