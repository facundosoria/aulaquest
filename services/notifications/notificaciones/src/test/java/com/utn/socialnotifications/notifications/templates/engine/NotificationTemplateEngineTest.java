package com.utn.socialnotifications.notifications.templates.engine;

import com.utn.socialnotifications.notifications.templates.cache.ApprovedTemplateResolver;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationTemplateEngineTest {

    @Mock
    private ApprovedTemplateResolver resolver;

    private TemplateVariableSanitizer sanitizer;
    private VariableTypeCoercer coercer;
    private NotificationTemplateEngine engine;

    @BeforeEach
    void setUp() {
        sanitizer = org.mockito.Mockito.spy(new TemplateVariableSanitizer());
        coercer = new VariableTypeCoercer();
        engine = new NotificationTemplateEngine(resolver, sanitizer, coercer);
    }

    private NotificationTemplate buildTemplate(
            final String eventType,
            final String title,
            final String body,
            final List<String> required,
            final Map<String, String> fallbacks,
            final Map<String, VariableType> types,
            final TemplateStatus status) {
        return NotificationTemplate.builder()
                .templateId("tmpl_" + eventType.toLowerCase())
                .eventType(eventType)
                .titleTemplate(title)
                .bodyTemplate(body)
                .requiredVariables(required)
                .fallbackValues(fallbacks)
                .variableTypes(types)
                .version(1)
                .status(status)
                .updatedByAdminId("admin_user")
                .updatedAt(Instant.now())
                .build();
    }

    @Test
    @DisplayName("Escenario 1 BDD: Sustitución por valor de contingencia ante variable nula en el payload")
    void shouldApplyFallbackWhenVariableIsNull() {
        String eventType = "CHALLENGE_CREATED";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Aviso de desafío",
                "Hola {{nombre_usuario}}, tenés un nuevo desafío en {{curso_nombre}}",
                List.of("curso_nombre"),
                Map.of("nombre_usuario", "Estudiante"),
                Map.of("nombre_usuario", VariableType.STRING, "curso_nombre", VariableType.STRING),
                TemplateStatus.APROBADA
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        Map<String, Object> payload = new HashMap<>();
        payload.put("nombre_usuario", null);
        payload.put("curso_nombre", "Algoritmos");

        RenderedNotification result = engine.render(eventType, payload);

        assertTrue(result.templateFound());
        assertEquals("Aviso de desafío", result.title());
        assertEquals("Hola Estudiante, tenés un nuevo desafío en Algoritmos", result.body());
    }

    @Test
    @DisplayName("US G02 CA2: Sustitución por fallback ante variable obligatoria (required + fallback) nula")
    void shouldApplyFallbackWhenRequiredVariableIsNull() {
        String eventType = "CHALLENGE_CREATED_REQUIRED_FALLBACK";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Aviso de desafío",
                "Hola {{nombre_usuario}}, tenés un nuevo desafío en {{curso_nombre}}",
                List.of("nombre_usuario", "curso_nombre"),
                Map.of("nombre_usuario", "Estudiante"),
                Map.of("nombre_usuario", VariableType.STRING, "curso_nombre", VariableType.STRING),
                TemplateStatus.APROBADA
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        Map<String, Object> payload = new HashMap<>();
        payload.put("nombre_usuario", null);
        payload.put("curso_nombre", "Algoritmos");

        RenderedNotification result = engine.render(eventType, payload);

        assertTrue(result.templateFound());
        assertEquals("Aviso de desafío", result.title());
        assertEquals("Hola Estudiante, tenés un nuevo desafío en Algoritmos", result.body());
    }

    @Test
    @DisplayName("Escenario 2 BDD: Neutralización de inyección de scripts dentro de variables dinámicas (XSS)")
    void shouldSanitizeScriptInjectionInVariables() {
        String eventType = "CHALLENGE_PUBLISHED";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Desafío: {{titulo_desafio}}",
                "Se publicó el desafío {{titulo_desafio}}",
                List.of("titulo_desafio"),
                Collections.emptyMap(),
                Map.of("titulo_desafio", VariableType.STRING),
                TemplateStatus.APROBADA
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        Map<String, Object> payload = Map.of(
                "titulo_desafio", "<script>alert('xss')</script>TP 1"
        );

        RenderedNotification result = engine.render(eventType, payload);

        assertTrue(result.templateFound());
        assertEquals("Desafío: &lt;script&gt;alert(&#39;xss&#39;)&lt;/script&gt;TP 1", result.title());
        assertEquals("Se publicó el desafío &lt;script&gt;alert(&#39;xss&#39;)&lt;/script&gt;TP 1", result.body());
    }

    @Test
    @DisplayName("Escenario 3 BDD: Inyección de payload con campos no declarados en la plantilla")
    void shouldIgnoreSurplusFieldsInPayloadWithoutError() {
        String eventType = "COURSE_DEADLINE";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Fecha límite: {{curso_nombre}}",
                "El curso {{curso_nombre}} vence el {{fecha_limite}}",
                List.of("curso_nombre", "fecha_limite"),
                Collections.emptyMap(),
                Map.of("curso_nombre", VariableType.STRING, "fecha_limite", VariableType.STRING),
                TemplateStatus.APROBADA
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        Map<String, Object> payload = Map.of(
                "curso_nombre", "Matemática",
                "fecha_limite", "30/09/2026",
                "id_interno", 9482,
                "debug_trace", "ok"
        );

        RenderedNotification result = engine.render(eventType, payload);

        assertTrue(result.templateFound());
        assertEquals("Fecha límite: Matemática", result.title());
        assertEquals("El curso Matemática vence el 30/09/2026", result.body());
    }

    @Test
    @DisplayName("BR-05: Un event_type sin plantilla APROBADA produce resultado sin plantilla, no una excepción")
    void shouldReturnNotFoundWhenNoApprovedTemplateExists() {
        String eventType = "UNKNOWN_EVENT";
        when(resolver.findApproved(eventType)).thenReturn(Optional.empty());

        RenderedNotification result = engine.render(eventType, Map.of("foo", "bar"));

        assertNotNull(result);
        assertFalse(result.templateFound());
        assertEquals(eventType, result.eventType());
        assertNull(result.title());
        assertNull(result.body());
    }

    @Test
    @DisplayName("BR-01 & BR-05: Plantilla encontrada pero en estado no APROBADA produce notFound")
    void shouldReturnNotFoundWhenTemplateIsNotApproved() {
        String eventType = "DRAFT_EVENT";
        NotificationTemplate draft = buildTemplate(
                eventType,
                "Titulo",
                "Cuerpo",
                Collections.emptyList(),
                Collections.emptyMap(),
                Collections.emptyMap(),
                TemplateStatus.BORRADOR
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(draft));

        RenderedNotification result = engine.render(eventType, Collections.emptyMap());

        assertFalse(result.templateFound());
    }

    @Test
    @DisplayName("G02-T06 & BR-02: Tipo inválido en payload activa fallback configurado sin fallar")
    void shouldApplyFallbackWhenTypeMismatchOccurs() {
        String eventType = "POINTS_AWARDED";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Puntos",
                "Ganaste {{puntos}} puntos",
                Collections.emptyList(),
                Map.of("puntos", "0"),
                Map.of("puntos", VariableType.NUMBER),
                TemplateStatus.APROBADA
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        // puntos should be NUMBER, but we provide an unparseable invalid string
        Map<String, Object> payload = Map.of("puntos", "texto-invalido");

        RenderedNotification result = engine.render(eventType, payload);

        assertTrue(result.templateFound());
        assertEquals("Ganaste 0 puntos", result.body());
    }

    @Test
    @DisplayName("Variable ausente sin fallback configurado se resuelve a cadena vacía sin error")
    void shouldResolveEmptyWhenMissingVariableHasNoFallback() {
        String eventType = "SYSTEM_ALERT";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Alerta: {{sistema}}",
                "Detalle: {{detalle}}",
                List.of("sistema", "detalle"),
                Collections.emptyMap(),
                Collections.emptyMap(),
                TemplateStatus.APROBADA
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        Map<String, Object> payload = Map.of("sistema", "Servidor-1");

        RenderedNotification result = engine.render(eventType, payload);

        assertTrue(result.templateFound());
        assertEquals("Alerta: Servidor-1", result.title());
        assertEquals("Detalle: ", result.body());
    }

    @Test
    @DisplayName("Manejo de argumentos nulos o en blanco")
    void shouldHandleNullArgumentsGracefully() {
        RenderedNotification r1 = engine.render(null, Collections.emptyMap());
        assertFalse(r1.templateFound());

        RenderedNotification r2 = engine.render("   ", Collections.emptyMap());
        assertFalse(r2.templateFound());
    }

    @Test
    @DisplayName("Performance: Renderizado masivo concurrente/secuencial inferior a 20 ms por notificación")
    void shouldMeetHighThroughputAndLowLatencyBenchmark() {
        String eventType = "BENCHMARK_EVENT";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Aviso para {{nombre_usuario}}",
                "Hola {{nombre_usuario}}, tenés un desafío en {{curso_nombre}} con fecha {{fecha}}",
                List.of("nombre_usuario", "curso_nombre"),
                Map.of("fecha", "inmediata"),
                Map.of("nombre_usuario", VariableType.STRING, "curso_nombre", VariableType.STRING),
                TemplateStatus.APROBADA
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        Map<String, Object> payload = Map.of(
                "nombre_usuario", "Usuario <script>test</script>",
                "curso_nombre", "Java 21 & Spring Boot",
                "fecha", "2026-10-10"
        );

        int iterations = 2000;
        // Warmup
        for (int i = 0; i < 500; i++) {
            engine.render(eventType, payload);
        }

        long start = System.currentTimeMillis();
        for (int i = 0; i < iterations; i++) {
            RenderedNotification res = engine.render(eventType, payload);
            assertTrue(res.templateFound());
        }
        long duration = System.currentTimeMillis() - start;
        double latencyPerNotificationMs = (double) duration / iterations;

        // Criteria: Latency must be strictly inferior to 20 ms per notification
        assertTrue(latencyPerNotificationMs < 20.0,
                "Latency per notification was " + latencyPerNotificationMs + " ms, expected < 20 ms");

        // Criteria: Throughput must be sustained within test-suite budget (< 10 ms per notification)
        assertTrue(latencyPerNotificationMs < 10.0,
                "Average render took " + latencyPerNotificationMs + " ms, expected < 10.0 ms");
    }

    @Test
    @DisplayName("G02-T05 (BR-03): Verificar que ningún camino del motor inserta un valor sin pasar por el sanitizador")
    void shouldVerifyAllInsertionPathsPassThroughSanitizer() {
        String eventType = "TEST_SECURITY_PATH";
        NotificationTemplate template = buildTemplate(
                eventType,
                "Titulo {{val_payload}}",
                "Cuerpo {{val_fallback}}",
                List.of("val_payload"),
                Map.of("val_fallback", "DefaultValue"),
                Map.of("val_payload", VariableType.STRING, "val_fallback", VariableType.STRING),
                TemplateStatus.APROBADA
        );
        when(resolver.findApproved(eventType)).thenReturn(Optional.of(template));

        Map<String, Object> payload = Map.of("val_payload", "UserValue");

        RenderedNotification result = engine.render(eventType, payload);

        assertTrue(result.templateFound());
        org.mockito.Mockito.verify(sanitizer).sanitize("UserValue");
        org.mockito.Mockito.verify(sanitizer).sanitize("DefaultValue");
    }
}
