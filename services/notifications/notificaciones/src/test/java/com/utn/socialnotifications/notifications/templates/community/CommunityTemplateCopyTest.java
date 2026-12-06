package com.utn.socialnotifications.notifications.templates.community;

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

/** Copy of the community templates rewritten by V134 (issue #377), rendered through the real engine. */
class CommunityTemplateCopyTest {

    private static final String MIGRATION = "db/migration/V134__fix_community_template_copy.sql";
    private static final String MODERATED = "COMMUNITY_CONTENT_MODERATED";
    private static final String PENDING = "COMMUNITY_REPORTS_PENDING_REMINDER";
    private static final String ASSIGNMENT = "COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED";
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().findAndRegisterModules();
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() { };

    @Test
    void hidingContentWithoutTitleDoesNotMentionAMissingTitle() throws IOException {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", "HIDE");
        payload.put("action_label", "Ocultamos tu contenido");
        payload.put("reason", "Contenido ofensivo");

        final RenderedNotification rendered = render(MODERATED, 3, payload);

        assertEquals("Ocultamos tu contenido. Motivo: Contenido ofensivo.", rendered.body());
    }

    @Test
    void moderationWithoutReasonDoesNotReadTheFallbackAsTheReason() throws IOException {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action_label", "Ocultamos tu contenido");

        final RenderedNotification rendered = render(MODERATED, 3, payload);

        assertEquals("Ocultamos tu contenido. Motivo: no especificado.", rendered.body());
    }

    @Test
    void oneMissingReportReadsWell() throws IOException {
        final RenderedNotification rendered = render(PENDING, 2, Map.of("pending_count", 1));

        assertEquals("Hay reportes pendientes de revisión en esta comunidad (1).", rendered.body());
    }

    @Test
    void assignmentExpiryIsShownAsACalendarDate() throws IOException {
        final Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action_label", "Te designamos como moderador");
        payload.put("expires_at", "2026-11-05T12:00:00Z");

        final RenderedNotification rendered = render(ASSIGNMENT, 2, payload);

        assertEquals("Te designamos como moderador en esta comunidad. Vencimiento de la designación: 05/11/2026.",
                rendered.body());
    }

    @Test
    void assignmentWithoutExpiryKeepsItsFallback() throws IOException {
        final RenderedNotification rendered = render(ASSIGNMENT, 2,
                Map.of("action_label", "Te designamos como moderador"));

        assertEquals("Te designamos como moderador en esta comunidad. Vencimiento de la designación: "
                + "sin vencimiento.", rendered.body());
    }

    @Test
    void previousApprovedVersionsAreDeprecated() throws IOException {
        final Matcher matcher = Pattern.compile(
                "UPDATE notification_templates SET status = 'DEPRECADA'.*?WHERE event_type IN \\(([^)]*)\\)"
                        + "\\s*AND status = 'APROBADA'", Pattern.DOTALL).matcher(sql());

        assertTrue(matcher.find(), "Missing deprecation of the previous versions");
        for (String eventType : List.of(MODERATED, PENDING, ASSIGNMENT)) {
            assertTrue(matcher.group(1).contains("'" + eventType + "'"), eventType);
        }
    }

    private static RenderedNotification render(final String eventType, final int version,
                                               final Map<String, Object> payload) throws IOException {
        final NotificationTemplate template = template(eventType, version);
        final TemplateValidationResult validation = new TemplateSyntaxValidator().validate(
                template.getTitleTemplate(), template.getBodyTemplate(),
                template.getRequiredVariables(), template.getFallbackValues());
        assertTrue(validation.isValid(), () -> validation.errors().toString());
        final RenderedNotification rendered = new NotificationTemplateEngine(
                type -> Optional.of(template).filter(candidate -> candidate.getEventType().equals(type)),
                new TemplateVariableSanitizer(),
                new VariableTypeCoercer()).render(eventType, payload);
        assertTrue(rendered.templateFound(), eventType);
        return rendered;
    }

    private static NotificationTemplate template(final String eventType, final int version) throws IOException {
        final String templateId = "TPL_" + eventType;
        final Matcher matcher = Pattern.compile("\\('" + templateId + "',\\s*" + version + ",\\s*'" + eventType
                + "',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'([^']*)',\\s*'APROBADA'",
                Pattern.DOTALL).matcher(sql());
        if (!matcher.find()) {
            fail("Missing approved template " + templateId + " version " + version);
        }
        final Map<String, VariableType> types = new LinkedHashMap<>();
        OBJECT_MAPPER.readValue(matcher.group(5), STRING_MAP)
                .forEach((name, type) -> types.put(name, VariableType.valueOf(type)));
        return NotificationTemplate.builder()
                .templateId(templateId)
                .eventType(eventType)
                .titleTemplate(matcher.group(1))
                .bodyTemplate(matcher.group(2))
                .requiredVariables(OBJECT_MAPPER.readValue(matcher.group(3), STRING_LIST))
                .fallbackValues(OBJECT_MAPPER.readValue(matcher.group(4), STRING_MAP))
                .variableTypes(types)
                .version(version)
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("system")
                .updatedAt(Instant.parse("2026-11-03T00:00:00Z"))
                .build();
    }

    private static String sql() throws IOException {
        return new ClassPathResource(MIGRATION).getContentAsString(StandardCharsets.UTF_8);
    }
}
