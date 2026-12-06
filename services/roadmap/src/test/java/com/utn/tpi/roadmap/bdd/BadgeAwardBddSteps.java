package com.utn.tpi.roadmap.bdd;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.GraphDtos.NodeRequest;
import com.utn.tpi.roadmap.dtos.GraphDtos.SectionRequest;
import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.events.RoadmapEventListener;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.models.LivesPolicy;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.services.GraphService;
import com.utn.tpi.roadmap.services.ProgressService;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.support.Acknowledgment;

import java.util.UUID;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pasos BDD de otorgamiento de insignias (HU-21, T-21.4). Los cierres entran por
 * el listener real del evento del Motor, como en producción, sin broker.
 * Las verificaciones van por SQL directo.
 */
public class BadgeAwardBddSteps {

    /** Procesa el resultado del Motor. */
    @Autowired
    private ProgressService progressService;

    /** Mapper del listener. */
    @Autowired
    private ObjectMapper objectMapper;

    /** Textos del listener. */
    @Autowired
    private MessageSource messageSource;

    /** Alta de la sección y sus desafíos. */
    @Autowired
    private GraphService graphService;

    /** Catálogo del Motor sin red: valida los desafíos al darlos de alta. */
    @Autowired
    private FixedMotorCatalogClient motorCatalog;

    /** Matrículas. */
    @Autowired
    private StudentCourseRepository studentCourses;

    /** Catálogo de insignias. */
    @Autowired
    private BadgeRepository badges;

    /** Verificaciones por SQL. */
    @Autowired
    private JdbcTemplate jdbc;

    /** Listener real del evento del Motor. */
    private RoadmapEventListener listener;

    /** Confirmación manual: en pasos directos el error handler no corre. */
    private final Acknowledgment ack = () -> {
    };

    /** Curso aislado del escenario. */
    private UUID courseId;

    /** Alumno del escenario. */
    private UUID studentId;

    /** Desafío del primer nodo de la sección. */
    private UUID firstChallenge;

    /** Desafío del último nodo de la sección. */
    private UUID lastChallenge;

    /** Insignia del escenario. */
    private UUID badgeId;

    /** Prepara un curso y un alumno nuevos por escenario. */
    @Before
    public void setUp() {
        listener = new RoadmapEventListener(progressService, objectMapper, messageSource);
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        firstChallenge = UUID.randomUUID();
        lastChallenge = UUID.randomUUID();
        badgeId = null;
    }

    /**
     * Insignia del profesor que se gana al llegar a un XP mínimo.
     * @param minXp XP mínimo
     */
    @Dado("una insignia de XP mínimo {int} en el curso")
    public void minXpBadge(int minXp) {
        badgeId = badge(BadgeCriterion.MIN_XP, minXp);
    }

    /** Insignia del profesor que se gana al completar una sección en un día. */
    @Dado("una insignia de sección en un día en el curso")
    public void sectionInOneDayBadge() {
        badgeId = badge(BadgeCriterion.SECTION_IN_ONE_DAY, null);
    }

