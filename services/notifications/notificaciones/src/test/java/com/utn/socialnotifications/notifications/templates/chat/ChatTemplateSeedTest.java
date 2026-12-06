package com.utn.socialnotifications.notifications.templates.chat;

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
 * T07 acceptance coverage for the chat templates seeded by V30.
 */
class ChatTemplateSeedTest {

    private static final String MIGRATION = "db/migration/V30__chat_notification_templates.sql";
    private static final String CHAT_MESSAGE_SENT = "CHAT_MESSAGE_SENT";
    private static final String CHAT_UNREAD_MESSAGES = "CHAT_UNREAD_MESSAGES";
    private static final String TPL_CHAT_MESSAGE_SENT = "TPL_CHAT_MESSAGE_SENT";
    private static final String TPL_CHAT_UNREAD_MESSAGES = "TPL_CHAT_UNREAD_MESSAGES";
    private static final String MESSAGE_TEXT = "Hola grupo, alguien pudo resolver el ejercicio 3?";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() { };
    private static final Pattern TRIGGER_ROW = Pattern.compile(
            "'(?<trigger>CHAT_[A-Z_]+)',\\s*'[^']+',\\s*'(?<template>TPL_CHAT_[A-Z_]+)',"
                    + "\\s*'ACTIVO',\\s*'IN_APP'",
            Pattern.DOTALL);

    @Test
    void migrationUsesTheReservedVersion() throws IOException {
        assertTrue(new ClassPathResource(MIGRATION).exists());
        assertTrue(sql().contains("INSERT INTO notification_templates"));
        assertTrue(sql().contains("INSERT INTO notification_trigger_catalog"));
    }

    @Test
    void seededTemplatesAreValidSnakeCaseTemplates() throws IOException {
        assertValid(template(TPL_CHAT_MESSAGE_SENT, CHAT_MESSAGE_SENT));
        assertValid(template(TPL_CHAT_UNREAD_MESSAGES, CHAT_UNREAD_MESSAGES));
    }

    @Test
    void chatMessageTemplateRendersWithoutLeakingTheMessageBody() throws IOException {
        final NotificationTemplate template = template(TPL_CHAT_MESSAGE_SENT, CHAT_MESSAGE_SENT).toTemplate();
        final RenderedNotification rendered = engine(template).render(CHAT_MESSAGE_SENT, Map.of(
                "message_id", "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
                "room_id", "e280802e-744e-4f05-8025-a136bfbca909",
                "author_id", "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                "recipient_id", "c7f0d0ec-25f1-4a1e-8b7d-9b94e2f2c6d4",
                "body", MESSAGE_TEXT,
                "sent_at", "2026-09-27T14:10:00Z",
                "status", "APPROVED",
                "notification_type", CHAT_MESSAGE_SENT));

        assertTrue(rendered.templateFound());
        assertEquals(TPL_CHAT_MESSAGE_SENT, rendered.templateId());
        assertNoUnresolvedPlaceholder(rendered);
        assertFalse(rendered.title().contains(MESSAGE_TEXT));
        assertFalse(rendered.body().contains(MESSAGE_TEXT));
    }

    @Test
    void unreadTemplateUsesOneTemplateForOneAndManyMessages() throws IOException {
        final NotificationTemplate template = template(TPL_CHAT_UNREAD_MESSAGES, CHAT_UNREAD_MESSAGES).toTemplate();
        final RenderedNotification one = engine(template).render(CHAT_UNREAD_MESSAGES, unreadPayload(1));
        final RenderedNotification many = engine(template).render(CHAT_UNREAD_MESSAGES, unreadPayload(3));

        assertTrue(one.templateFound());
        assertTrue(many.templateFound());
        assertEquals(TPL_CHAT_UNREAD_MESSAGES, one.templateId());
        assertEquals(one.templateId(), many.templateId());
        assertNoUnresolvedPlaceholder(one);
        assertNoUnresolvedPlaceholder(many);
        assertTrue(one.title().contains("(1)"));
        assertTrue(many.title().contains("(3)"));
        assertFalse(one.title().equals(many.title()));
    }

    @Test
    void bothTriggersAreRegisteredInTheCatalog() throws IOException {
        final Map<String, String> triggers = triggerTemplates();

        assertEquals(TPL_CHAT_MESSAGE_SENT, triggers.get(CHAT_MESSAGE_SENT));
        assertEquals(TPL_CHAT_UNREAD_MESSAGES, triggers.get(CHAT_UNREAD_MESSAGES));
    }

    private static void assertValid(final TemplateSeed seed) {
        final TemplateValidationResult result = new TemplateSyntaxValidator().validate(
                seed.title(), seed.body(), seed.requiredVariables(), seed.fallbackValues());

        assertTrue(result.isValid(), () -> result.errors().toString());
    }

    private static void assertNoUnresolvedPlaceholder(final RenderedNotification rendered) {
        assertFalse(rendered.title().contains("{{"), rendered.title());
        assertFalse(rendered.body().contains("{{"), rendered.body());
    }

    private static Map<String, Object> unreadPayload(final int count) {
        return Map.of(
                "recipient_id", "c7f0d0ec-25f1-4a1e-8b7d-9b94e2f2c6d4",
                "channel_id", "e280802e-744e-4f05-8025-a136bfbca909",
                "channel_type", "GROUP",
                "sender_id", "3fa85f64-5717-4562-b3fc-2c963f66afa6",
                "unread_count", count,
                "window_started_at", "2026-10-03T13:55:00Z");
    }

    private static NotificationTemplateEngine engine(final NotificationTemplate template) {
        return new NotificationTemplateEngine(
                eventType -> Optional.of(template).filter(candidate -> candidate.getEventType().equals(eventType)),
                new TemplateVariableSanitizer(),
                new VariableTypeCoercer());
    }

    private static TemplateSeed template(final String templateId, final String eventType) throws IOException {
        final Pattern pattern = Pattern.compile("\\('" + templateId + "',\\s*1,\\s*'" + eventType
                + "',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',",
                Pattern.DOTALL);
        final Matcher matcher = pattern.matcher(sql());
        if (!matcher.find()) {
            fail("Missing template seed " + templateId);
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

    private static Map<String, String> triggerTemplates() throws IOException {
        final Matcher matcher = TRIGGER_ROW.matcher(sql());
        final Map<String, String> result = new LinkedHashMap<>();
        while (matcher.find()) {
            result.put(matcher.group("trigger"), matcher.group("template"));
        }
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
                    .updatedAt(Instant.parse("2026-10-06T00:00:00Z"))
                    .build();
        }
    }
}
