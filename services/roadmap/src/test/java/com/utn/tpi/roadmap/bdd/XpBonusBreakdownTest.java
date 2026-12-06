package com.utn.tpi.roadmap.bdd;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.dtos.ProgressDtos.XpMovementView;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.RoadmapEventListener;
import com.utn.tpi.roadmap.events.lives.LiquidationReversalPayload;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.AttemptReversalService;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.MessageSource;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.support.Acknowledgment;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * #518: el XP de bono que el Motor informa en {@code resources.bonuses} queda como desglose del movimiento
 * ({@code bonus_xp}), sin cambiar el XP. Entra por el listener real, como Kafka. La reversión y la rectificación
 * lo compensan para que, por intento, el bono nunca supere el XP.
 */
@SpringBootTest
@Import(BddSpringConfiguration.FixedDoubles.class)
class XpBonusBreakdownTest {

    /** Productor del Motor, el único que Roadmap escucha en {@code challenges.events}. */
    private static final String MOTOR = "tema-03-challenges-service";

    @Autowired
    private ProgressService progressService;

    @Autowired
    private AttemptReversalService reversals;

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
    private FixedOwnershipClient ownership;

    @Autowired
    private FixedMotorCatalogClient motorCatalog;

    private RoadmapEventListener motorListener;

    private final Acknowledgment ack = () -> {
    };

    private UUID courseId;

    private UUID studentId;

    private UUID challengeId;

    private UUID nodeId;

    @BeforeEach
    void setUp() {
        motorListener = new RoadmapEventListener(progressService, objectMapper, messageSource);
        ownership.setOwner(true);
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        UUID sectionId = graphService.createSection(courseId, new SectionRequest("Bonos", 1)).id();
        nodeId = graphService.createNode(sectionId, new NodeRequest(NodeType.PRACTICAL_CHALLENGE, "Nodo", 1,
                challengeId, false, LivesPolicy.STANDARD, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null)).id();
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(courseId);
        enrollment.setStudentId(studentId);
        enrollment.setActive(true);
        enrollment.setLives(3);
        enrollment.setTotalXp(0L);
        studentCourses.save(enrollment);
    }

    @Test
    @DisplayName("el bono informado queda en el movimiento y el XP no cambia")
    void theBonusIsStoredAsABreakdownOfTheMovement() {
        UUID attempt = close(251, "\"bonuses\": [{\"type\": \"DAILY_GOAL\", \"coins\": 114.0, \"xp\": 1}]");

        XpMovementEntity closure = rows(attempt).get(0);
        assertEquals(251L, closure.getXp());
        assertEquals(1L, closure.getBonusXp());
        assertEquals(251L, totalXp());
    }

    @Test
    @DisplayName("sin bonuses el movimiento queda como antes, con bono 0")
    void withoutBonusesNothingChanges() {
        UUID attempt = close(100, null);

        assertEquals(100L, rows(attempt).get(0).getXp());
        assertEquals(0L, rows(attempt).get(0).getBonusXp());
    }

    @Test
    @DisplayName("una lista de bonos vacía tampoco guarda bono")
    void anEmptyListKeepsNoBonus() {
        UUID attempt = close(40, "\"bonuses\": []");

        assertEquals(0L, rows(attempt).get(0).getBonusXp());
    }

    @Test
    @DisplayName("el bono no supera el XP del movimiento")
    void theBonusIsBoundedByTheXp() {
        UUID tooBig = close(100, "\"bonuses\": [{\"type\": \"DAILY_GOAL\", \"coins\": 0, \"xp\": 500}]");

        assertEquals(100L, rows(tooBig).get(0).getBonusXp());
    }

    @Test
    @DisplayName("un monto de bono negativo no cuenta")
    void aNegativeBonusIsIgnored() {
        UUID negative = close(100, "\"bonuses\": [{\"type\": \"DAILY_GOAL\", \"coins\": 0, \"xp\": -5}]");

        assertEquals(0L, rows(negative).get(0).getBonusXp());
    }

    @Test
    @DisplayName("un cierre sobre un nodo ya aprobado paga 0 XP y no guarda bono")
    void aRepeatOfAPassedNodeKeepsNoBonus() {
        close(100, null);
        UUID repeat = close(80, "\"bonuses\": [{\"type\": \"DAILY_GOAL\", \"coins\": 0, \"xp\": 30}]");

        XpMovementEntity row = rows(repeat).get(0);
        assertEquals(0L, row.getXp());
        assertEquals(0L, row.getBonusXp());
    }

