package com.utn.socialnotifications.notifications.templates.terms;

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
 * Coverage for the Terms and Conditions notices (issue #223) seeded by V63.
 */
class TermsTemplateSeedTest {

    private static final String MIGRATION = "db/migration/V63__terms_version_notifications.sql";
    private static final List<String> TEMPLATE_KEYS = List.of(
            "TERMS_VERSION_SCHEDULED",
            "TERMS_VERSION_SCHEDULE_CANCELLED",
            "TERMS_VERSION_PUBLISHED",
            "TERMS_VERSION_PUBLISHED_REQUIRES_APPROVAL",
            "TERMS_VERSION_ENFORCEMENT_REACHED");
    private static final List<String> EVENT_TYPES = List.of(
            "TERMS_VERSION_SCHEDULED",
            "TERMS_VERSION_SCHEDULE_CANCELLED",
            "TERMS_VERSION_PUBLISHED",
            "TERMS_VERSION_ENFORCEMENT_REACHED");
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() { };

    @Test
    void everyTemplateIsValidAndRendersWithoutPlaceholders() throws IOException {
        for (String key : TEMPLATE_KEYS) {
            final TemplateSeed seed = seed(key);
            final TemplateValidationResult validation = new TemplateSyntaxValidator().validate(
                    seed.title(), seed.body(), seed.requiredVariables(), seed.fallbackValues());
            assertTrue(validation.isValid(), () -> key + " " + validation.errors());

            final RenderedNotification rendered = render(key, payload());
            assertFalse(rendered.title().contains("{{"), rendered.title());
            assertFalse(rendered.body().contains("{{"), rendered.body());
        }
    }

    @Test
    void scheduledShowsTheEffectiveDate() throws IOException {
        assertEquals("El 16/10/2026 entra en vigencia una nueva versión de los Términos y Condiciones. "
                + "Podés revisarla y aceptarla por adelantado desde tu perfil.",
                render("TERMS_VERSION_SCHEDULED", payload()).body());
    }

    @Test
    void cancellationNamesTheVersion() throws IOException {
        assertEquals("Se canceló el lanzamiento de la versión v2 de los Términos y Condiciones. "
                + "Seguís con la versión vigente.", render("TERMS_VERSION_SCHEDULE_CANCELLED", payload()).body());
    }

    @Test
    void requiresApprovalShowsTheEnforcementDateInArgentinaTime() throws IOException {
        // 2026-11-01T00:00Z is 31/10 21:00 in Argentina, so the notice shows 31/10/2026.
        assertEquals("Hay una nueva versión de los Términos y Condiciones. Tenés que aceptarla antes del "
                + "31/10/2026 para seguir usando la plataforma.",
                render("TERMS_VERSION_PUBLISHED_REQUIRES_APPROVAL", payload()).body());
    }

    @Test
    void missingDatesFallBackToNeutralPhrases() throws IOException {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("version_code", "v2");

        assertTrue(render("TERMS_VERSION_SCHEDULED", payload).body().startsWith("El día anunciado entra"));
        assertTrue(render("TERMS_VERSION_PUBLISHED_REQUIRES_APPROVAL", payload).body()
                .contains("antes del plazo indicado en tu perfil"));
    }

    @Test
    void everyEventHasAMandatoryInAppTriggerAndIsShownUnderAccount() throws IOException {
        final String sql = sql();
        for (String eventType : EVENT_TYPES) {
            final Matcher matcher = Pattern.compile(
                    "'" + eventType + "',\\s*'[^']+',\\s*'(?<template>[A-Z_]+)',\\s*'ACTIVO',\\s*'IN_APP',"
                            + "\\s*'system',[^,]+,[^,]+,\\s*0,\\s*TRUE\\)",
                    Pattern.DOTALL).matcher(sql);
            assertTrue(matcher.find(), "Missing mandatory IN_APP trigger for " + eventType);
            assertEquals("TPL_" + eventType, matcher.group("template"));
            assertTrue(sql.contains("('" + eventType + "', 'ACCOUNT',"), eventType);
        }
    }

    private static Map<String, Object> payload() {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("version_code", "v2");
        payload.put("effective_from", "2026-10-16T09:00:00.000Z");
        payload.put("enforcement_date", "2026-11-01T00:00:00.000Z");
        payload.put("requires_approval", true);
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
