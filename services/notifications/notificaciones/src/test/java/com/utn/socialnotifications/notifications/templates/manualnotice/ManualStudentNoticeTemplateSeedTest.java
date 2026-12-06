package com.utn.socialnotifications.notifications.templates.manualnotice;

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
 * Coverage for the manual student notice (Tema 12, HU24) seeded by V56.
 */
class ManualStudentNoticeTemplateSeedTest {

    private static final String MIGRATION = "db/migration/V56__manual_student_notice_trigger.sql";
    private static final String EVENT_TYPE = "MANUAL_STUDENT_NOTICE_REQUESTED";
    private static final String TEMPLATE_ID = "TPL_MANUAL_STUDENT_NOTICE_REQUESTED";
    private static final String REASON = "Te recordamos que tenés evaluaciones pendientes antes del cierre.";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() { };

    @Test
    void templateIsValidAndShowsTheDocenteText() throws IOException {
        final TemplateSeed seed = seed();
        final TemplateValidationResult validation = new TemplateSyntaxValidator().validate(
                seed.title(), seed.body(), seed.requiredVariables(), seed.fallbackValues());
        assertTrue(validation.isValid(), () -> validation.errors().toString());

        final RenderedNotification rendered = engine(seed.toTemplate()).render(EVENT_TYPE, payload(REASON));

        assertTrue(rendered.templateFound());
        assertEquals(TEMPLATE_ID, rendered.templateId());
        assertEquals("Aviso de tu docente", rendered.title());
        assertEquals(REASON, rendered.body());
    }

    @Test
    void missingReasonFallsBackToAGenericNotice() throws IOException {
        final Map<String, Object> payload = payload(REASON);
        payload.remove("reason");

        final RenderedNotification rendered = engine(seed().toTemplate()).render(EVENT_TYPE, payload);

        assertEquals("Tu docente te envió un aviso. Ingresa a la plataforma para verlo.", rendered.body());
    }

    @Test
    void markupInTheReasonIsNotRenderedAsHtml() throws IOException {
        final RenderedNotification rendered = engine(seed().toTemplate())
                .render(EVENT_TYPE, payload("Hola <script>alert(1)</script> revisá la entrega"));

        assertFalse(rendered.body().contains("<script>"), rendered.body());
    }

    @Test
    void triggerIsMandatoryInAppAndPointsAtTheTemplate() throws IOException {
        final Matcher matcher = Pattern.compile(
                "'" + EVENT_TYPE + "',\\s*'[^']+',\\s*'(?<template>[A-Z_]+)',\\s*'ACTIVO',\\s*'IN_APP',"
                        + "\\s*'system',[^,]+,[^,]+,\\s*0,\\s*TRUE\\)",
                Pattern.DOTALL).matcher(sql());

        assertTrue(matcher.find(), "Missing mandatory IN_APP trigger for " + EVENT_TYPE);
        assertEquals(TEMPLATE_ID, matcher.group("template"));
    }

    @Test
    void noticeIsShownUnderCourses() throws IOException {
        assertTrue(sql().contains("('" + EVENT_TYPE + "', 'COURSES',"));
    }

    private static Map<String, Object> payload(final String reason) {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("notice_id", "0b8e7c52-6a1f-4d3b-9e2a-5f4c3b2a1d00");
        payload.put("student_id", "3fa85f64-5717-4562-b3fc-2c963f66afa6");
        payload.put("course_cohort_id", "7d2c5e1a-9b3f-4c8d-a1e2-3f4b5c6d7e8f");
        payload.put("sent_by", "docente_username");
        payload.put("reason", reason);
        return payload;
    }

    private static NotificationTemplateEngine engine(final NotificationTemplate template) {
        return new NotificationTemplateEngine(
                eventType -> Optional.of(template).filter(candidate -> candidate.getEventType().equals(eventType)),
                new TemplateVariableSanitizer(),
                new VariableTypeCoercer());
    }

    private static TemplateSeed seed() throws IOException {
        final Pattern pattern = Pattern.compile("\\('" + TEMPLATE_ID + "',\\s*1,\\s*'" + EVENT_TYPE
                + "',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'APROBADA'",
                Pattern.DOTALL);
        final Matcher matcher = pattern.matcher(sql());
        if (!matcher.find()) {
            fail("Missing approved template seed " + TEMPLATE_ID);
        }
        final Map<String, VariableType> types = new LinkedHashMap<>();
        OBJECT_MAPPER.readValue(matcher.group(5), STRING_MAP)
                .forEach((key, value) -> types.put(key, VariableType.valueOf(value)));
        return new TemplateSeed(
                matcher.group(1),
                matcher.group(2),
                OBJECT_MAPPER.readValue(matcher.group(3), STRING_LIST),
                OBJECT_MAPPER.readValue(matcher.group(4), STRING_MAP),
                types);
    }

    private static String sql() throws IOException {
        return new ClassPathResource(MIGRATION).getContentAsString(StandardCharsets.UTF_8);
    }

    private record TemplateSeed(String title, String body, List<String> requiredVariables,
                                Map<String, String> fallbackValues, Map<String, VariableType> variableTypes) {

        NotificationTemplate toTemplate() {
            return NotificationTemplate.builder()
                    .templateId(TEMPLATE_ID)
                    .eventType(EVENT_TYPE)
                    .titleTemplate(title)
                    .bodyTemplate(body)
                    .requiredVariables(requiredVariables)
                    .fallbackValues(fallbackValues)
                    .variableTypes(variableTypes)
                    .version(1)
                    .status(TemplateStatus.APROBADA)
                    .updatedByAdminId("system")
                    .updatedAt(Instant.parse("2026-10-17T00:00:00Z"))
                    .build();
        }
    }
}
