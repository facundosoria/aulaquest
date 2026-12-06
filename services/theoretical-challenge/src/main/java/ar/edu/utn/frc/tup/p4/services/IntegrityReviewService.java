package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewDetail;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewPage;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.services.impl.IntegrityAccessGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * HU115: consultas docentes de alertas y evidencia de integridad, con nombre solo ante una sospecha.
 *
 * <p>Las lecturas y el registro del acceso van en una transacción; el nombre se le pide a Usuarios después,
 * fuera de ella, para no retener la conexión durante una llamada remota. Se pide una vez por alumno y solo si
 * el intento tiene alertas.</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.AvoidDuplicateLiterals")
public class IntegrityReviewService {
    /** Estado de alerta nueva que aparece en el filtro predeterminado. */
    private static final String OPEN = "OPEN";
    /** Estado de alerta ya contactada por el profesor. */
    private static final String CONTACTED = "CONTACTED";
    /** Estado de alerta descartada. */
    private static final String DISMISSED = "DISMISSED";
    /** Estado de alerta confirmada. */
    private static final String CONFIRMED = "CONFIRMED";
    /** Tipo de evento que guarda una foto del texto respondido. */
    private static final String ANSWER_SNAPSHOT = "ANSWER_SNAPSHOT";
    /** Acceso a datos de integridad y perfiles de entrega. */
    private final NamedParameterJdbcTemplate jdbc;
    /** Filters integrity evaluations by organization and author or organization audit permission. */
    private final IntegrityAccessGuard accessGuard;
    /** Consulta el nombre público solo en vistas con alertas. */
    private final G01Port users;
    /** Reloj inyectado para asentar accesos al detalle. */
    private final Clock clock;
    /** Lee el JSON histórico de telemetría. */
    private final JsonMapper jsonMapper;
    /** Transacción de las lecturas y del registro de acceso, separada de la llamada a Usuarios. */
    private final TransactionTemplate transactions;

