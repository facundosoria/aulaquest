package com.utn.socialnotifications.notifications.templates.integrityreview;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
 * Coverage for the integrity review notice (G04) seeded by V99.
 */
class IntegrityReviewTemplateSeedTest {

    private static final String MIGRATION = "db/migration/V99__integrity_review_requested_trigger.sql";
    private static final String EVENT_TYPE = "INTEGRITY_REVIEW_REQUESTED";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() { };

    @Test
    void templateIsApprovedAndValid() throws IOException {
        final TemplateSeed seed = seed();
        final TemplateValidationResult validation = new TemplateSyntaxValidator().validate(
                seed.title(), seed.body(), seed.requiredVariables(), seed.fallbackValues());
        assertTrue(validation.isValid(), () -> validation.errors().toString());
    }

    @Test
    void bodyShowsTheMessageExactly() throws IOException {
        final String message = "a".repeat(500);
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("student_id", "3fa85f64-5717-4562-b3fc-2c963f66afa6");
        payload.put("course_id", null);
        payload.put("challenge_title", null);
        payload.put("teacher_name", null);
        payload.put("message", message);

        final RenderedNotification rendered = new NotificationTemplateEngine(
                type -> Optional.of(seed().toTemplate()).filter(t -> t.getEventType().equals(type)),
                new TemplateVariableSanitizer(),
                new VariableTypeCoercer()).render(EVENT_TYPE, payload);

        assertTrue(rendered.templateFound());
        assertEquals("TPL_" + EVENT_TYPE, rendered.templateId());
        assertEquals("Tu profe quiere hablar con vos", rendered.title());
        assertEquals(message, rendered.body());
    }

    @Test
    void messageSlightlyOverTheContractLimitIsNotTruncated() throws IOException {
        final String message = "a".repeat(501);
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("student_id", "3fa85f64-5717-4562-b3fc-2c963f66afa6");
        payload.put("message", message);

        final RenderedNotification rendered = new NotificationTemplateEngine(
                type -> Optional.of(seed().toTemplate()).filter(t -> t.getEventType().equals(type)),
                new TemplateVariableSanitizer(),
                new VariableTypeCoercer()).render(EVENT_TYPE, payload);

        assertTrue(rendered.templateFound());
        assertEquals(message, rendered.body());
    }

    @Test
    void everyEventHasAMandatoryInAppTriggerShownUnderChallenges() throws IOException {
        final String sql = sql();
        final Matcher matcher = Pattern.compile(
                "'" + EVENT_TYPE + "',\\s*'[^']+',\\s*'(?<template>[A-Z_]+)',\\s*'ACTIVO',\\s*'IN_APP',"
                        + "\\s*'system',[^,]+,[^,]+,\\s*0,\\s*TRUE\\)",
                Pattern.DOTALL).matcher(sql);
        assertTrue(matcher.find(), "Missing mandatory IN_APP trigger for " + EVENT_TYPE);
        assertEquals("TPL_" + EVENT_TYPE, matcher.group("template"));
        assertTrue(sql.contains("('" + EVENT_TYPE + "', 'CHALLENGES',"));
    }

    private static TemplateSeed seed() {
        try {
            final String templateId = "TPL_" + EVENT_TYPE;
            final Pattern pattern = Pattern.compile("\\('" + templateId + "',\\s*1,\\s*'" + EVENT_TYPE
                    + "',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'APROBADA'",
                    Pattern.DOTALL);
            final Matcher matcher = pattern.matcher(sql());
            if (!matcher.find()) {
                fail("Missing approved template seed " + templateId);
            }
            final Map<String, VariableType> types = new LinkedHashMap<>();
            OBJECT_MAPPER.readValue(matcher.group(5), STRING_MAP)
                    .forEach((key, value) -> types.put(key, VariableType.valueOf(value)));
            return new TemplateSeed(templateId, EVENT_TYPE, matcher.group(1), matcher.group(2),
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
                    .updatedAt(Instant.parse("2026-10-24T00:00:00Z"))
                    .build();
        }
    }
}
