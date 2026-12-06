package com.utn.socialnotifications.notifications.templates.logging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Service that serializes and emits structured JSON logs of level WARN
 * whenever a template discrepancy is detected (G02-T11, BR-01).
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class TemplateDiscrepancyLogger {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(TemplateDiscrepancyLogger.class);

    /** Jackson object mapper. */
    private final ObjectMapper objectMapper;

    /**
     * Creates the discrepancy logger.
     *
     * @param mapper Jackson object mapper.
     */
    public TemplateDiscrepancyLogger(final ObjectMapper mapper) {
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    /**
     * Emits a structured JSON log of level WARN for a detected discrepancy (BR-01).
     *
     * @param eventType event type identifier.
     * @param templateId template identifier.
     * @param version template version.
     * @param discrepancyType discrepancy category.
     * @param variableName name of the affected variable.
     */
    public void logDiscrepancy(
            final String eventType,
            final String templateId,
            final int version,
            final TemplateDiscrepancyType discrepancyType,
            final String variableName) {
        TemplateDiscrepancyLog logEntry = new TemplateDiscrepancyLog(
                eventType,
                templateId,
                version,
                discrepancyType,
                variableName,
                Instant.now()
        );

        try {
            String json = objectMapper.writeValueAsString(logEntry);
            LOGGER.warn("{}", json);
        } catch (JsonProcessingException e) {
            LOGGER.warn("Fallback discrepancy logging failed to serialize: eventType={}, templateId={}, type={}, variable={}",
                    eventType, templateId, discrepancyType, variableName, e);
        }
    }
}