    /**
     * Lista evaluaciones con alertas visibles al profesor, filtradas y paginadas.
     * @param organizationId HU112: organización de quien llama; un ADMIN tampoco ve otras organizaciones
     * @param actorId identidad del profesor o administrador
     * @param organizationAuditor whether the caller has the organization audit permission
     * @param cohortId curso opcional: con curso, lo que ve cualquier lector del curso
     * @param challengeId filtro opcional por desafío
     * @param status OPEN o todos los estados
     * @param paging página base cero y cantidad por página
     * @return página de evaluaciones sin identificador del alumno
     */
    public IntegrityReviewPage list(final UUID organizationId, final String actorId,
                                    final boolean organizationAuditor, final UUID cohortId,
                                    final UUID challengeId, final String status, final PageRequest paging) {
        final int page = paging.getPageNumber();
        final int size = paging.getPageSize();
        accessGuard.requireCourseReader(organizationId, cohortId, actorId);
        // Igual que las colas: el curso decide; sin curso, solo lo propio que no es de ningun curso.
        final String scopeCondition = cohortId == null
                ? "AND (:organizationAuditor OR (c.author_id=:actor AND c.course_cohort_id IS NULL)) "
                : "AND c.course_cohort_id=:cohort ";
        final String stateCondition = OPEN.equals(status)
                ? "AND f.status = :open" : "AND f.status IN (:open, :contacted, :dismissed, :confirmed)";
        // PostgreSQL no infiere el tipo de un parámetro null en ":challenge IS NULL": el filtro entra solo si viene.
        final String challengeCondition = challengeId == null ? "" : "AND c.challenge_id=:challenge ";
        final String sql = attemptNumbersSql(challengeId != null, cohortId != null)
                + "SELECT e.id evaluation_id, e.content_id, c.challenge_id, "
                + "COALESCE(n.attempt_ordinal, 1)::int attempt_ordinal, da.student_id, "
                + "e.closed_at, count(f.id) FILTER (WHERE f.status = :open) open_flags, "
                + "count(DISTINCT f.item_version_id) flagged_questions "
                + "FROM teoricos.evaluation e JOIN teoricos.contents c ON c.id=e.content_id "
                + "LEFT JOIN teoricos.draft_attempt da ON da.delivery_id=e.delivery_id AND da.deleted_at IS NULL "
                + "LEFT JOIN attempt_numbers n ON n.delivery_id=e.delivery_id "
                + "JOIN teoricos.integrity_flag f ON f.evaluation_id=e.id AND f.deleted_at IS NULL "
                + "WHERE e.deleted_at IS NULL AND c.deleted_at IS NULL AND c.organization_id=:organization "
                + scopeCondition
                + challengeCondition + stateCondition
                + " GROUP BY e.id,c.id,c.challenge_id,e.closed_at,da.student_id,n.attempt_ordinal "
                + " ORDER BY e.closed_at DESC,e.id LIMIT :limit OFFSET :offset";
        final MapSqlParameterSource params = parameters(actorId, organizationAuditor, challengeId, page, size)
                .addValue("organization", organizationId)
                .addValue("open", OPEN).addValue("contacted", CONTACTED)
                .addValue("dismissed", DISMISSED).addValue("confirmed", CONFIRMED).addValue("cohort", cohortId);
        final String countSql = "SELECT count(DISTINCT e.id) FROM teoricos.evaluation e "
                + "JOIN teoricos.contents c ON c.id=e.content_id "
                + "JOIN teoricos.integrity_flag f ON f.evaluation_id=e.id AND f.deleted_at IS NULL "
                + "WHERE e.deleted_at IS NULL AND c.deleted_at IS NULL AND c.organization_id=:organization "
                + scopeCondition
                + challengeCondition + stateCondition;
        final List<String> students = new ArrayList<>();
        final IntegrityReviewPage unnamed = transactions.execute(tx -> new IntegrityReviewPage(
                jdbc.query(sql, params, (rs, row) -> {
                    students.add(rs.getString("student_id"));
                    return new IntegrityReviewPage.IntegrityReviewRow(rs.getObject("evaluation_id", UUID.class),
                            rs.getObject("content_id", UUID.class), rs.getObject("challenge_id", UUID.class),
                            attemptLabel(rs.getObject("attempt_ordinal", Integer.class)),
                            instant(rs, "closed_at"), rs.getLong("open_flags"),
                            rs.getLong("flagged_questions"), null);
                }), page, size, jdbc.queryForObject(countSql, params, Long.class)));
        // Cada fila de la lista tiene alertas: la consulta las une con integrity_flag.
        final Map<String, String> names = displayNames(organizationId, students);
        final List<IntegrityReviewPage.IntegrityReviewRow> rows = new ArrayList<>(students.size());
        for (int index = 0; index < students.size(); index++) {
            final IntegrityReviewPage.IntegrityReviewRow row = unnamed.items().get(index);
            rows.add(new IntegrityReviewPage.IntegrityReviewRow(row.evaluationId(), row.contentId(), row.challengeId(),
                    row.attemptLabel(), row.submittedAt(), row.openFlags(), row.flaggedQuestions(),
                    names.get(students.get(index))));
        }
        return new IntegrityReviewPage(rows, page, size, unnamed.total());
    }

