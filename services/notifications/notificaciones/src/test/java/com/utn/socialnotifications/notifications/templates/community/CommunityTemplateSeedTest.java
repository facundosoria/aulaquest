package com.utn.socialnotifications.notifications.templates.community;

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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * Coverage for the community (G08) templates, triggers and category seeded by V55 (issue #203).
 */
class CommunityTemplateSeedTest {

    private static final String MIGRATION = "db/migration/V55__community_notification_triggers.sql";
    private static final String ANSWER_RECEIVED = "COMMUNITY_ANSWER_RECEIVED";
    private static final List<String> EVENT_TYPES = List.of(
            ANSWER_RECEIVED,
            "COMMUNITY_COMMENT_RECEIVED",
            "COMMUNITY_ANSWER_ACCEPTED",
            "COMMUNITY_CONTENT_MODERATED");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() { };
    private static final Pattern TRIGGER_ROW = Pattern.compile(
            "'(?<trigger>COMMUNITY_[A-Z_]+)',\\s*'[^']+',\\s*'(?<template>TPL_COMMUNITY_[A-Z_]+)',"
                    + "\\s*'ACTIVO',\\s*'IN_APP',\\s*'system',[^,]+,[^,]+,\\s*0,\\s*(?<required>TRUE|FALSE)\\)",
            Pattern.DOTALL);
    private static final Pattern CATEGORY_ROW = Pattern.compile(
            "\\('(?<type>COMMUNITY_[A-Z_]+)', 'COMMUNITY',");

    @Test
    void everyEventHasAValidApprovedTemplateThatRendersWithoutPlaceholders() throws IOException {
        for (String eventType : EVENT_TYPES) {
            assertTemplateRenders(eventType);
        }
    }

    private static void assertTemplateRenders(final String eventType) throws IOException {
        final TemplateSeed seed = template(eventType);
        final TemplateValidationResult validation = new TemplateSyntaxValidator().validate(
                seed.title(), seed.body(), seed.requiredVariables(), seed.fallbackValues());
        assertTrue(validation.isValid(), () -> validation.errors().toString());

        final RenderedNotification rendered = engine(seed.toTemplate()).render(eventType, samplePayload());

        assertTrue(rendered.templateFound());
        assertEquals("TPL_" + eventType, rendered.templateId());
        assertFalse(rendered.title().isBlank());
        assertFalse(rendered.title().contains("{{"), rendered.title());
        assertFalse(rendered.body().contains("{{"), rendered.body());
    }

    @Test
    void answerReceivedShowsThePostTitle() throws IOException {
        final RenderedNotification rendered =
                engine(template(ANSWER_RECEIVED).toTemplate()).render(ANSWER_RECEIVED, samplePayload());

        assertEquals("Alguien respondió tu pregunta «NullPointerException al guardar la entidad». "
                + "La respuesta ya está disponible en la comunidad.", rendered.body());
    }

    @Test
    void answerReceivedFallsBackWhenThePostTitleIsMissing() throws IOException {
        final Map<String, Object> payload = samplePayload();
        payload.remove("post_title");

        final RenderedNotification rendered =
                engine(template(ANSWER_RECEIVED).toTemplate()).render(ANSWER_RECEIVED, payload);

        assertTrue(rendered.body().contains("«sin título»"), rendered.body());
    }

    @Test
    void moderationNoticeNeverShowsActionOrReason() throws IOException {
        final String eventType = "COMMUNITY_CONTENT_MODERATED";
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("recipient_user_id", "3fa85f64-5717-4562-b3fc-2c963f66afa6");
        payload.put("target_type", "POST");
        payload.put("action", "HIDE");
        payload.put("reason", "Lenguaje ofensivo hacia otro alumno");

        final RenderedNotification rendered = engine(template(eventType).toTemplate()).render(eventType, payload);

        assertFalse(rendered.body().contains("HIDE"), rendered.body());
        assertFalse(rendered.body().contains("ofensivo"), rendered.body());
    }

    @Test
    void everyEventHasAMandatoryInAppTriggerPointingAtItsTemplate() throws IOException {
        final Matcher matcher = TRIGGER_ROW.matcher(sql());
        final Map<String, String> templates = new LinkedHashMap<>();
        while (matcher.find()) {
            templates.put(matcher.group("trigger"), matcher.group("template"));
            assertEquals("TRUE", matcher.group("required"), matcher.group("trigger"));
        }

        assertEquals(EVENT_TYPES.size(), templates.size());
        EVENT_TYPES.forEach(type -> assertEquals("TPL_" + type, templates.get(type), type));
    }

    @Test
    void everyEventIsMappedToTheCommunityCategory() throws IOException {
        final String sql = sql();
        assertTrue(sql.contains("('COMMUNITY', 'Comunidad',"));
        final Matcher matcher = CATEGORY_ROW.matcher(sql);
        final List<String> mapped = new ArrayList<>();
        while (matcher.find()) {
            mapped.add(matcher.group("type"));
        }

        assertEquals(EVENT_TYPES, mapped);
    }

    private static Map<String, Object> samplePayload() {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("recipient_user_id", "3fa85f64-5717-4562-b3fc-2c963f66afa6");
        payload.put("cohort_id", "7d2c5e1a-9b3f-4c8d-a1e2-3f4b5c6d7e8f");
        payload.put("post_id", "9b1d7c3e-2222-4a8b-8c1d-000000000010");
        payload.put("post_title", "NullPointerException al guardar la entidad");
        payload.put("answer_id", "a3e4f5b6-3333-4d5e-9f6a-000000000020");
        payload.put("actor_user_id", "c7d8e9f0-4444-4a1b-8c2d-000000000030");
        return payload;
    }

    private static NotificationTemplateEngine engine(final NotificationTemplate template) {
        return new NotificationTemplateEngine(
                eventType -> Optional.of(template).filter(candidate -> candidate.getEventType().equals(eventType)),
                new TemplateVariableSanitizer(),
                new VariableTypeCoercer());
    }

    private static TemplateSeed template(final String eventType) throws IOException {
        final String templateId = "TPL_" + eventType;
        final Pattern pattern = Pattern.compile("\\('" + templateId + "',\\s*1,\\s*'" + eventType
                + "',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'APROBADA'",
                Pattern.DOTALL);
        final Matcher matcher = pattern.matcher(sql());
        if (!matcher.find()) {
            fail("Missing approved template seed " + templateId);
        }
        return new TemplateSeed(
                templateId,
                eventType,
                matcher.group(1),
                matcher.group(2),
                OBJECT_MAPPER.readValue(matcher.group(3), STRING_LIST),
                OBJECT_MAPPER.readValue(matcher.group(4), STRING_MAP),
                variableTypes(matcher.group(5)));
    }

    private static Map<String, VariableType> variableTypes(final String json) throws IOException {
        final Map<String, String> raw = OBJECT_MAPPER.readValue(json, STRING_MAP);
        final Map<String, VariableType> result = new LinkedHashMap<>();
        raw.forEach((key, value) -> result.put(key, VariableType.valueOf(value)));
        return result;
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
                    .updatedAt(Instant.parse("2026-10-17T00:00:00Z"))
                    .build();
        }
    }
}
