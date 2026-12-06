package com.utn.socialnotifications.notifications.templates.community;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.utn.socialnotifications.notifications.templates.cache.ApprovedTemplateResolver;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import com.utn.socialnotifications.notifications.templates.sanitizer.TemplateVariableSanitizer;
import com.utn.socialnotifications.notifications.templates.validation.TemplateSyntaxValidator;
import com.utn.socialnotifications.notifications.templates.validation.TemplateValidationResult;
import com.utn.socialnotifications.notifications.templates.validation.VariableTypeCoercer;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CommunityReportCreatedTemplateTest {

    private static final String EVENT_TYPE = "COMMUNITY_REPORT_CREATED";
    private static final String TEMPLATE_ID = "TPL_COMMUNITY_REPORT_CREATED";
    private static final String TITLE = "Nuevo reporte de contenido";
    private static final String BODY =
            "Se ha reportado un contenido de tipo {{target_type}} por el siguiente motivo: {{reason}}. Revisalo en: {{target_url}}";
    private static final List<String> REQUIRED = List.of();
    private static final Map<String, String> FALLBACKS = Map.of(
            "target_type", "contenido",
            "reason", "sin motivo especificado",
            "target_url", "/community");
    private static final Map<String, VariableType> TYPES = Map.of(
            "target_type", VariableType.STRING,
            "reason", VariableType.STRING,
            "target_url", VariableType.STRING);

    private final NotificationTemplate template = NotificationTemplate.builder()
            .templateId(TEMPLATE_ID)
            .version(1)
            .eventType(EVENT_TYPE)
            .titleTemplate(TITLE)
            .bodyTemplate(BODY)
            .requiredVariables(REQUIRED)
            .fallbackValues(FALLBACKS)
            .variableTypes(TYPES)
            .status(TemplateStatus.APROBADA)
            .updatedByAdminId("system")
            .updatedAt(Instant.now())
            .build();

    private final NotificationTemplateEngine engine = new NotificationTemplateEngine(
            new ApprovedTemplateResolver() {
                @Override
                public Optional<NotificationTemplate> findApproved(final String eventType) {
                    return EVENT_TYPE.equals(eventType) ? Optional.of(template) : Optional.empty();
                }
            },
            new TemplateVariableSanitizer(),
            new VariableTypeCoercer());

    @Test
    void templateSyntaxIsValidAccordingToValidator() {
        TemplateValidationResult result = new TemplateSyntaxValidator().validate(TITLE, BODY, REQUIRED, FALLBACKS);

        assertTrue(result.isValid(), () -> result.errors().toString());
        assertEquals(3, result.referencedVariables().size());
        assertTrue(result.referencedVariables().contains("target_type"));
        assertTrue(result.referencedVariables().contains("reason"));
        assertTrue(result.referencedVariables().contains("target_url"));
    }

    @Test
    void rendersVariablesWhenSuppliedInPayload() {
        Map<String, Object> payload = Map.of(
                "target_type", "POST",
                "reason", "Spam detectado",
                "target_url", "/courses/1/community/posts/42");

        RenderedNotification rendered = engine.render(EVENT_TYPE, payload);

        assertTrue(rendered.templateFound());
        assertEquals(TEMPLATE_ID, rendered.templateId());
        assertEquals(TITLE, rendered.title());
        assertEquals("Se ha reportado un contenido de tipo POST por el siguiente motivo: Spam detectado. Revisalo en: /courses/1/community/posts/42",
                rendered.body());
        assertFalse(rendered.body().contains("{{"));
    }

    @Test
    void usesFallbackValuesWhenPayloadIsEmptyOrVariablesMissing() {
        RenderedNotification rendered = engine.render(EVENT_TYPE, Collections.emptyMap());

        assertTrue(rendered.templateFound());
        assertEquals(TITLE, rendered.title());
        assertEquals("Se ha reportado un contenido de tipo contenido por el siguiente motivo: sin motivo especificado. Revisalo en: /community",
                rendered.body());
        assertFalse(rendered.body().contains("{{"));
    }
}