    /**
     * Lee la reproducción y registra el acceso en la misma transacción; si el registro falla, no hay detalle.
     * El nombre del alumno se pide después, y solo si alguna pregunta tiene alertas.
     * @param organizationId organization that owns the evaluation
     * @param evaluationId evaluación solicitada
     * @param actorId identidad del profesor o administrador
     * @param organizationAuditor whether the caller has the organization audit permission
     * @return evidencia ordenada de la evaluación
     */
    public IntegrityReviewDetail detail(final UUID organizationId, final UUID evaluationId,
                                        final String actorId, final boolean organizationAuditor) {
        final AuditedRead read = transactions.execute(tx -> {
            final EvaluationEntity evaluation = accessGuard.requireReviewable(organizationId, evaluationId, actorId,
                    organizationAuditor);
            jdbc.update("INSERT INTO teoricos.integrity_access_audit "
                            + "(id,evaluation_id,actor_id,accessed_at) VALUES (:id,:evaluation,:actor,:at)",
                    new MapSqlParameterSource().addValue("id", UUID.randomUUID()).addValue("evaluation", evaluationId)
                            .addValue("actor", actorId).addValue("at", clock.instant().atOffset(ZoneOffset.UTC)));
            final UUID challengeId = jdbc.queryForObject("SELECT challenge_id FROM teoricos.contents "
                            + "WHERE id=:id AND organization_id=:organization AND deleted_at IS NULL",
                    Map.of("id", evaluation.getContentId(), "organization", organizationId), UUID.class);
            final String studentId = jdbc.queryForObject("SELECT COALESCE(d.student_id, '') "
                    + "FROM teoricos.draft_attempt d JOIN teoricos.contents c ON c.id=d.content_id "
                    + "JOIN teoricos.evaluation e ON e.delivery_id=d.delivery_id "
                    + "WHERE e.id=:evaluation AND d.delivery_id=:delivery AND d.deleted_at IS NULL "
                    + "AND c.organization_id=:organization AND c.deleted_at IS NULL AND e.deleted_at IS NULL",
                    Map.of("evaluation", evaluationId, "delivery", evaluation.getDeliveryId(),
                            "organization", organizationId), String.class);
            final Integer attemptOrdinal = jdbc.queryForObject(attemptNumbersSql(false, false)
                    + "SELECT COALESCE(n.attempt_ordinal, 1)::int "
                    + "FROM teoricos.evaluation e JOIN teoricos.contents c ON c.id=e.content_id "
                    + "LEFT JOIN attempt_numbers n ON n.delivery_id=e.delivery_id "
                    + "WHERE e.id=:evaluation AND c.organization_id=:organization",
                    Map.of("evaluation", evaluationId, "organization", organizationId), Integer.class);
            // HU118: una consulta histórica, por eso mira las fotos dadas de baja. Distingue un intento sin fotos de
            // uno cuyas fotos se vaciaron por retención, para que el front no muestre un reproductor vacío sin aviso.
            final OffsetDateTime purgedAt = jdbc.queryForObject("SELECT max(deleted_at) FROM "
                    + "teoricos.attempt_telemetry_event t WHERE t.attempt_id=:attempt AND t.type=:snapshot "
                    + "AND t.deleted_at IS NOT NULL AND EXISTS (SELECT 1 FROM teoricos.evaluation e "
                    + "JOIN teoricos.contents c ON c.id=e.content_id WHERE e.delivery_id=t.attempt_id "
                    + "AND e.id=:evaluation AND e.deleted_at IS NULL "
                    + "AND c.organization_id=:organization AND c.deleted_at IS NULL)",
                    Map.of("attempt", evaluation.getDeliveryId(), "evaluation", evaluationId,
                            "snapshot", ANSWER_SNAPSHOT,
                            "organization", organizationId), OffsetDateTime.class);
            return new AuditedRead(evaluation, challengeId, questionRows(organizationId, evaluation), studentId,
                    purgedAt == null ? null : purgedAt.toInstant(), attemptOrdinal);
        });
        final boolean suspicious = read.questions().stream().anyMatch(question -> !question.flags().isEmpty());
        final String studentName = suspicious
                ? displayNames(organizationId, List.of(read.studentId())).get(read.studentId()) : null;
        return new IntegrityReviewDetail(evaluationId, read.challengeId(),
                attemptLabel(read.attemptOrdinal()), read.evaluation().getClosedAt(), read.questions(),
                studentName, read.snapshotsPurgedAt());
    }

    /**
     * Pide a Usuarios el nombre público de cada alumno una sola vez, fuera de toda transacción.
     * @param organizationId organizacion del contenido, la de los alumnos
     * @param studentIds alumnos de las filas, con repetidos o vacíos
     * @return nombre por alumno; null si no hay alumno o Usuarios no responde
     */
    private Map<String, String> displayNames(final UUID organizationId, final List<String> studentIds) {
        final Map<String, String> names = new LinkedHashMap<>();
        for (final String studentId : studentIds) {
            if (studentId != null && !studentId.isBlank() && !names.containsKey(studentId)) {
                names.put(studentId, users.displayNameOf(organizationId, studentId).orElse(null));
            }
        }
        return names;
    }

