package com.utn.socialnotifications.notifications.templates.logging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.notifications.templates.cache.ApprovedTemplateResolver;
import com.utn.socialnotifications.notifications.templates.engine.NotificationTemplateEngine;
import com.utn.socialnotifications.notifications.templates.engine.RenderedNotification;
import com.utn.socialnotifications.notifications.templates.model.NotificationTemplate;
import com.utn.socialnotifications.notifications.templates.model.TemplateStatus;
import com.utn.socialnotifications.notifications.templates.model.VariableType;
import com.utn.socialnotifications.notifications.templates.sanitizer.TemplateVariableSanitizer;
import com.utn.socialnotifications.notifications.templates.validation.VariableTypeCoercer;
import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;

/**
 * Acceptance test suite for G02-T11: Structured logging of discrepancies (BR-01, BR-02).
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class TemplateDiscrepancyIntegrationTest {

    @Mock
    private ApprovedTemplateResolver resolver;

    private ListAppender<ILoggingEvent> listAppender;
    private Logger discrepancyLoggerUnderlying;
    private ObjectMapper objectMapper;
    private NotificationTemplateEngine engine;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        TemplateDiscrepancyLogger discrepancyLogger = new TemplateDiscrepancyLogger(objectMapper);
        TemplateVariableSanitizer sanitizer = new TemplateVariableSanitizer();
        VariableTypeCoercer typeCoercer = new VariableTypeCoercer();

        engine = new NotificationTemplateEngine(resolver, sanitizer, typeCoercer, discrepancyLogger);

        discrepancyLoggerUnderlying = (Logger) LoggerFactory.getLogger(TemplateDiscrepancyLogger.class);
        listAppender = new ListAppender<>();
        listAppender.start();
        discrepancyLoggerUnderlying.addAppender(listAppender);
    }

    @AfterEach
    void tearDown() {
        if (discrepancyLoggerUnderlying != null && listAppender != null) {
            discrepancyLoggerUnderlying.detachAppender(listAppender);
        }
    }

    private NotificationTemplate buildTemplate(
            final String eventType,
            final String title,
            final String body,
            final List<String> required,
            final Map<String, String> fallbacks,
            final Map<String, VariableType> types) {
        return NotificationTemplate.builder()
                .templateId("tmpl_" + eventType.toLowerCase())
                .eventType(eventType)
                .titleTemplate(title)
                .bodyTemplate(body)
                .requiredVariables(required)
                .fallbackValues(fallbacks)
                .variableTypes(types)
                .version(1)
                .status(TemplateStatus.APROBADA)
                .updatedByAdminId("admin-1")
                .updatedAt(Instant.now())
                .build();
    }

    @Test
    @DisplayName("BR-01: Null variable triggers exactly one WARN log with FALLBACK_APLICADO")
    void shouldLogFallbackAppliedWhenVariableIsNull() throws Exception {
        String eventType = "CHALLENGE_CREATED";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Aviso",
                "Hola {{nombre_usuario}}, tenés un desafío en {{curso_nombre}}",
                List.of("curso_nombre"),
                Map.of("nombre_usuario", "Estudiante"),
                Map.of("nombre_usuario", VariableType.STRING, "curso_nombre", VariableType.STRING)
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        Map<String, Object> payload = new HashMap<>();
        payload.put("nombre_usuario", null);
        payload.put("curso_nombre", "Java 21");

        RenderedNotification result = engine.render(eventType, payload);

        assertTrue(result.templateFound());
        assertEquals(1, listAppender.list.size());

        ILoggingEvent log = listAppender.list.get(0);
        assertEquals(Level.WARN, log.getLevel());

        JsonNode json = objectMapper.readTree(log.getFormattedMessage());
        assertEquals("CHALLENGE_CREATED", json.get("event_type").asText());
        assertEquals("tmpl_challenge_created", json.get("template_id").asText());
        assertEquals(1, json.get("version").asInt());
        assertEquals("FALLBACK_APLICADO", json.get("discrepancy_type").asText());
        assertEquals("nombre_usuario", json.get("variable_name").asText());
        assertTrue(json.has("timestamp"));
    }

    @Test
    @DisplayName("BR-01: Variable with fallback appearing in both title and body triggers exactly one log WARN")
    void shouldDeduplicateLoggingWhenVariableAppearsInBothTitleAndBody() throws Exception {
        String eventType = "MULTI_OCCURRENCE_EVENT";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Hola {{nombre_usuario}}",
                "Bienvenido {{nombre_usuario}} al curso",
                Collections.emptyList(),
                Map.of("nombre_usuario", "Usuario"),
                Map.of("nombre_usuario", VariableType.STRING)
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        Map<String, Object> payload = new HashMap<>();
        payload.put("nombre_usuario", null);

        RenderedNotification result = engine.render(eventType, payload);

        assertTrue(result.templateFound());
        assertEquals("Hola Usuario", result.title());
        assertEquals("Bienvenido Usuario al curso", result.body());
        // Must be exactly one WARN log, not duplicated for title and body (BR-01)
        assertEquals(1, listAppender.list.size());
    }

    @Test
    @DisplayName("BR-01: Invalid type triggers exactly one WARN log with TIPO_INVALIDO")
    void shouldLogTipoInvalidoWhenCoercionFails() throws Exception {
        String eventType = "POINTS_AWARDED";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Puntos",
                "Ganaste {{puntos}} puntos",
                Collections.emptyList(),
                Map.of("puntos", "0"),
                Map.of("puntos", VariableType.NUMBER)
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        Map<String, Object> payload = Map.of("puntos", "NO_ES_UN_NUMERO");

        RenderedNotification result = engine.render(eventType, payload);

        assertTrue(result.templateFound());
        assertEquals(1, listAppender.list.size());

        ILoggingEvent log = listAppender.list.get(0);
        assertEquals(Level.WARN, log.getLevel());

        JsonNode json = objectMapper.readTree(log.getFormattedMessage());
        assertEquals("POINTS_AWARDED", json.get("event_type").asText());
        assertEquals("TIPO_INVALIDO", json.get("discrepancy_type").asText());
        assertEquals("puntos", json.get("variable_name").asText());
    }

    @Test
    @DisplayName("BR-01: Surplus field in payload triggers exactly one WARN log with CAMPO_SOBRANTE")
    void shouldLogCampoSobranteForSurplusPayloadFields() throws Exception {
        String eventType = "LESSON_COMPLETED";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Lección completada",
                "Completaste {{leccion}}",
                List.of("leccion"),
                Collections.emptyMap(),
                Map.of("leccion", VariableType.STRING)
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        Map<String, Object> payload = Map.of(
                "leccion", "Introducción a Git",
                "campo_extra_1", "sobrante1",
                "campo_extra_2", "sobrante2"
        );

        RenderedNotification result = engine.render(eventType, payload);

        assertTrue(result.templateFound());
        // Exactly two surplus logs (one per surplus field)
        assertEquals(2, listAppender.list.size());

        JsonNode first = objectMapper.readTree(listAppender.list.get(0).getFormattedMessage());
        assertEquals("CAMPO_SOBRANTE", first.get("discrepancy_type").asText());

        JsonNode second = objectMapper.readTree(listAppender.list.get(1).getFormattedMessage());
        assertEquals("CAMPO_SOBRANTE", second.get("discrepancy_type").asText());
    }

    @Test
    @DisplayName("BR-02: Clean event without discrepancies produces zero warning logs")
    void shouldNotEmitAnyWarnLogForCleanEvent() {
        String eventType = "COURSE_PROGRESS";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Progreso: {{curso}}",
                "Tienes {{avance}}% completado",
                List.of("curso", "avance"),
                Collections.emptyMap(),
                Map.of("curso", VariableType.STRING, "avance", VariableType.NUMBER)
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        Map<String, Object> payload = Map.of(
                "curso", "Microservicios Spring",
                "avance", 85
        );

        RenderedNotification result = engine.render(eventType, payload);

        assertTrue(result.templateFound());
        assertEquals("Progreso: Microservicios Spring", result.title());
        assertEquals("Tienes 85% completado", result.body());
        // BR-02: Zero warning logs emitted
        assertTrue(listAppender.list.isEmpty());
    }
}
