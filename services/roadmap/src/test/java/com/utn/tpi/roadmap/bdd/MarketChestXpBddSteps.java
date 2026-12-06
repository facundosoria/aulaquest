package com.utn.tpi.roadmap.bdd;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.tpi.roadmap.dtos.ProgressDtos.XpMovementView;
import com.utn.tpi.roadmap.entities.CompletedNodeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.market.MarketEventsListener;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeType;
import com.utn.tpi.roadmap.models.NodeType;
import com.utn.tpi.roadmap.repositories.BadgeAwardRepository;
import com.utn.tpi.roadmap.repositories.BadgeRepository;
import com.utn.tpi.roadmap.repositories.CompletedNodeRepository;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import com.utn.tpi.roadmap.services.ChestXpCreditService;
import com.utn.tpi.roadmap.services.XpHistoryService;
import com.utn.tpi.roadmap.support.FixedMotorCatalogClient;
import com.utn.tpi.roadmap.support.FixedOwnershipClient;
import com.utn.tpi.roadmap.support.InventoryHttpScenario;
import com.utn.tpi.roadmap.support.TestOrganization;
import io.cucumber.java.Before;
import io.cucumber.java.es.Cuando;
import io.cucumber.java.es.Dado;
import io.cucumber.java.es.Entonces;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.MessageSource;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.utn.tpi.roadmap.support.ChestXpFixtures.CHEST_XP_CREDIT;
import static com.utn.tpi.roadmap.support.ChestXpFixtures.creditEvent;
import static com.utn.tpi.roadmap.support.ChestXpFixtures.creditPayloadJson;
import static com.utn.tpi.roadmap.support.ChestXpFixtures.envelope;
import static com.utn.tpi.roadmap.support.ChestXpFixtures.newBadge;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup;

/**
 * Pasos BDD del XP de cofre de Mercado (#476, DEC-033). El evento entra por el
 * listener real de {@code market.events}, como lo entregaría Kafka; el profesor
 * arma las reglas de la sección por la API y el desbloqueo se verifica en el gate
 * del Motor y en el avance del alumno.
 */
public class MarketChestXpBddSteps {

    /** Movimientos de cofre de la cohorte del escenario. */
    private static final String COUNT_CHEST_ROWS = "SELECT COUNT(*) FROM xp_movement WHERE course_cohort_id = ?"
            + " AND source_type = 'MARKET_CHEST'";

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ChestXpCreditService chestXpCredits;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MessageSource messageSource;

    @Autowired
    private StudentCourseRepository studentCourses;

    @Autowired
    private CompletedNodeRepository completedNodes;

    @Autowired
    private XpMovementRepository movements;

    @Autowired
    private XpHistoryService xpHistory;

    @Autowired
    private BadgeRepository badges;

    @Autowired
    private BadgeAwardRepository awards;

    @Autowired
    private JdbcTemplate jdbc;

    /** Dobles compartidos: se resetean por escenario. */
    @Autowired
    private FixedOwnershipClient ownership;

    /** Dobles compartidos: se resetean por escenario. */
    @Autowired
    private FixedMotorCatalogClient motorCatalog;

    /** Accounting guionado, con vidas de sobra para el gate. */
    @Autowired
    private InventoryHttpScenario inventory;

    /** Consumidor de {@code market.events}. */
    private MarketEventsListener listener;

    /** Altas y consultas del profesor y del Motor. */
    private GateReglasBddHttp http;

    /** Confirmación manual: en pasos directos el error handler no corre. */
    private final Acknowledgment ack = () -> {
    };

    private UUID courseId;
    private UUID studentId;
    private UUID professorId;
    private UUID firstSectionNode;
    private UUID secondSectionNode;
    private UUID badgeId;
    private String lastEvent;
    private Exception lastException;

    /** Cohorte, alumno y dobles aislados por escenario. */
    @Before
    public void setUp() {
        courseId = UUID.randomUUID();
        studentId = UUID.randomUUID();
        professorId = UUID.randomUUID();
        listener = new MarketEventsListener(chestXpCredits, objectMapper, messageSource);
        http = new GateReglasBddHttp(webAppContextSetup(context).apply(springSecurity()).build(), courseId,
                professorId);
        ownership.setOwner(true);
        motorCatalog.setMode(FixedMotorCatalogClient.Mode.PUBLISHED);
        motorCatalog.setOwner(professorId);
        inventory.reset();
        lastEvent = null;
        lastException = null;
    }

