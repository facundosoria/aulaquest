package com.utn.tpi.roadmap.bdd;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.RoadmapEventListener;
import com.utn.tpi.roadmap.events.lives.AccountingEventsListener;
import com.utn.tpi.roadmap.events.lives.LiquidationReversalHandler;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.BadgeEvaluator;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.services.RecoveryPendingService;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.TestOrganization;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.support.Acknowledgment;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pasos BDD de la reversión de un intento (#391). Entra por los dos listeners
 * reales, como Kafka, y verifica las tablas con SQL directo.
 */
public class AttemptReversalBddSteps {

    /** Productor del Motor, el único que Roadmap escucha en {@code challenges.events}. */
    private static final String MOTOR = "tema-03-challenges-service";

    /** Filas de reversión del intento. */
    private static final String COUNT_REVERSALS =
            "SELECT COUNT(*) FROM xp_movement WHERE id_attempt = ? AND status = 'REVERSED'";

    @Autowired
    private ProgressService progressService;

    @Autowired
    private LiquidationReversalHandler liquidationReversals;

    @Autowired
    private RecoveryPendingService recoveryPendingService;

    @Autowired
    private BadgeEvaluator badgeEvaluator;

    @Autowired
    private GraphService graphService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MessageSource messageSource;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private XpMovementRepository movements;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** Dobles compartidos: se resetean por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Dobles compartidos: se resetean por escenario. */
    @Autowired
    private FixedMotorCatalogClient motorCatalog;

    /** Consumidor de {@code challenges.events}. */
    private RoadmapEventListener motorListener;

    /** Consumidor de {@code accounting.events}. */
    private AccountingEventsListener accountingListener;

    /** Confirmación manual: en pasos directos el error handler no corre. */
    private final Acknowledgment ack = () -> {
    };

    private UUID courseId;
    private UUID studentId;
    private UUID challengeId;
    private UUID nodeId;
    private UUID attemptId;
    private Exception lastException;

    /** Arma los listeners y un estado aislado para cada escenario. */
    @Before
    public void setUp() {
        motorListener = new RoadmapEventListener(progressService, objectMapper, messageSource);
        accountingListener = new AccountingEventsListener(recoveryPendingService, badgeEvaluator, objectMapper,
                liquidationReversals);
        ownership.setOwner(true);
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        attemptId = UUID.randomUUID();
        lastException = null;
    }

    /**
     * Inscribe un alumno y le cierra un intento aprobado.
     * @param xp XP del intento
     */
    @Dado("un alumno con un intento aprobado de {long} XP")
    public void studentWithApprovedAttempt(long xp) {
        UUID sectionId = graphService.createSection(courseId, new SectionRequest("BDD Reversión", 1)).id();
        nodeId = graphService.createNode(sectionId, new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "Nodo Desafío", 1,
                challengeId, false, LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null)).id();
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(courseId);
        enrollment.setStudentId(studentId);
        enrollment.setActive(true);
        enrollment.setLives(3);
        enrollment.setTotalXp(0L);
        studentCourses.save(enrollment);
        motorListener.onChallengeClosureEvent(closureJson(attemptId, xp), ack);
    }

    /** Accounting aplicó la reversión antes de la acción del escenario. */
    @Dado("Accounting confirmó la reversión del intento")
    public void accountingConfirmed() {
        accountingListener.onMessage(accountingJson("LIQUIDATION_REVERSED", attemptId, null), ack);
    }

    /** Accounting aplica la reversión. */
    @Cuando("Accounting confirma la reversión del intento")
    public void accountingConfirms() {
        accountingConfirmed();
    }

    /**
     * Accounting rechaza la reversión.
     * @param reason motivo del rechazo
     */
    @Cuando("Accounting rechaza la reversión con motivo {string}")
    public void accountingRejects(String reason) {
        accountingListener.onMessage(accountingJson("LIQUIDATION_REVERSAL_REJECTED", attemptId, reason), ack);
    }

    /** Accounting responde por un intento sin filas en el ledger. */
    @Cuando("Accounting confirma la reversión de un intento que Roadmap no registró")
    public void accountingConfirmsUnknownAttempt() {
        try {
            accountingListener.onMessage(accountingJson("LIQUIDATION_REVERSED", UUID.randomUUID(), null), ack);
        } catch (NonRetryableEventException ex) {
            lastException = ex;
        }
    }

    /** Motor publica el pedido, que todavía puede rechazarse. */
    @Cuando("el motor pide la reversión del intento")
    public void motorRequestsReversal() {
        String request = closureJson(attemptId, 250).replace("CHALLENGE_COMPLETED", "CHALLENGE_REVERSED");
        motorListener.onChallengeClosureEvent(request, ack);
    }

    /**
     * Motor rectifica el intento con la misma revisión que usó la reversión.
     * @param xp XP total vigente
     * @param revision revisión de la rectificación
     */
    @Cuando("el motor rectifica el intento a {long} XP con revisión {int}")
    public void motorRectifies(long xp, int revision) {
        motorListener.onChallengeClosureEvent("""
                {
                  "event_id": "%s", "event_type": "CHALLENGE_RESULT_RECTIFIED", "event_version": 1,
                  "timestamp": "2026-11-01T13:00:00Z", "producer": "%s",
                  "payload": {
                    "id_attempt": "%s", "id_user": "%s", "id_course": "%s", "challenge_id": "%s",
                    "result_revision": %d, "previous_result_revision": %d, "status": "APPROVED",
                    "score": 95, "max_score": 100, "target_experience": %d
                  }
                }
                """.formatted(UUID.randomUUID(), MOTOR, attemptId, studentId, courseId, challengeId, revision,
                revision - 1, xp), ack);
    }

    /**
     * El alumno cierra otro intento en el nodo que quedó completado.
     * @param xp XP que informa Motor
     */
    @Cuando("el alumno aprueba otro intento del mismo nodo con {long} XP")
    public void studentApprovesAnotherAttempt(long xp) {
        motorListener.onChallengeClosureEvent(closureJson(UUID.randomUUID(), xp), ack);
    }

    /**
     * Comprueba {@code total_xp}.
     * @param expected saldo esperado
     */
    @Entonces("el saldo de XP del alumno es {long}")
    public void totalXpIs(long expected) {
        assertEquals(expected, jdbcTemplate.queryForObject(
                "SELECT total_xp FROM student_course WHERE course_cohort_id = ? AND student_id = ?",
                Long.class, courseId, studentId));
    }

    /**
     * Comprueba la fila compensatoria.
     * @param xp XP de la fila
     * @param revision revisión de la fila
     */
    @Entonces("el intento tiene una fila REVERSED de {long} XP con revisión {int} y sin nota")
    public void reversalRowIs(long xp, int revision) {
        XpMovementEntity reversal = reversalRow();
        assertEquals(xp, reversal.getXp());
        assertEquals(revision, reversal.getResultRevision());
        assertEquals(0L, reversal.getTargetExperience());
        assertNull(reversal.getScore());
    }

    /**
     * Cuenta las filas de reversión.
     * @param expected filas esperadas
     */
    @Entonces("el intento tiene {long} filas REVERSED")
    public void reversalRowsAre(long expected) {
        assertEquals(expected, jdbcTemplate.queryForObject(COUNT_REVERSALS, Long.class, attemptId));
    }

    /**
     * Cuenta todas las filas del intento.
     * @param expected filas esperadas
     */
    @Entonces("el intento tiene {long} filas en el ledger")
    public void attemptRowsAre(long expected) {
        assertEquals(expected, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM xp_movement WHERE id_attempt = ?", Long.class, attemptId));
    }

    /** La reversión no revoca el nodo. */
    @Entonces("el nodo del intento sigue completado")
    public void nodeStaysCompleted() {
        assertEquals(1L, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM completed_node WHERE student_id = ? AND node_id = ?",
                Long.class, studentId, nodeId));
    }

    /** La nota revertida no entra al promedio que desempata el ranking. */
    @Entonces("el alumno no tiene notas para el desempate del ranking")
    public void studentHasNoRankingScores() {
        UUID roadmapId = jdbcTemplate.queryForObject(
                "SELECT roadmap_id FROM xp_movement WHERE id_attempt = ? AND result_revision = 1",
                UUID.class, attemptId);
        List<Object[]> scores = movements.findAverageBestScoresByStudentForOrganization(List.of(roadmapId),
                TestOrganization.ID);
        assertTrue(scores.stream().noneMatch(row -> studentId.toString().equals(row[0])));
    }

    /** Lo que no se puede conciliar sube al error handler de Kafka. */
    @Entonces("el evento se rechaza para la DLT")
    public void eventIsRejectedForTheDlt() {
        assertInstanceOf(NonRetryableEventException.class, lastException);
    }

    private XpMovementEntity reversalRow() {
        return movements.findByAttemptIdOrderByResultRevisionAsc(attemptId).stream()
                .filter(XpMovementEntity::isReversal).findFirst().orElseThrow();
    }

    private String closureJson(UUID attempt, long xp) {
        return """
                {
                  "event_id": "%s", "event_type": "CHALLENGE_COMPLETED", "event_version": 1,
                  "timestamp": "2026-11-01T12:00:00Z", "producer": "%s",
                  "payload": {
                    "id_attempt": "%s", "id_user": "%s", "id_course": "%s", "id_node": "%s", "challenge_id": "%s",
                    "resources": {"xp": %d, "subtract_live": false},
                    "result": {"status": "APPROVED", "score": 85, "max_score": 100, "attempt_number": 1,
                               "completed_at": "2026-11-01T12:00:00Z"}
                  }
                }
                """.formatted(UUID.randomUUID(), MOTOR, attempt, studentId, courseId, nodeId, challengeId, xp);
    }

    private String accountingJson(String eventType, UUID attempt, String reason) {
        String reasonField = reason == null ? "" : ", \"reason\": \"" + reason + "\"";
        return """
                {
                  "event_id": "%s", "event_type": "%s", "event_version": 1,
                  "timestamp": "2026-11-01T14:00:00Z", "producer": "tema-08-accounting",
                  "payload": {"correlation_id": "%s", "student_id": "%s", "course_id": "%s", "attempt_id": "%s"%s}
                }
                """.formatted(UUID.randomUUID(), eventType, UUID.randomUUID(), studentId, courseId, attempt,
                reasonField);
    }
}
