package com.utn.socialnotifications.notifications.templates.practical;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import com.utn.socialnotifications.notifications.templates.sanitizer.TemplateVariableSanitizer;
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
 * Coverage for the PRACTICAL_RETEST_FINISHED template seeded by V144.
 */
class PracticalRetestTemplateSeedTest {

    private static final String MIGRATION = "db/migration/V144__practical_retest_finished_notification.sql";
    private static final String TYPE = "PRACTICAL_RETEST_FINISHED";
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() { };

    @Test
    void rendersTheCountsAndFallsBackToElDesafio() throws IOException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("rising", 3);
        payload.put("falling", 2);
        RenderedNotification rendered = render(payload);

        assertEquals("Recorrección terminada", rendered.title());
        assertEquals("La recorrección de el desafío terminó: 3 suben, 2 bajan. Revisala y confirmá.",
                rendered.body());
    }

    @Test
    void usesTheChallengeNameWhenThePayloadHasIt() throws IOException {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("challenge", "Pilas");
        payload.put("rising", 0);
        payload.put("falling", 4);

        assertEquals("La recorrección de Pilas terminó: 0 suben, 4 bajan. Revisala y confirmá.",
                render(payload).body());
    }

    @Test
    void hasAMandatoryInAppTriggerAndTheChallengesCategory() throws IOException {
        String sql = sql();
        Matcher matcher = Pattern.compile("'" + TYPE + "',\\s*'[^']+',\\s*'(?<template>[A-Z_]+)',\\s*'ACTIVO',"
                + "\\s*'IN_APP',\\s*'system',[^,]+,[^,]+,\\s*0,\\s*TRUE\\)", Pattern.DOTALL).matcher(sql);
        assertTrue(matcher.find());
        assertEquals("TPL_" + TYPE, matcher.group("template"));
        assertTrue(sql.contains("('" + TYPE + "', 'CHALLENGES',"));
    }

    private static RenderedNotification render(final Map<String, Object> payload) throws IOException {
        NotificationTemplate template = template();
        RenderedNotification rendered = new NotificationTemplateEngine(
                type -> Optional.of(template).filter(t -> t.getEventType().equals(type)),
                new TemplateVariableSanitizer(), new VariableTypeCoercer()).render(TYPE, payload);
        assertTrue(rendered.templateFound());
        assertEquals("TPL_" + TYPE, rendered.templateId());
        return rendered;
    }

    private static NotificationTemplate template() throws IOException {
        Matcher matcher = Pattern.compile("\\('TPL_" + TYPE + "',\\s*1,\\s*'" + TYPE
                + "',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'APROBADA'",
                Pattern.DOTALL).matcher(sql());
        assertTrue(matcher.find(), "Missing approved template seed");
        Map<String, VariableType> types = new LinkedHashMap<>();
        MAPPER.readValue(matcher.group(5), STRING_MAP)
                .forEach((key, value) -> types.put(key, VariableType.valueOf(value)));
        return NotificationTemplate.builder()
                .templateId("TPL_" + TYPE)
                .eventType(TYPE)
                .titleTemplate(matcher.group(1))
                .bodyTemplate(matcher.group(2))
                .requiredVariables(MAPPER.readValue(matcher.group(3), STRING_LIST))
                .fallbackValues(MAPPER.readValue(matcher.group(4), STRING_MAP))
                .variableTypes(types)
                .version(1)
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("system")
                .updatedAt(Instant.parse("2026-11-22T00:00:00Z"))
                .build();
    }

    private static String sql() throws IOException {
        return new ClassPathResource(MIGRATION).getContentAsString(StandardCharsets.UTF_8);
    }
}