    @Test
    @DisplayName("la reversión compensa el bono igual que el XP")
    void aReversalGivesTheBonusBack() {
        UUID attempt = close(251, "\"bonuses\": [{\"type\": \"DAILY_GOAL\", \"coins\": 0, \"xp\": 1}]");

        reversals.reverse(UUID.randomUUID(), new LiquidationReversalPayload(studentId, courseId, attempt));

        List<XpMovementEntity> rows = rows(attempt);
        assertEquals(2, rows.size());
        assertEquals(-251L, rows.get(1).getXp());
        assertEquals(-1L, rows.get(1).getBonusXp());
        assertEquals(0L, rows.stream().mapToLong(XpMovementEntity::getBonusXp).sum());
        assertEquals(0L, totalXp());
    }

    @Test
    @DisplayName("una rectificación que baja el XP por debajo del bono lo baja con él")
    void aRectificationLowersTheBonusWithTheXp() {
        UUID attempt = close(251, "\"bonuses\": [{\"type\": \"DAILY_GOAL\", \"coins\": 0, \"xp\": 100}]");

        rectify(attempt, 50);

        List<XpMovementEntity> rows = rows(attempt);
        assertEquals(2, rows.size());
        assertEquals(50L, rows.stream().mapToLong(XpMovementEntity::getXp).sum());
        assertEquals(50L, rows.stream().mapToLong(XpMovementEntity::getBonusXp).sum());
    }

    @Test
    @DisplayName("una rectificación que deja el XP por encima del bono no lo toca")
    void aRectificationAboveTheBonusLeavesItAlone() {
        UUID attempt = close(251, "\"bonuses\": [{\"type\": \"DAILY_GOAL\", \"coins\": 0, \"xp\": 1}]");

        rectify(attempt, 200);

        List<XpMovementEntity> rows = rows(attempt);
        assertEquals(200L, rows.stream().mapToLong(XpMovementEntity::getXp).sum());
        assertEquals(1L, rows.stream().mapToLong(XpMovementEntity::getBonusXp).sum());
    }

    @Test
    @DisplayName("el historial expone bonus_xp en cada movimiento")
    void theHistoryViewExposesTheBonus() {
        UUID attempt = close(251, "\"bonuses\": [{\"type\": \"DAILY_GOAL\", \"coins\": 0, \"xp\": 1}]");

        XpMovementView view = XpMovementView.from(rows(attempt).get(0));

        assertEquals(1L, view.bonusXp());
        assertEquals(251L, view.xp());
    }

    private UUID close(long xp, String bonusesField) {
        UUID attempt = UUID.randomUUID();
        String resources = "\"xp\": " + xp + ", \"subtract_live\": false"
                + (bonusesField == null ? "" : ", " + bonusesField);
        motorListener.onChallengeClosureEvent("""
                {
                  "event_id": "%s", "event_type": "CHALLENGE_COMPLETED", "event_version": 1,
                  "timestamp": "2026-11-01T12:00:00Z", "producer": "%s",
                  "payload": {
                    "id_attempt": "%s", "id_user": "%s", "id_course": "%s", "id_node": "%s", "challenge_id": "%s",
                    "resources": {%s},
                    "result": {"status": "APPROVED", "score": 85, "max_score": 100, "attempt_number": 1,
                               "completed_at": "2026-11-01T12:00:00Z"}
                  }
                }
                """.formatted(UUID.randomUUID(), MOTOR, attempt, studentId, courseId, nodeId, challengeId,
                resources), ack);
        return attempt;
    }

    private void rectify(UUID attempt, long targetXp) {
        motorListener.onChallengeClosureEvent("""
                {
                  "event_id": "%s", "event_type": "CHALLENGE_RESULT_RECTIFIED", "event_version": 1,
                  "timestamp": "2026-11-01T13:00:00Z", "producer": "%s",
                  "payload": {
                    "id_attempt": "%s", "id_user": "%s", "id_course": "%s", "challenge_id": "%s",
                    "result_revision": 2, "previous_result_revision": 1, "status": "APPROVED",
                    "score": 95, "max_score": 100, "target_experience": %d
                  }
                }
                """.formatted(UUID.randomUUID(), MOTOR, attempt, studentId, courseId, challengeId, targetXp), ack);
    }

    private List<XpMovementEntity> rows(UUID attempt) {
        return movements.findByAttemptIdOrderByResultRevisionAsc(attempt);
    }

    private long totalXp() {
        return studentCourses.findByCourseCohortIdAndStudentId(courseId, studentId).orElseThrow().getTotalXp();
    }
}
