package com.utn.tpi.roadmap.events.lives;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Lectura de la respuesta de Accounting: el contrato declara snake_case y el
 * record de Accounting está en camelCase, así que Roadmap acepta los dos.
 */
class LiquidationReversalPayloadTest {

    /** Mapper base, sin configuración propia de Roadmap. */
    private final ObjectMapper mapper = new ObjectMapper();

    private final UUID studentId = UUID.randomUUID();

    private final UUID courseId = UUID.randomUUID();

    private final UUID attemptId = UUID.randomUUID();

    private LiquidationReversalPayload read(String json) throws Exception {
        return mapper.readValue(json, LiquidationReversalPayload.class);
    }

    /** Nombres de campo que acepta el payload. */
    @Nested
    class Naming {

        /**
         * El contrato publicado usa snake_case.
         * @throws Exception si el JSON no se puede leer
         */
        @Test
        void readsSnakeCase() throws Exception {
            LiquidationReversalPayload payload = read("{\"student_id\":\"" + studentId + "\",\"course_id\":\""
                    + courseId + "\",\"attempt_id\":\"" + attemptId + "\"}");

            assertEquals(new LiquidationReversalPayload(studentId, courseId, attemptId), payload);
        }

        /**
         * El record de Accounting está en camelCase.
         * @throws Exception si el JSON no se puede leer
         */
        @Test
        void readsCamelCase() throws Exception {
            LiquidationReversalPayload payload = read("{\"studentId\":\"" + studentId + "\",\"courseId\":\""
                    + courseId + "\",\"attemptId\":\"" + attemptId + "\"}");

            assertEquals(new LiquidationReversalPayload(studentId, courseId, attemptId), payload);
        }

        /**
         * Los campos que Roadmap no usa no rompen la lectura.
         * @throws Exception si el JSON no se puede leer
         */
        @Test
        void ignoresTheFieldsItDoesNotUse() throws Exception {
            LiquidationReversalPayload payload = read("{\"correlation_id\":\"" + UUID.randomUUID()
                    + "\",\"reason\":\"NOTHING_TO_REVERSE\",\"attempt_id\":\"" + attemptId + "\"}");

            assertEquals(attemptId, payload.attemptId());
        }

        /** Un identificador inválido no se confunde con uno ausente. */
        @Test
        void rejectsAnIdThatIsNotAUuid() {
            assertThrows(Exception.class, () -> read("{\"attempt_id\":\"no-es-un-uuid\"}"));
        }
    }

    /** Campos obligatorios para ubicar el intento. */
    @Nested
    class Completeness {

        /** Con los tres identificadores se puede ubicar el intento. */
        @Test
        void isCompleteWithTheThreeIds() {
            assertTrue(new LiquidationReversalPayload(studentId, courseId, attemptId).isComplete());
        }

        /**
         * Sin alguno de los identificadores no se puede ubicar el intento.
         * @param missing campo ausente
         */
        @ParameterizedTest
        @ValueSource(strings = {"student", "course", "attempt"})
        void isIncompleteWithoutAnyOfThem(String missing) {
            LiquidationReversalPayload payload = new LiquidationReversalPayload(
                    "student".equals(missing) ? null : studentId,
                    "course".equals(missing) ? null : courseId,
                    "attempt".equals(missing) ? null : attemptId);

            assertFalse(payload.isComplete());
        }
    }
}
