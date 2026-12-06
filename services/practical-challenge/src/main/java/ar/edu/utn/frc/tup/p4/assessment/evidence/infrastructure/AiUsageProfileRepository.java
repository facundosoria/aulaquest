package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AssessmentEventReadRepository.AttemptEvent;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Guarda el perfil de uso de IA de un intento ({@code V203}) y lee lo que el perfil necesita del intento y de la
 * evidencia que {@link AssessmentEventReadRepository} no entrega.
 */
@Repository
@SuppressWarnings("PMD.CommentSize")
public class AiUsageProfileRepository {

    /** Acceso JDBC de la base compartida. */
    private final JdbcTemplate jdbc;

    /**
     * Crea el repositorio.
     * @param evidenceJdbcTemplate operaciones JDBC de la base compartida
     */
    public AiUsageProfileRepository(JdbcTemplate evidenceJdbcTemplate) {
        this.jdbc = evidenceJdbcTemplate;
    }

    /**
     * Lo que se sabe del intento.
     *
     * @param organizationId la organización del intento
     * @param aiPolicy la política de IA con la que abrió
     * @param startedAt cuándo empezó a correr el intento
     */
    public record AttemptFacts(UUID organizationId, String aiPolicy, Instant startedAt) {
    }

    /**
     * Un perfil guardado.
     *
     * @param payload el JSON del perfil
     * @param computedAt cuándo se calculó
     */
    public record StoredProfile(String payload, Instant computedAt) {
    }

    /**
     * Lee la organización, la política y el inicio del intento.
     * @param attemptId el intento
     * @return los datos, o vacío si el intento no existe
     */
    public Optional<AttemptFacts> attemptFacts(String attemptId) {
        return jdbc.query("""
                SELECT organization_id, ai_policy, COALESCE(activated_at, creation_datetime) AS started_at
                  FROM attempts WHERE attempt_id = ?
                """, (row, rowNumber) -> new AttemptFacts(row.getObject("organization_id", UUID.class),
                        row.getString("ai_policy"), instant(row.getTimestamp("started_at"))), attemptId)
                .stream().findFirst();
    }

    /**
     * Lee los eventos del cliente que muestran el trabajo propio del alumno y lo que hizo con los cambios del agente,
     * y las ejecuciones que el servidor observó (con el resumen de tests).
     * @param attemptId el intento
     * @return los eventos, del más viejo al más nuevo
     */
    public List<AttemptEvent> findWorkEvents(String attemptId) {
        return jdbc.query("""
                SELECT e.event_id, e.session_id, e.seq, e.event_type, e.server_ts, e.client_ts, e.payload
                  FROM assessment_events e
                  JOIN assessment_sessions s ON s.session_id = e.session_id
                 WHERE s.attempt_id = ?
                   AND ((e.stream = 'CLIENT' AND e.event_type IN ('FILE_CHANGED', 'RUN_STARTED',
                            'AGENT_EDIT_PROPOSED', 'AGENT_EDIT_RESOLVED', 'AGENT_EDIT_REVERTED'))
                     OR (e.stream = 'SERVER' AND e.event_type = 'RUN_FINISHED'))
                 ORDER BY e.server_ts, e.seq, e.event_id
                """, (row, rowNumber) -> new AttemptEvent(row.getObject("event_id", UUID.class),
                        row.getObject("session_id", UUID.class), row.getLong("seq"), row.getString("event_type"),
                        row.getTimestamp("server_ts").toInstant(), row.getTimestamp("client_ts").toInstant(),
                        row.getString("payload")), attemptId);
    }

    /**
     * Lee el perfil guardado de un intento.
     * @param attemptId el intento
     * @return el perfil, o vacío si todavía no se guardó
     */
    public Optional<StoredProfile> find(String attemptId) {
        return jdbc.query("SELECT payload::text AS payload, computed_at FROM attempt_ai_usage_profile "
                + "WHERE attempt_id = ?", (row, rowNumber) -> new StoredProfile(row.getString("payload"),
                        row.getTimestamp("computed_at").toInstant()), attemptId).stream().findFirst();
    }

    /**
     * Guarda el perfil; si ya había uno lo reemplaza.
     * @param attemptId el intento
     * @param organizationId la organización del intento
     * @param version la versión del cálculo
     * @param payload el JSON del perfil
     * @param computedAt cuándo se calculó
     */
    public void upsert(String attemptId, UUID organizationId, String version, String payload, Instant computedAt) {
        jdbc.update("""
                INSERT INTO attempt_ai_usage_profile (attempt_id, organization_id, profile_version, payload,
                    computed_at)
                VALUES (?, ?, ?, ?::jsonb, ?)
                ON CONFLICT (attempt_id) DO UPDATE SET profile_version = EXCLUDED.profile_version,
                    payload = EXCLUDED.payload, computed_at = EXCLUDED.computed_at
                """, attemptId, organizationId, version, payload, Timestamp.from(computedAt));
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }
}
