package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.lives.LiquidationReversalPayload;
import com.utn.tpi.roadmap.models.StudentCourse;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Descuenta la XP de un intento revertido, con el ledger append-only: agrega
 * una fila compensatoria y no toca las anteriores. Actúa cuando responde
 * Accounting: {@code CHALLENGE_REVERSED} es un pedido que todavía puede
 * rechazarse. Conserva el nodo, los desbloqueos y las insignias, como acordó
 * tpi-roadmap#312 para el pase de aprobado a desaprobado.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AttemptReversalService {

    /** Estado de estudiantes por curso. */
    private final StudentCourseRepository studentCourses;

    /** Movimientos de XP. */
    private final XpMovementRepository movements;

    /** Disponibilidad de desafíos para Tema 11 (#252): depende de la XP. */
    private final MandatoryAvailabilityEvents mandatoryAvailability;

    /** Textos de log y de error externalizados. */
    private final MessageSource messages;

    /**
     * Revierte el intento una sola vez, por más respuestas que lleguen.
     *
     * @param eventId evento de Accounting que confirma la reversión
     * @param payload intento revertido
     * @throws NonRetryableEventException sin matrícula, cierre o identidad válida
     */
    @Transactional
    public void reverse(UUID eventId, LiquidationReversalPayload payload) {
        // La matrícula se bloquea antes de leer el intento: dos respuestas del
        // mismo intento pasan de a una y la segunda ve la fila de la primera.
        StudentCourseEntity enrollment = studentCourses
                .findWithLockByCourseCohortIdAndStudentId(payload.courseId(), payload.studentId())
                .orElseThrow(() -> new NonRetryableEventException(
                        message("event.reversal-not-enrolled", eventId, payload.studentId())));
        List<XpMovementEntity> attempt = movements.findByAttemptIdOrderByResultRevisionAsc(payload.attemptId());
        XpMovementEntity closure = requireClosure(eventId, payload, attempt);
        if (attempt.stream().anyMatch(XpMovementEntity::isReversal)) {
            log.info(message("event.reversal-repeated", eventId, payload.attemptId()));
            return;
        }
        long priorXp = attempt.stream().mapToLong(XpMovementEntity::getXp).sum();
        long priorBonus = attempt.stream().mapToLong(XpMovementEntity::getBonusXp).sum();
        insertReversal(eventId, closure, attempt.getLast().getResultRevision(), priorXp, priorBonus);
        if (closure.isCountedInCourse()) {
            StudentCourse state = enrollment.toModel();
            state.addXp(-priorXp);
            enrollment.updateFrom(state);
        }
        mandatoryAvailability.request(closure.getCourseCohortId(), closure.getStudentId());
        log.info(message("event.reversal-applied", eventId, priorXp));
    }

    private XpMovementEntity requireClosure(UUID eventId, LiquidationReversalPayload payload,
                                            List<XpMovementEntity> attempt) {
        XpMovementEntity closure = attempt.stream()
                .filter(movement -> Integer.valueOf(1).equals(movement.getResultRevision()))
                .findFirst()
                .orElseThrow(() -> new NonRetryableEventException(
                        message("event.reversal-no-closure", eventId, payload.attemptId())));
        if (!closure.getStudentId().equals(payload.studentId())
                || !closure.getCourseCohortId().equals(payload.courseId())) {
            throw new NonRetryableEventException(message("event.reversal-identity", eventId, payload.attemptId()));
        }
        return closure;
    }

    // La nota queda en null: el ranking toma la última revisión de cada intento,
    // y sin nota el intento revertido sale del promedio.
    // El bono se revierte con el XP (#518): va en negativo.
    private void insertReversal(UUID eventId, XpMovementEntity closure, int lastRevision, long priorXp,
                                long priorBonus) {
        movements.saveAndFlush(XpMovementEntity.builder().eventId(eventId)
                .courseCohortId(closure.getCourseCohortId()).studentId(closure.getStudentId())
                .challengeId(closure.getChallengeId()).sectionId(closure.getSectionId())
                .roadmapId(closure.getRoadmapId()).countedInCourse(closure.isCountedInCourse())
                .xp(-priorXp).bonusXp(-priorBonus).targetExperience(0L).postPassRepeat(closure.isPostPassRepeat())
                .previousResultRevision(lastRevision).resultRevision(lastRevision + 1)
                .attemptId(closure.getAttemptId()).status(XpMovementEntity.STATUS_REVERSED)
                .nodeId(closure.getNodeId()).attemptNumber(closure.getAttemptNumber())
                .build());
    }

    private String message(String code, Object... args) {
        return messages.getMessage("error." + code, args, Locale.getDefault());
    }
}
