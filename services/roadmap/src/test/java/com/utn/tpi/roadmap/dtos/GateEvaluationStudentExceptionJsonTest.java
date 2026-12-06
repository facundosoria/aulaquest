package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.utn.tpi.roadmap.dtos.GateDtos.AttemptType;
import com.utn.tpi.roadmap.dtos.GateDtos.GateEvaluation;
import com.utn.tpi.roadmap.dtos.GateDtos.StudentException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contrato JSON de {@code student_exception} y {@code effective_until} en el gate: nombres snake_case,
 * nulos explícitos e instantes en ISO-8601 con {@code Z}. Usa el mapper con la configuración de Spring
 * Boot (fechas como texto, no como número).
 */
class GateEvaluationStudentExceptionJsonTest {

    private static final Instant UNTIL = Instant.parse("2026-11-20T23:59:59Z");

    private final JsonMapper mapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    @Test
    @DisplayName("con excepción: student_exception y effective_until llevan el instante con Z")
    void withException_should_serializeWindowWithZ() throws Exception {
        GateEvaluation decision = GateEvaluation.allowed(UUID.randomUUID(), AttemptType.NORMAL, false, null, false)
                .withStudentWindow(new StudentException(UNTIL, 2), UNTIL);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(decision));

        assertEquals("2026-11-20T23:59:59Z", json.get("effective_until").asText());
        assertEquals("2026-11-20T23:59:59Z", json.get("student_exception").get("available_until").asText());
        assertEquals(2, json.get("student_exception").get("allowed_retries").asInt());
    }

    @Test
    @DisplayName("excepción solo de reintentos: available_until viaja null, explícito")
    void retriesOnlyException_should_keepNullUntilExplicit() throws Exception {
        GateEvaluation decision = GateEvaluation.allowed(UUID.randomUUID(), AttemptType.NORMAL, false, null, false)
                .withStudentWindow(new StudentException(null, 3), null);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(decision));

        assertTrue(json.has("student_exception"));
        assertTrue(json.get("student_exception").get("available_until").isNull());
        assertEquals(3, json.get("student_exception").get("allowed_retries").asInt());
        assertTrue(json.get("effective_until").isNull());
    }

    @Test
    @DisplayName("sin excepción: student_exception y effective_until salen como null, no se omiten")
    void withoutException_should_serializeNullsExplicitly() throws Exception {
        GateEvaluation decision = GateEvaluation.blocked(
                com.utn.tpi.roadmap.models.GateReason.DATE_RESTRICTED, null, AttemptType.NORMAL, false, null, false)
                .withStudentWindow(null, null);

        JsonNode json = mapper.readTree(mapper.writeValueAsString(decision));

        assertTrue(json.has("student_exception"));
        assertTrue(json.get("student_exception").isNull());
        assertTrue(json.has("effective_until"));
        assertTrue(json.get("effective_until").isNull());
    }
}
