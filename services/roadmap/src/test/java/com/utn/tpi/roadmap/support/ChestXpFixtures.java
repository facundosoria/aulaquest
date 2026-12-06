package com.utn.tpi.roadmap.support;

import com.utn.tpi.roadmap.entities.BadgeEntity;
import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.events.market.ChestXpCreditPayload;
import com.utn.tpi.roadmap.models.BadgeCriterion;
import com.utn.tpi.roadmap.models.BadgeOrigin;
import com.utn.tpi.roadmap.models.BadgeType;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.UUID;

/**
 * Datos de prueba del XP de cofre de Mercado (#476): el sobre de
 * {@code market.events} con el contrato propuesto en la issue, el payload ya
 * tipado, matrículas e insignias de umbral.
 */
public final class ChestXpFixtures {

    /** Productor que declara Mercado en el sobre. */
    public static final String MARKET_PRODUCER = "market-service";

    /** Tipo del pedido de XP de cofre. */
    public static final String CHEST_XP_CREDIT = "CHEST_XP_CREDIT";

    private ChestXpFixtures() {
    }

    /**
     * Sobre canónico de {@code market.events} con un payload ya serializado.
     * @param eventId identidad del evento
     * @param eventType tipo del evento
     * @param payloadJson payload en JSON
     * @return el mensaje tal como llega del bus
     */
    public static String envelope(UUID eventId, String eventType, String payloadJson) {
        return envelope(eventId, eventType, MARKET_PRODUCER, payloadJson);
    }

    /**
     * Sobre canónico de {@code market.events} firmado por otro emisor, para probar
     * que solo Mercado puede acreditar XP.
     * @param eventId identidad del evento
     * @param eventType tipo del evento
     * @param producer emisor que declara el sobre
     * @param payloadJson payload en JSON
     * @return el mensaje tal como llega del bus
     */
    public static String envelope(UUID eventId, String eventType, String producer, String payloadJson) {
        return """
                {"event_id": "%s", "event_type": "%s", "event_version": 1,
                 "timestamp": "2026-11-16T12:00:00Z", "producer": "%s",
                 "organization_id": "%s", "payload": %s}
                """.formatted(eventId, eventType, producer, TestOrganization.ID, payloadJson);
    }

    /**
     * Pedido de XP de cofre válido.
     * @param eventId identidad del evento
     * @param studentId alumno que compró
     * @param courseId cohorte de la orden
     * @param orderId orden de Mercado
     * @param amount XP del premio
     * @return el mensaje completo
     */
    public static String creditEvent(UUID eventId, UUID studentId, UUID courseId, String orderId, long amount) {
        return envelope(eventId, CHEST_XP_CREDIT, creditPayloadJson(studentId, courseId, orderId,
                Long.toString(amount)));
    }

    /**
     * Payload de {@code CHEST_XP_CREDIT} con el XP como literal JSON, para probar
     * valores mal tipados ({@code "150"}, {@code 150.5}, {@code null}).
     * @param studentId alumno
     * @param courseId cohorte
     * @param orderId orden
     * @param amountLiteral XP tal como se escribe en el JSON
     * @return el payload serializado
     */
    public static String creditPayloadJson(UUID studentId, UUID courseId, String orderId, String amountLiteral) {
        return """
                {"student_id": "%s", "course_id": "%s", "order_id": "%s", "amount": %s}
                """.formatted(studentId, courseId, orderId, amountLiteral);
    }

    /**
     * Payload ya tipado, como lo recibe el servicio.
     * @param studentId alumno
     * @param courseId cohorte
     * @param orderId orden
     * @param amount XP del premio
     * @return el payload
     */
    public static ChestXpCreditPayload credit(UUID studentId, UUID courseId, String orderId, long amount) {
        return new ChestXpCreditPayload(studentId, courseId, orderId, amount);
    }

    /**
     * Matrícula activa con el XP dado.
     * @param courseId cohorte
     * @param studentId alumno
     * @param totalXp XP del curso
     * @return la matrícula sin persistir
     */
    public static StudentCourseEntity enrollment(UUID courseId, UUID studentId, long totalXp) {
        StudentCourseEntity enrollment = new StudentCourseEntity();
        enrollment.setCourseCohortId(courseId);
        enrollment.setStudentId(studentId);
        enrollment.setActive(true);
        enrollment.setLives(3);
        enrollment.setTotalXp(totalXp);
        return enrollment;
    }

    /**
     * Insignia del docente con id propio, para tests sin base.
     * @param courseId cohorte
     * @param type tipo de insignia
     * @param criterion criterio; null en una PER_NODE clásica
     * @param value umbral del criterio
     * @return la insignia
     */
    public static BadgeEntity badge(UUID courseId, BadgeType type, BadgeCriterion criterion, Integer value) {
        BadgeEntity badge = newBadge(courseId, type, criterion, value);
        ReflectionTestUtils.setField(badge, "id", UUID.randomUUID());
        return badge;
    }

    /**
     * Insignia del docente sin id, lista para persistir.
     * @param courseId cohorte
     * @param type tipo de insignia
     * @param criterion criterio; null en una PER_NODE clásica
     * @param value umbral del criterio
     * @return la insignia
     */
    public static BadgeEntity newBadge(UUID courseId, BadgeType type, BadgeCriterion criterion, Integer value) {
        BadgeEntity badge = new BadgeEntity();
        badge.setOrganizationId(TestOrganization.ID);
        badge.setCourseCohortId(courseId);
        badge.setOrigin(BadgeOrigin.TEACHER);
        badge.setType(type);
        badge.setName("Insignia " + criterion);
        badge.setCriterion(criterion);
        badge.setCriterionValue(value);
        badge.setIconCode("star");
        return badge;
    }
}
