package com.utn.socialnotifications.notifications.templates.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * Maps between the immutable domain model and its JPA row. Collections travel
 * as JSON text so the domain stays free of persistence annotations (G02-T02).
 */
@Component
public class NotificationTemplateMapper {

    /** JSON shape of the required_variables column. */
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    /** JSON shape of the fallback_values column. */
    private static final TypeReference<Map<String, String>> STRING_MAP = new TypeReference<>() {
    };

    /** JSON shape of the variable_types column. */
    private static final TypeReference<Map<String, VariableType>> TYPE_MAP = new TypeReference<>() {
    };

    /** JSON codec (Spring's shared instance). */
    private final ObjectMapper objectMapper;

    /**
     * Creates the mapper.
     *
     * @param mapper JSON codec.
     */
    public NotificationTemplateMapper(final ObjectMapper mapper) {
        this.objectMapper = mapper;
    }

    /**
     * Converts a domain template into a row.
     *
     * @param template domain template.
     * @return JPA entity ready to be saved.
     */
    public NotificationTemplateEntity toEntity(final NotificationTemplate template) {
        return new NotificationTemplateEntity(
                new NotificationTemplateId(template.getTemplateId(), template.getVersion()),
                new NotificationTemplateEntity.Content(
                        template.getEventType(), template.getTitleTemplate(), template.getBodyTemplate()),
                new NotificationTemplateEntity.VariablesJson(
                        toJson(template.getRequiredVariables()),
                        toJson(template.getFallbackValues()),
                        toJson(template.getVariableTypes())),
                template.getStatus(),
                new NotificationTemplateEntity.Audit(template.getUpdatedByAdminId(), template.getUpdatedAt()));
    }

    /**
     * Rebuilds a domain template from a row, re-validating it via the builder.
     *
     * @param entity JPA row.
     * @return domain template.
     */
    public NotificationTemplate toDomain(final NotificationTemplateEntity entity) {
        return NotificationTemplate.builder()
                .templateId(entity.getTemplateId())
                .version(entity.getVersion())
                .eventType(entity.getEventType())
                .titleTemplate(entity.getTitleTemplate())
                .bodyTemplate(entity.getBodyTemplate())
                .requiredVariables(fromJson(entity.getRequiredVariablesJson(), STRING_LIST, List.of()))
                .fallbackValues(fromJson(entity.getFallbackValuesJson(), STRING_MAP, Map.of()))
                .variableTypes(fromJson(entity.getVariableTypesJson(), TYPE_MAP, Map.of()))
                .status(entity.getStatus())
                .updatedByAdminId(entity.getUpdatedByAdminId())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }

    /**
     * Serializes a collection column.
     *
     * @param value list or map to store.
     * @return JSON text.
     */
    private String toJson(final Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unable to serialize template collection column", e);
        }
    }

    /**
     * Deserializes a collection column; null or blank text yields the default.
     * @param json stored text.
     * @param type expected shape.
     * @param defaultValue value for null/blank text.
     * @param <T> collection type.
     * @return parsed collection.
     */
    private <T> T fromJson(final String json, final TypeReference<T> type, final T defaultValue) {
        if (json == null || json.isBlank()) {
            return defaultValue;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unable to deserialize template collection column", e);
        }
    }
}