    /**
     * El profesor arma dos unidades: la 2 exige la 1 y un mínimo de XP.
     * @param minXp XP mínimo de la sección 2
     * @throws Exception si falla una llamada a la API
     */
    @Dado("un curso con la sección 1 y una sección 2 que exige la sección 1 y {long} XP como mínimo")
    public void courseWithXpGatedSection(long minXp) throws Exception {
        UUID first = http.createSection("Cofre 1", 1);
        firstSectionNode = newChallenge(first);
        UUID second = http.createSection("Cofre 2", 2);
        secondSectionNode = newChallenge(second);
        String body = "{\"rule\":{\"op\":\"AND\",\"min_xp\":" + minXp + ",\"operands\":[{\"element_id\":\""
                + first + "\"}]}}";
        http.patchSectionRules(second, body).andExpect(status().isOk());
    }

    /**
     * Matrícula activa; va después de las reglas, que congelan lo ya alcanzado.
     * @param totalXp XP inicial del alumno
     */
    @Dado("un alumno matriculado en el curso con {long} XP")
    public void enrolledStudent(long totalXp) {
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(courseId);
        enrollment.setStudentId(studentId);
        enrollment.setActive(true);
        enrollment.setTotalXp(totalXp);
        studentCourses.save(enrollment);
    }

    /** El alumno superó el desafío obligatorio de la sección 1. */
    @Dado("el alumno ya superó la sección 1")
    public void studentPassedFirstSection() {
        completedNodes.save(CompletedNodeEntity.builder().studentId(studentId).nodeId(firstSectionNode).build());
    }

    /**
     * Insignia de umbral del docente.
     * @param minXp umbral
     */
    @Dado("el curso tiene una insignia de {int} XP como mínimo")
    public void minXpBadge(int minXp) {
        badgeId = badges.save(newBadge(courseId, BadgeType.CROSS_CUTTING, BadgeCriterion.MIN_XP, minXp)).getId();
    }

    /** Insignia de nodo que el alumno cumpliría al superar la sección 1. */
    @Dado("el curso tiene una insignia por completar un nodo obligatorio")
    public void mandatoryNodeBadge() {
        badgeId = badges.save(newBadge(courseId, BadgeType.CROSS_CUTTING, BadgeCriterion.SPECIFIC_MANDATORY_NODE, null))
                .getId();
    }

    /**
     * Mercado publica el pedido de XP de un cofre ya cobrado.
     * @param xp XP del premio
     * @param orderId orden de Mercado
     */
    @Dado("Mercado acredita {long} XP de cofre por la orden {string}")
    public void marketCredits(long xp, String orderId) {
        lastEvent = creditEvent(UUID.randomUUID(), studentId, courseId, orderId, xp);
        deliver(lastEvent);
    }

    /** Kafka entrega otra vez el mismo mensaje, con el mismo {@code event_id}. */
    @Cuando("Kafka vuelve a entregar el mismo evento")
    public void kafkaRedelivers() {
        deliver(lastEvent);
    }

    /** Pedido de XP para un alumno que no tiene matrícula en la cohorte. */
    @Cuando("Mercado acredita 150 XP de cofre a un alumno que no está matriculado")
    public void marketCreditsAStranger() {
        deliver(creditEvent(UUID.randomUUID(), UUID.randomUUID(), courseId, UUID.randomUUID().toString(), 150L));
    }

    /**
     * Un pedido de XP de cofre firmado por un emisor que no es Mercado.
     * @param producer emisor que declara el sobre
     * @param xp XP pedido
     * @param orderId orden informada
     */
    @Cuando("el servicio {string} publica un CHEST_XP_CREDIT de {long} XP por la orden {string}")
    public void anotherServicePublishesACredit(String producer, long xp, String orderId) {
        deliver(envelope(UUID.randomUUID(), CHEST_XP_CREDIT, producer,
                creditPayloadJson(studentId, courseId, orderId, Long.toString(xp))));
    }

    /**
     * Otro evento del tópico de Mercado.
     * @param eventType tipo publicado
     */
    @Cuando("Mercado publica un evento {string}")
    public void marketPublishes(String eventType) {
        deliver(envelope(UUID.randomUUID(), eventType, "{\"student_id\":\"" + studentId + "\",\"course_id\":\""
                + courseId + "\",\"amount\":500}"));
    }

    /**
     * XP que llega por cierres del Motor, que sí es avance académico.
     * @param xp XP sumado
     */
    @Cuando("el alumno suma {long} XP en desafíos")
    public void studentEarnsChallengeXp(long xp) {
        StudentCourseEntity enrollment = enrollment();
        enrollment.setTotalXp(enrollment.getTotalXp() + xp);
        studentCourses.save(enrollment);
    }

    /**
     * Comprueba {@code total_xp}.
     * @param expected saldo esperado
     */
    @Entonces("el saldo de XP del alumno en el curso es {long}")
    public void totalXpIs(long expected) {
        assertEquals(expected, enrollment().getTotalXp());
    }

    /**
     * Cuenta los movimientos de cofre de una orden.
     * @param expected filas esperadas
     * @param orderId orden de Mercado
     */
    @Entonces("el ledger tiene {long} movimiento de cofre por la orden {string}")
    public void chestRowsForOrder(long expected, String orderId) {
        assertEquals(expected, jdbc.queryForObject(COUNT_CHEST_ROWS + " AND reference_id = ?", Long.class,
                courseId, orderId));
    }