    /**
     * Arma las preguntas con dos consultas para todo el intento (alertas y telemetría) en lugar de tres por
     * pregunta: con 30 preguntas y 2.000 eventos, el N+1 dejaba el p95 por encima de los 300 ms de HU115.
     * @param organizationId organization that owns the evaluation
     * @param evaluation evaluación ya autorizada
     * @return preguntas del contenido en orden, con su evidencia
     */
    private List<IntegrityReviewDetail.Question> questionRows(final UUID organizationId,
                                                              final EvaluationEntity evaluation) {
        final Map<Long, List<IntegrityReviewDetail.Flag>> flags = flagsByQuestion(organizationId, evaluation);
        final Map<Long, List<IntegrityReviewDetail.Event>> events = new HashMap<>();
        final Map<Long, List<IntegrityReviewDetail.Snapshot>> snapshots = new HashMap<>();
        collectTelemetry(organizationId, evaluation, events, snapshots);
        final String questionSql = "SELECT ci.item_version_id,ci.item_order,iv.type,iv.statement "
                + "FROM teoricos.content_items ci JOIN teoricos.item_versions iv ON iv.id=ci.item_version_id "
                + "JOIN teoricos.contents c ON c.id=ci.content_id WHERE ci.content_id=:content "
                + "AND c.organization_id=:organization AND c.deleted_at IS NULL "
                + "AND ci.deleted_at IS NULL ORDER BY ci.item_order";
        final List<IntegrityReviewDetail.Question> result = new ArrayList<>();
        final RowCallbackHandler questionHandler = rs -> {
            final Long versionId = rs.getLong("item_version_id");
            result.add(new IntegrityReviewDetail.Question(versionId, rs.getInt("item_order"),
                    rs.getString("type"), rs.getString("statement"), flags.getOrDefault(versionId, List.of()),
                    events.getOrDefault(versionId, List.of()), snapshots.getOrDefault(versionId, List.of())));
        };
        jdbc.query(questionSql, Map.of("content", evaluation.getContentId(), "organization", organizationId),
                questionHandler);
        return result;
    }

    private Map<Long, List<IntegrityReviewDetail.Flag>> flagsByQuestion(final UUID organizationId,
                                                                        final EvaluationEntity evaluation) {
        final Map<Long, List<IntegrityReviewDetail.Flag>> result = new HashMap<>();
        final RowCallbackHandler flagHandler = rs -> result.computeIfAbsent(rs.getLong("item_version_id"),
                version -> new ArrayList<>()).add(new IntegrityReviewDetail.Flag(rs.getObject("id", UUID.class),
                rs.getString("code"), rs.getString("severity"), rs.getString("status"), instant(rs, "created_at"),
                evidenceSequences(rs.getString("evidence"))));
        jdbc.query("SELECT id,item_version_id,code,severity,status,created_at,evidence FROM teoricos.integrity_flag "
                + "WHERE evaluation_id=:evaluation AND deleted_at IS NULL AND EXISTS "
                + "(SELECT 1 FROM teoricos.evaluation e JOIN teoricos.contents c ON c.id=e.content_id "
                + "WHERE e.id=:evaluation AND e.deleted_at IS NULL AND c.deleted_at IS NULL "
                + "AND c.organization_id=:organization) ORDER BY created_at,id",
                Map.of("evaluation", evaluation.getId(), "organization", organizationId), flagHandler);
        return result;
    }

