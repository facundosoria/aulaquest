package com.utn.socialnotifications.notifications.templates.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

class TemplateDiscrepancyLoggerTest {

    private ListAppender<ILoggingEvent> listAppender;
    private Logger logger;
    private TemplateDiscrepancyLogger discrepancyLogger;
    private ObjectMapper objectMapper;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        discrepancyLogger = new TemplateDiscrepancyLogger(objectMapper);

        logger = (Logger) LoggerFactory.getLogger(TemplateDiscrepancyLogger.class);
        listAppender = new ListAppender<>();
        listAppender.start();
        logger.addAppender(listAppender);
    }

    @AfterEach
    void tearDown() {
        if (logger != null && listAppender != null) {
            logger.detachAppender(listAppender);
        }
    }

    @Test
    @DisplayName("Should emit structured JSON log with level WARN and all required fields")
    void shouldEmitStructuredWarnLog() throws Exception {
        discrepancyLogger.logDiscrepancy(
                "CURSO_CREADO",
                "tmpl_curso_creado",
                2,
                TemplateDiscrepancyType.FALLBACK_APLICADO,
                "nombre_tutor"
        );

        assertEquals(1, listAppender.list.size());
        ILoggingEvent logEvent = listAppender.list.get(0);
        assertEquals(Level.WARN, logEvent.getLevel());

        JsonNode json = objectMapper.readTree(logEvent.getFormattedMessage());
        assertEquals("CURSO_CREADO", json.get("event_type").asText());
        assertEquals("tmpl_curso_creado", json.get("template_id").asText());
        assertEquals(2, json.get("version").asInt());
        assertEquals("FALLBACK_APLICADO", json.get("discrepancy_type").asText());
        assertEquals("nombre_tutor", json.get("variable_name").asText());
        assertTrue(json.has("timestamp"));
    }

    @Test
    @DisplayName("Should support TIPO_INVALIDO and CAMPO_SOBRANTE discrepancy types")
    void shouldSupportOtherDiscrepancyTypes() throws Exception {
        discrepancyLogger.logDiscrepancy(
                "DESAFIO_COMPLETO",
                "tmpl_desafio",
                1,
                TemplateDiscrepancyType.TIPO_INVALIDO,
                "puntaje"
        );

        discrepancyLogger.logDiscrepancy(
                "DESAFIO_COMPLETO",
                "tmpl_desafio",
                1,
                TemplateDiscrepancyType.CAMPO_SOBRANTE,
                "extra_field"
        );

        assertEquals(2, listAppender.list.size());

        JsonNode first = objectMapper.readTree(listAppender.list.get(0).getFormattedMessage());
        assertEquals("TIPO_INVALIDO", first.get("discrepancy_type").asText());
        assertEquals("puntaje", first.get("variable_name").asText());

        JsonNode second = objectMapper.readTree(listAppender.list.get(1).getFormattedMessage());
        assertEquals("CAMPO_SOBRANTE", second.get("discrepancy_type").asText());
        assertEquals("extra_field", second.get("variable_name").asText());
    }
}
