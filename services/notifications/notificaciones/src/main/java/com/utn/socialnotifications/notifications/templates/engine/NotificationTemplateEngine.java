package com.utn.socialnotifications.notifications.templates.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.templates.cache.ApprovedTemplateResolver;
import com.utn.socialnotifications.notifications.templates.logging.TemplateDiscrepancyLogger;
import com.utn.socialnotifications.notifications.templates.logging.TemplateDiscrepancyType;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import com.utn.socialnotifications.notifications.templates.sanitizer.TemplateVariableSanitizer;
import com.utn.socialnotifications.notifications.templates.validation.VariableTypeCoercer;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Resolution and rendering engine for notification templates (G02-T04, G02-T11).
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public final class NotificationTemplateEngine {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationTemplateEngine.class);

    /** Canonical placeholder pattern matching {{variable_name}}. */
    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\{\\{([a-zA-Z0-9_]+)\\}\\}");

    /** Extra buffer capacity for StringBuilder expansion. */
    private static final int BUFFER_EXTRA_CAPACITY = 32;

    /** Approved-template resolver, backed by the cache (G02-T10). */
    private final ApprovedTemplateResolver templateResolver;

    /** Variable sanitizer against XSS and malicious characters. */
    private final TemplateVariableSanitizer sanitizer;

    /** Coercer and validator for variable types. */
    private final VariableTypeCoercer typeCoercer;

    /** Structured discrepancy logger (G02-T11). */
    private final TemplateDiscrepancyLogger discrepancyLogger;

    /**
     * Creates a new instance of the engine with injected discrepancy logger.
     *
     * @param resolver approved-template resolver, backed by the cache.
     * @param variableSanitizer variable sanitizer.
     * @param coercer variable type coercer.
     * @param logger structured discrepancy logger.
     */
    @Autowired
    public NotificationTemplateEngine(
            final ApprovedTemplateResolver resolver,
            final TemplateVariableSanitizer variableSanitizer,
            final VariableTypeCoercer coercer,
            final TemplateDiscrepancyLogger logger) {
        this.templateResolver = Objects.requireNonNull(resolver, "resolver must not be null");
        this.sanitizer = Objects.requireNonNull(variableSanitizer, "variableSanitizer must not be null");
        this.typeCoercer = Objects.requireNonNull(coercer, "coercer must not be null");
        this.discrepancyLogger = Objects.requireNonNull(logger, "logger must not be null");
    }

    /**
     * Creates a new instance of the engine with default discrepancy logger.
     *
     * @param resolver approved-template resolver, backed by the cache.
     * @param variableSanitizer variable sanitizer.
     * @param coercer variable type coercer.
     */
    public NotificationTemplateEngine(
            final ApprovedTemplateResolver resolver,
            final TemplateVariableSanitizer variableSanitizer,
            final VariableTypeCoercer coercer) {
        this(resolver, variableSanitizer, coercer,
                new TemplateDiscrepancyLogger(new ObjectMapper().findAndRegisterModules()));
    }

    /**
     * Resolves the approved template and renders title and body.
     *
     * @param eventType event type identifier.
     * @param payload event variables map.
     * @return rendered notification result.
     */
    public RenderedNotification render(final String eventType, final Map<String, Object> payload) {
        if (eventType == null || eventType.isBlank()) {
            return RenderedNotification.notFound(eventType);
        }

        // BR-01: Key lookup, never a code branch per event type
        Optional<NotificationTemplate> templateOpt = templateResolver.findApproved(eventType);
        if (templateOpt.isEmpty()) {
            LOGGER.info("No approved template found for eventType '{}'", eventType);
            return RenderedNotification.notFound(eventType);
        }

        NotificationTemplate template = templateOpt.get();
        if (template.getStatus() != TemplateStatus.APROBADA) {
            LOGGER.warn("Template '{}' for eventType '{}' is in status '{}', not APROBADA",
                    template.getTemplateId(), eventType, template.getStatus());
            return RenderedNotification.notFound(eventType);
        }

        Map<String, Object> safePayload = payload != null ? payload : Collections.emptyMap();

        // BR-03 / G02-T11: Surplus fields are ignored, emit CAMPO_SOBRANTE warning log
        detectSurplusFields(template, safePayload, eventType);

        // Deduplication per render pass ensures each discrepancy emits exactly one log (BR-01)
        Map<String, String> resolvedVariables = new HashMap<>();

        // Substitute placeholders in title and body
        String renderedTitle = substitutePlaceholders(
                template.getTitleTemplate(), template, safePayload, eventType, resolvedVariables);
        String renderedBody = substitutePlaceholders(
                template.getBodyTemplate(), template, safePayload, eventType, resolvedVariables);

        return RenderedNotification.success(
                eventType,
                template.getTemplateId(),
                template.getVersion(),
                renderedTitle,
                renderedBody);
    }

    /**
     * Substitutes all placeholders present in a template string.
     *
     * @param templateText raw template text with placeholders.
     * @param template domain template metadata.
     * @param payload event variables.
     * @param eventType event type name.
     * @param resolvedVariables cache of resolved variables for this render pass.
     * @return text with substituted and sanitized values.
     */
    private String substitutePlaceholders(
            final String templateText,
            final NotificationTemplate template,
            final Map<String, Object> payload,
            final String eventType,
            final Map<String, String> resolvedVariables) {
        if (templateText == null || templateText.isEmpty()) {
            return "";
        }

        Matcher matcher = PLACEHOLDER_PATTERN.matcher(templateText);
        StringBuilder result = new StringBuilder(templateText.length() + BUFFER_EXTRA_CAPACITY);

        while (matcher.find()) {
            String varName = matcher.group(1);
            String replacement = resolvedVariables.computeIfAbsent(varName,
                    k -> resolveVariableValue(k, template, payload, eventType));
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(result);

        return result.toString();
    }

    /**
     * Resolves the string value for a single variable placeholder and logs discrepancies.
     *
     * @param varName variable name in snake_case.
     * @param template domain template metadata.
     * @param payload event variables.
     * @param eventType event type name.
     * @return sanitized value to substitute.
     */
    private String resolveVariableValue(
            final String varName,
            final NotificationTemplate template,
            final Map<String, Object> payload,
            final String eventType) {
        Object rawValue = payload.get(varName);

        VariableType declaredType = template.getVariableTypes()
                .getOrDefault(varName, VariableType.STRING);

        Optional<String> coercedValue = Optional.empty();
        if (rawValue != null) {
            coercedValue = typeCoercer.coerce(rawValue, declaredType);
        }

        // BR-04: Sanitization before insertion into final text (clean, valid variable)
        if (coercedValue.isPresent()) {
            return sanitizer.sanitize(coercedValue.get());
        }

        String fallback = template.getFallbackValues().get(varName);

        // Discrepancy detected: either TIPO_INVALIDO or FALLBACK_APLICADO (G02-T11, BR-01)
        if (rawValue != null) {
            discrepancyLogger.logDiscrepancy(
                    eventType,
                    template.getTemplateId(),
                    template.getVersion(),
                    TemplateDiscrepancyType.TIPO_INVALIDO,
                    varName);
        } else if (fallback != null) {
            discrepancyLogger.logDiscrepancy(
                    eventType,
                    template.getTemplateId(),
                    template.getVersion(),
                    TemplateDiscrepancyType.FALLBACK_APLICADO,
                    varName);
        } else {
            LOGGER.warn("Variable '{}' in event '{}' is missing or null without fallback configured",
                    varName, eventType);
        }

        // Apply fallback when variable is missing, null, or has invalid type
        if (fallback != null) {
            return sanitizer.sanitize(fallback);
        }

        return "";
    }

    /**
     * Detects and logs warning if payload contains variables not declared in the template.
     *
     * @param template domain template metadata.
     * @param payload event variables.
     * @param eventType event type name.
     */
    private void detectSurplusFields(
            final NotificationTemplate template,
            final Map<String, Object> payload,
            final String eventType) {
        if (payload.isEmpty()) {
            return;
        }

        Set<String> declaredVariables = new LinkedHashSet<>(template.getRequiredVariables());
        declaredVariables.addAll(template.getFallbackValues().keySet());
        declaredVariables.addAll(template.getVariableTypes().keySet());

        for (String key : payload.keySet()) {
            if (!declaredVariables.contains(key)) {
                discrepancyLogger.logDiscrepancy(
                        eventType,
                        template.getTemplateId(),
                        template.getVersion(),
                        TemplateDiscrepancyType.CAMPO_SOBRANTE,
                        key);
            }
        }
    }
}