    /**
     * Recorre la telemetría del intento en orden: las fotos van a su pregunta y los eventos de ventana, que no
     * traen pregunta, van a la última pregunta activa antes de ellos.
     * @param organizationId organization that owns the evaluation
     * @param evaluation evaluación ya autorizada
     * @param events eventos por versión de pregunta, que se completa acá
     * @param snapshots fotos del texto por versión de pregunta, que se completa acá
     */
    private void collectTelemetry(final UUID organizationId, final EvaluationEntity evaluation,
                                  final Map<Long, List<IntegrityReviewDetail.Event>> events,
                                  final Map<Long, List<IntegrityReviewDetail.Snapshot>> snapshots) {
        final Long[] active = new Long[1];
        final RowCallbackHandler telemetryHandler = rs -> {
            final Long version = rs.getObject("item_version_id", Long.class);
            if (version != null) {
                active[0] = version;
            }
            final Map<String, Object> data = jsonObject(rs.getString("data"));
            if (ANSWER_SNAPSHOT.equals(rs.getString("type"))) {
                if (version != null) {
                    snapshots.computeIfAbsent(version, key -> new ArrayList<>()).add(new IntegrityReviewDetail.Snapshot(
                            rs.getLong("seq"), instant(rs, "client_ts"), String.valueOf(data.get("text"))));
                }
            } else if (active[0] != null) {
                events.computeIfAbsent(version == null ? active[0] : version, key -> new ArrayList<>())
                        .add(new IntegrityReviewDetail.Event(rs.getLong("seq"), rs.getString("type"),
                                instant(rs, "client_ts"), data));
            }
        };
        jdbc.query("SELECT t.seq,t.type,t.client_ts,t.item_version_id,t.data "
                + "FROM teoricos.attempt_telemetry_event t JOIN teoricos.evaluation e ON e.delivery_id=t.attempt_id "
                + "JOIN teoricos.contents c ON c.id=e.content_id WHERE t.attempt_id=:attempt "
                + "AND e.id=:evaluation AND c.organization_id=:organization AND e.deleted_at IS NULL "
                + "AND c.deleted_at IS NULL AND t.deleted_at IS NULL ORDER BY t.seq",
                Map.of("attempt", evaluation.getDeliveryId(), "evaluation", evaluation.getId(),
                        "organization", organizationId), telemetryHandler);
    }

    /**
     * Las secuencias que sustentan una alerta. Una evidencia ilegible deja la alerta sin secuencias en lugar de
     * romper todo el detalle.
     * @param evidence JSON guardado de la alerta
     * @return secuencias de evidencia, o vacío si el JSON no se puede leer
     */
    private List<Long> evidenceSequences(final String evidence) {
        final List<Long> values = new ArrayList<>();
        try {
            jsonMapper.readTree(evidence).path("seqs").forEach(value -> values.add(value.longValue()));
        } catch (JacksonException ex) {
            log.warn("[HU115] Evidencia de alerta ilegible, se muestra sin secuencias");
            return List.of();
        }
        return values;
    }

    /**
     * Los datos de un evento. Un evento ilegible se muestra sin datos en lugar de romper todo el detalle.
     * @param json JSON guardado del evento
     * @return claves y valores del evento, o vacío si el JSON no se puede leer
     */
    private Map<String, Object> jsonObject(final String json) {
        final JsonNode node;
        try {
            node = jsonMapper.readTree(json);
        } catch (JacksonException ex) {
            log.warn("[HU115] Evento de telemetría ilegible, se muestra sin datos");
            return Map.of();
        }
        final Map<String, Object> values = new HashMap<>();
        node.properties().forEach(entry -> values.put(entry.getKey(), entry.getValue().isNumber()
                ? entry.getValue().numberValue() : entry.getValue().isBoolean() ? entry.getValue().booleanValue()
                : entry.getValue().isTextual() ? entry.getValue().textValue() : entry.getValue()));
        return values;
    }