    /** No quedó ninguna fila de cofre en la cohorte. */
    @Entonces("el ledger no tiene movimientos de cofre")
    public void noChestRows() {
        assertEquals(0L, jdbc.queryForObject(COUNT_CHEST_ROWS, Long.class, courseId));
    }

    /**
     * El historial que consume el front distingue el cofre.
     * @param sourceType origen esperado
     * @param orderId orden esperada
     */
    @Entonces("el historial de XP muestra el movimiento como {string} con la orden {string}")
    public void historyShowsTheChest(String sourceType, String orderId) {
        List<XpMovementView> history = xpHistory.historyOf(courseId, studentId, PageRequest.of(0, 10)).getContent();
        assertEquals(1, history.size());
        assertEquals(sourceType, history.getFirst().sourceType().name());
        assertEquals(orderId, history.getFirst().referenceId());
        assertNull(history.getFirst().challengeId());
    }

    /** El premio dejó cumplida la insignia de umbral. */
    @Entonces("el alumno tiene la insignia de XP mínimo")
    public void hasTheThresholdBadge() {
        assertTrue(ownsBadge());
    }

    /** El premio no alcanzó el umbral. */
    @Entonces("el alumno no tiene la insignia de XP mínimo")
    public void lacksTheThresholdBadge() {
        assertFalse(ownsBadge());
    }

    /** El XP de cofre no evalúa insignias de nodo. */
    @Entonces("el alumno no tiene la insignia del nodo obligatorio")
    public void lacksTheNodeBadge() {
        assertFalse(ownsBadge());
    }

    /**
     * Gate y avance bloquean la sección 2 por su requisito de unidad.
     * @throws Exception si falla una consulta
     */
    @Entonces("la sección 2 sigue bloqueada para el alumno")
    public void secondSectionStaysLocked() throws Exception {
        Map<String, Object> gate = http.gate(studentId, secondSectionNode);
        Map<String, Object> progress = http.progressOf(studentId, secondSectionNode);
        assertEquals(false, gate.get("eligible"));
        assertEquals("unit_prerequisite_pending", gate.get("reason"));
        assertEquals("locked", progress.get("status"));
    }

    /**
     * Gate y avance habilitan la sección 2.
     * @throws Exception si falla una consulta
     */
    @Entonces("la sección 2 queda habilitada para el alumno")
    public void secondSectionIsEnabled() throws Exception {
        assertEquals(true, http.gate(studentId, secondSectionNode).get("eligible"));
        assertEquals("enabled", http.progressOf(studentId, secondSectionNode).get("status"));
    }

    /** Comprar no es estudiar: el resumen de la cohorte no lo cuenta como activo. */
    @Entonces("el alumno no figura como activo en la cohorte")
    public void studentIsNotActive() {
        Instant since = Instant.now().minus(Duration.ofDays(1));
        assertFalse(movements.findStudentIdsWithMovementSince(courseId, since).contains(studentId));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM daily_activity WHERE student_id = ?",
                Long.class, studentId));
    }

    /**
     * El gráfico de XP diario sí incluye el premio, como {@code total_xp}.
     * @param expected XP esperado en la ventana de hoy
     */
    @Entonces("el XP diario del alumno de hoy es {long}")
    public void dailyXpIs(long expected) {
        Instant now = Instant.now();
        long total = movements.findStudentDailyXp(courseId, studentId, now.minus(Duration.ofDays(1)),
                        now.plus(Duration.ofDays(1)), "UTC", TestOrganization.ID).stream()
                .mapToLong(row -> ((Number) row[1]).longValue()).sum();
        assertEquals(expected, total);
    }

    /** Lo que no se puede asentar sube al error handler de Kafka, que lo manda a la DLT. */
    @Entonces("el evento de Mercado se rechaza para la DLT")
    public void eventIsRejectedForTheDlt() {
        assertInstanceOf(NonRetryableEventException.class, lastException);
    }

    private void deliver(String json) {
        try {
            listener.onMessage(json, ack);
        } catch (NonRetryableEventException ex) {
            lastException = ex;
        }
    }

    private UUID newChallenge(UUID section) throws Exception {
        UUID challengeId = UUID.randomUUID();
        motorCatalog.publish(challengeId, NodeType.PRACTICAL_CHALLENGE, professorId);
        return http.createChallenge(section, 1, challengeId);
    }

    private StudentCourseEntity enrollment() {
        return studentCourses.findByCourseCohortIdAndStudentId(courseId, studentId).orElseThrow();
    }

    private boolean ownsBadge() {
        return awards.findBadgeIdsIncludingDeleted(courseId, studentId, TestOrganization.ID)
                .contains(badgeId.toString());
    }
}
