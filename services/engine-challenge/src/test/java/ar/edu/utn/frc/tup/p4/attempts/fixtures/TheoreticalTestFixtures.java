package ar.edu.utn.frc.tup.p4.attempts.fixtures;

import ar.edu.utn.frc.tup.p4.attempts.integration.CorrectionFact;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptProvisioningStatusResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalContentExistsResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalCorrectionResponse;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;

/**
 * Proveedor de fixtures de prueba, builders y contratos JSON simulados para las evaluaciones teóricas de Tema 04.
 */
public final class TheoreticalTestFixtures {

    /** Identificador UUID por defecto para intentos de prueba. */
    public static final UUID DEFAULT_ATTEMPT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    /** Identificador UUID por defecto para desafíos teóricos de prueba. */
    public static final UUID DEFAULT_CHALLENGE_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    /** Identificador UUID por defecto para versiones académicas. */
    public static final UUID DEFAULT_VERSION_ID = UUID.fromString("33333333-3333-3333-3333-333333333333");

    /** Identificador UUID por defecto para estudiante. */
    public static final UUID DEFAULT_STUDENT_UUID = UUID.fromString("44444444-4444-4444-4444-444444444444");

    /** Identificador de estudiante en formato String. */
    public static final String DEFAULT_STUDENT_ID = DEFAULT_STUDENT_UUID.toString();

    /** Clave de idempotencia por defecto para corrección. */
    public static final String DEFAULT_IDEMPOTENCY_KEY = "idem-theo-key-101";

    /** Marca temporal fija por defecto para entregas teóricas. */
    public static final Instant DEFAULT_SUBMISSION_INSTANT = Instant.parse("2026-10-06T15:30:00Z");

    /** Calificación aprobatoria estándar (85.50). */
    public static final BigDecimal PASSING_GRADE = new BigDecimal("85.50");

    /** Calificación reprobatoria estándar (40.00). */
    public static final BigDecimal FAILING_GRADE = new BigDecimal("40.00");

    /** Mapper configurado para deserialización de fechas ISO-8601. */
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());

    private TheoreticalTestFixtures() {
        // Constructor privado para clase utilitaria
    }

    /**
     * Construye una entidad de intento teórico con valores consistentes y el estado especificado.
     *
     * @param status estado inicial del intento
     * @return entidad de intento inicializada
     */
    public static AttemptEntity buildAttemptEntity(AttemptStatus status) {
        Objects.requireNonNull(status, "El estado del intento no puede ser nulo");
        AttemptEntity entity = new AttemptEntity();
        entity.setId(DEFAULT_ATTEMPT_ID);
        entity.setChallengeId(DEFAULT_CHALLENGE_ID);
        entity.setChallengeVersionId(DEFAULT_VERSION_ID);
        entity.setStudentId(DEFAULT_STUDENT_UUID);
        entity.setCorrectionIdempotencyKey(DEFAULT_IDEMPOTENCY_KEY);
        entity.setStatus(status);
        entity.setStartedAt(LocalDateTime.ofInstant(DEFAULT_SUBMISSION_INSTANT, ZoneId.systemDefault()).minusMinutes(45));
        if (status == AttemptStatus.SUBMITTED || status == AttemptStatus.COMPLETED) {
            entity.setSubmittedAt(LocalDateTime.ofInstant(DEFAULT_SUBMISSION_INSTANT, ZoneId.systemDefault()));
        }
        return entity;
    }

    /**
     * Construye una solicitud de apertura de intento teórico.
     *
     * @return request de apertura con parámetros estándar
     */
    public static TheoreticalAttemptCreationRequest buildCreationRequest() {
        return new TheoreticalAttemptCreationRequest(
                DEFAULT_ATTEMPT_ID,
                DEFAULT_CHALLENGE_ID,
                DEFAULT_STUDENT_ID,
                Instant.parse("2026-10-10T18:00:00Z")
        );
    }

    /**
     * Construye una respuesta de apertura de intento devuelta por T04.
     *
     * @param status estado retornado por T04 (ej. IN_PROGRESS)
     * @return response de creación
     */
    public static TheoreticalAttemptCreationResponse buildCreationResponse(String status) {
        return new TheoreticalAttemptCreationResponse(DEFAULT_ATTEMPT_ID, DEFAULT_CHALLENGE_ID, status);
    }

    /**
     * Construye una respuesta de estado de finalización emitida por T04.
     *
     * @param finalized indicador de si la entrega fue cerrada
     * @param timestamp instante authoritative de entrega
     * @return response de intento finalizado
     */
    public static TheoreticalAttemptFinalizedResponse buildFinalizedResponse(boolean finalized, Instant timestamp) {
        return new TheoreticalAttemptFinalizedResponse(DEFAULT_ATTEMPT_ID, finalized, timestamp, null);
    }

    /**
     * Construye una respuesta de confirmación de aprovisionamiento de T04.
     *
     * @param finalized indicador de cierre remoto
     * @return response de aprovisionamiento
     */
    public static TheoreticalAttemptProvisioningStatusResponse buildProvisioningStatusResponse(boolean finalized) {
        return new TheoreticalAttemptProvisioningStatusResponse(
                DEFAULT_ATTEMPT_ID,
                DEFAULT_CHALLENGE_ID,
                DEFAULT_STUDENT_ID,
                Instant.parse("2026-10-10T18:00:00Z"),
                finalized
        );
    }

    /**
     * Construye una respuesta de existencia de contenido teórico en T04.
     *
     * @param exists si el desafío existe en el catálogo de T04
     * @return response de existencia de contenido
     */
    public static TheoreticalContentExistsResponse buildContentExistsResponse(boolean exists) {
        return new TheoreticalContentExistsResponse(DEFAULT_CHALLENGE_ID, exists);
    }

    /**
     * Construye una respuesta de corrección teórica emitida por T04.
     *
     * @param status estado de corrección (ej. COMPLETED)
     * @param quality nota asignada
     * @return response de corrección
     */
    public static TheoreticalCorrectionResponse buildCorrectionResponse(String status, BigDecimal quality) {
        return new TheoreticalCorrectionResponse(DEFAULT_ATTEMPT_ID, status, quality);
    }

    /**
     * Construye un hecho de corrección (CorrectionFact) listo para transición de dominio.
     *
     * @param status estado de corrección
     * @param quality nota asignada
     * @return hecho de corrección
     */
    public static CorrectionFact buildCorrectionFact(String status, BigDecimal quality) {
        return new CorrectionFact(status, quality);
    }

    /**
     * Carga el contenido de un recurso del classpath como String UTF-8.
     *
     * @param resourcePath ruta relativa en classpath
     * @return contenido del archivo
     */
    public static String readResourceAsString(String resourcePath) {
        try (InputStream stream = TheoreticalTestFixtures.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IllegalArgumentException("Recurso no encontrado en classpath: " + resourcePath);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Error al leer recurso: " + resourcePath, ex);
        }
    }

    /**
     * Deserializa un recurso JSON del classpath en la clase objetivo especificada.
     *
     * @param resourcePath ruta del JSON en classpath
     * @param targetClass clase destino
     * @param <T> tipo de retorno
     * @return objeto deserializado
     */
    public static <T> T readJsonFixture(String resourcePath, Class<T> targetClass) {
        try {
            String json = readResourceAsString(resourcePath);
            return OBJECT_MAPPER.readValue(json, targetClass);
        } catch (IOException ex) {
            throw new IllegalStateException("Fallo al deserializar fixture JSON: " + resourcePath, ex);
        }
    }
}