    /**
     * CTE {@code attempt_numbers}: el numero de intento real del alumno en su desafio, por fecha de entrega. Se
     * numeran todas las entregas del alumno en las versiones del desafio de la organizacion (partition por
     * organizacion, desafio y alumno), ordenadas por {@code closed_at} y desempatadas por id. Cada fila se une a su
     * entrega por {@code delivery_id}; una entrega sin fecha de cierre o sin alumno no entra y su numero es 1. Va
     * antes de cualquier SELECT que la use y necesita el parametro {@code :organization}.
     *
     * <p>El numero sale de ese orden de entrega entre todas las versiones del desafio, no del attempt_number del
     * despacho.</p>
     *
     * <p>Los filtros de desafio y de curso solo acotan por desafio y por alumno, las claves de la particion: se
     * conservan todas las entregas de cada alumno que entra, asi que su numero no cambia. El curso no se filtra
     * directo sobre la CTE porque un alumno puede tener entregas de otro curso del mismo desafio que cuentan para el
     * orden.</p>
     *
     * @param byChallenge si el listado filtra por desafio ({@code :challenge})
     * @param byCohort si el listado filtra por curso ({@code :cohort})
     * @return el fragmento WITH, terminado en espacio, listo para anteponer al SELECT
     */
    private static String attemptNumbersSql(final boolean byChallenge, final boolean byCohort) {
        return "WITH attempt_numbers AS ("
                + "SELECT da.delivery_id, row_number() OVER (PARTITION BY c.organization_id, c.challenge_id, "
                + "da.student_id ORDER BY e.closed_at, e.id) attempt_ordinal "
                + "FROM teoricos.evaluation e JOIN teoricos.contents c ON c.id=e.content_id "
                + "JOIN teoricos.draft_attempt da ON da.delivery_id=e.delivery_id AND da.deleted_at IS NULL "
                + "WHERE e.deleted_at IS NULL AND c.deleted_at IS NULL AND c.organization_id=:organization "
                + "AND e.closed_at IS NOT NULL AND da.student_id IS NOT NULL "
                + (byChallenge ? "AND c.challenge_id=:challenge " : "")
                + (byCohort ? "AND da.student_id IN (SELECT d2.student_id FROM teoricos.draft_attempt d2 "
                + "JOIN teoricos.evaluation e2 ON e2.delivery_id=d2.delivery_id AND e2.deleted_at IS NULL "
                + "JOIN teoricos.contents c2 ON c2.id=e2.content_id AND c2.deleted_at IS NULL "
                + "WHERE d2.deleted_at IS NULL AND c2.organization_id=:organization "
                + "AND c2.course_cohort_id=:cohort) " : "")
                + ") ";
    }

    private static MapSqlParameterSource parameters(final String actorId, final boolean organizationAuditor,
                                                    final UUID challengeId,
                                                    final int page, final int size) {
        return new MapSqlParameterSource().addValue("actor", actorId)
                .addValue("organizationAuditor", organizationAuditor)
                .addValue("challenge", challengeId).addValue("limit", size).addValue("offset", (long) page * size);
    }

    /**
     * pgjdbc no convierte timestamptz a Instant: se lee como OffsetDateTime.
     * @param rs fila actual
     * @param column columna timestamptz
     * @return el instante, o null si la columna está vacía
     * @throws SQLException si la columna no se puede leer
     */
    private static Instant instant(final ResultSet rs, final String column) throws SQLException {
        final OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    /**
     * Rotula el intento para la vista. El numero entra ya calculado por {@link #attemptNumbersSql}: sale del orden
     * de entrega entre todas las versiones del desafio, no del attempt_number del despacho. Sin numero, Intento 1.
     *
     * @param attemptNumber el numero de intento del alumno en el desafio, o null
     * @return la etiqueta, por ejemplo "Intento 2"
     */
    private static String attemptLabel(final Integer attemptNumber) {
        return "Intento " + (attemptNumber == null ? "1" : attemptNumber);
    }

    /**
     * Lo que se lee del intento dentro de la transacción del registro de acceso.
     * @param evaluation evaluación autorizada
     * @param challengeId desafío del contenido
     * @param questions preguntas con su evidencia
     * @param studentId alumno del borrador, o vacío si no hay
     * @param snapshotsPurgedAt cuándo se vaciaron las fotos por retención (HU118), o null si se conservan
     * @param attemptOrdinal    número del intento del alumno en el desafío
     */
    private record AuditedRead(EvaluationEntity evaluation, UUID challengeId,
                               List<IntegrityReviewDetail.Question> questions, String studentId,
                               Instant snapshotsPurgedAt, Integer attemptOrdinal) {
    }
}