    /**
     * Arma una sección con dos desafíos e inscribe al alumno con XP acumulado.
     * @param xp XP inicial del alumno
     */
    @Dado("un alumno del curso con {int} XP")
    public void studentWithXp(int xp) {
        UUID sectionId = graphService.createSection(courseId, new SectionRequest("Unidad 1", 1)).id();
        graphService.createNode(sectionId, new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"Desafío 1",1,firstChallenge,true,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null));
        graphService.createNode(sectionId, new NodeRequest(NodeType.PRACTICAL_CHALLENGE,"Desafío 2",2,lastChallenge,true,LivesPolicy.STANDARD,null,null,null,null,null,null,null,null,null,null,null,null,null,null,null, null, null, null));
        StudentCourseEntity state = new StudentCourseEntity();
        state.setCourseCohortId(courseId);
        state.setStudentId(studentId);
        state.setActive(true);
        state.setLives(3);
        state.setTotalXp(xp);
        studentCourses.save(state);
    }

    /** El Motor ya cerró aprobado el primer desafío de la sección. */
    @Dado("el alumno ya superó hoy el primer desafío de la sección")
    public void firstChallengeAlreadyPassed() {
        passed(UUID.randomUUID(), firstChallenge, 10);
    }

    /**
     * El Motor cierra aprobado el primer desafío.
     * @param xp XP del intento
     */
    @Cuando("el motor informa que superó un desafío de {int} XP")
    public void passesChallenge(int xp) {
        passed(UUID.randomUUID(), firstChallenge, xp);
    }

    /**
     * El Motor reenvía el mismo cierre (replay).
     * @param times veces que llega el mismo evento
     * @param xp XP del intento
     */
    @Cuando("el motor informa {int} veces el mismo cierre de un desafío de {int} XP")
    public void sameClosureSeveralTimes(int times, int xp) {
        UUID eventId = UUID.randomUUID();
        for (int i = 0; i < times; i++) {
            passed(eventId, firstChallenge, xp);
        }
    }

    /** El Motor cierra aprobado el último desafío de la sección. */
    @Cuando("el motor informa que superó el último desafío de la sección")
    public void passesLastChallenge() {
        passed(UUID.randomUUID(), lastChallenge, 10);
    }

    /** Verifica el otorgamiento. */
    @Entonces("el alumno recibe la insignia")
    public void receivesBadge() {
        assertEquals(1, awards());
    }

    /** Verifica que el replay no duplicó el otorgamiento. */
    @Entonces("el alumno tiene la insignia una sola vez")
    public void hasBadgeOnce() {
        assertEquals(1, awards());
    }

    /** Verifica que el aviso al resto del sistema salió una vez. */
    @Entonces("se avisa BADGE_AWARDED una sola vez")
    public void badgeAwardedOnce() {
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE event_type = 'BADGE_AWARDED' "
                + "AND aggregate_id = ? AND course_cohort_id = ?", Integer.class, badgeId, courseId));
    }

    /**
     * Otorgamientos de la insignia del escenario al alumno.
     * @return cantidad de filas en badge_award
     */
    private int awards() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM badge_award WHERE badge_id = ? AND student_id = ? "
                + "AND course_cohort_id = ?", Integer.class, badgeId, studentId, courseId);
    }

    /**
     * Crea una insignia del profesor en el curso del escenario.
     * @param criterion criterio
     * @param value valor del criterio, si lo pide
     * @return id de la insignia
     */
    private UUID badge(BadgeCriterion criterion, Integer value) {
        BadgeEntity badge = new BadgeEntity();
        badge.setOrigin(BadgeOrigin.TEACHER);
        badge.setCourseCohortId(courseId);
        badge.setType(BadgeType.CROSS_CUTTING);
        badge.setName("Insignia-" + UUID.randomUUID());
        badge.setCriterion(criterion);
        badge.setCriterionValue(value);
        badge.setIconCode("generic_star");
        return badges.saveAndFlush(badge).getId();
    }

    /**
     * Entrega al listener un cierre aprobado del Motor.
     * @param eventId id del evento (repetirlo simula un replay)
     * @param challengeId desafío cerrado
     * @param xp XP del intento
     */
    private void passed(UUID eventId, UUID challengeId, long xp) {
        listener.onChallengeClosureEvent(closureJson(eventId, challengeId, xp), ack);
    }

    /**
     * Evento CHALLENGE_COMPLETED aprobado, con la forma del contrato del Motor.
     * @param eventId id del evento
     * @param challengeId desafío cerrado
     * @param xp XP del intento
     * @return el JSON del evento
     */
    private String closureJson(UUID eventId, UUID challengeId, long xp) {
        return """
                {
                  "event_id": "%s", "event_type": "CHALLENGE_COMPLETED", "event_version": 1,
                  "timestamp": "2026-09-24T12:00:00Z", "producer": "tema-03-challenges-service",
                  "payload": {
                    "id_attempt": "%s", "id_user": "%s", "id_course": "%s", "challenge_id": "%s",
                    "resources": {"xp": %d, "subtract_live": %s},
                    "result": {"status": "%s", "score": 85, "attempt_number": 1, "completed_at": %s}
                  }
                }
                """.formatted(eventId, UUID.nameUUIDFromBytes(eventId.toString().getBytes(StandardCharsets.UTF_8)),
                        studentId, courseId, challengeId, xp, false, "APPROVED", "\"2026-09-24T12:00:00Z\"");
    }
}
