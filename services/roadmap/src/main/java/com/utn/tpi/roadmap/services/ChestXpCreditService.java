package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.entities.XpMovementEntity;
import com.utn.tpi.roadmap.events.NonRetryableEventException;
import com.utn.tpi.roadmap.events.market.ChestXpCreditPayload;
import com.utn.tpi.roadmap.models.StudentCourse;
import com.utn.tpi.roadmap.models.XpSourceType;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import com.utn.tpi.roadmap.repositories.XpMovementRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.UUID;

/**
 * Acredita el XP de un premio de cofre de Mercado (#476, DEC-033). Mercado
 * publica {@code CHEST_XP_CREDIT} recién después de cobrar el cofre y no espera
 * respuesta, así que este servicio asienta el XP tal cual: sin multiplicadores,
 * una sola vez por evento y por orden.
 *
 * <p>El XP suma a {@code total_xp} (nivel y ranking) y a las insignias de umbral.
 * No es avance académico: no completa nodos, no registra desbloqueos, no cuenta
 * como día activo y las reglas de XP mínimo lo descuentan ({@link RuleXpService}).
 */
@Service
@Slf4j
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class ChestXpCreditService {

    /** Matrículas, con el lock que serializa el XP de un alumno en su cohorte. */
    private final StudentCourseRepository studentCourses;

    /** Ledger append-only donde queda el premio. */
    private final XpMovementRepository movements;

    /** Insignias MIN_XP y LEVEL_REACHED que el XP nuevo deja cumplidas. */
    private final BadgeEvaluator badgeEvaluator;

    /** Textos de log externalizados (RF-NFR-07). */
    private final MessageSource messages;

    /**
     * Asienta el premio en una transacción: movimiento {@code MARKET_CHEST},
     * suma a {@code total_xp} e insignias de umbral. Repite el chequeo de
     * idempotencia después del lock, porque otra réplica pudo acreditarlo mientras
     * esta esperaba la fila del alumno.
     * @param eventId {@code event_id} del sobre
     * @param credit payload ya validado con {@link ChestXpCreditPayload#isComplete()}
     * @return true si acreditó; false si el evento o la orden ya estaban asentados
     * @throws NonRetryableEventException si el alumno no tiene matrícula en la cohorte:
     *     reintentar no la crea y el caso queda en la DLT para conciliarlo con Mercado
     */
    @Transactional
    public boolean credit(UUID eventId, ChestXpCreditPayload credit) {
        if (alreadyCredited(eventId, credit)) {
            return false;
        }
        StudentCourseEntity enrollment = studentCourses
                .findWithLockByCourseCohortIdAndStudentId(credit.courseId(), credit.studentId())
                .orElseThrow(() -> new NonRetryableEventException(message("event.chest-xp-not-enrolled",
                        eventId, credit.studentId(), credit.courseId())));
        if (alreadyCredited(eventId, credit)) {
            return false;
        }
        movements.saveAndFlush(XpMovementEntity.builder()
                .eventId(eventId)
                .courseCohortId(credit.courseId())
                .studentId(credit.studentId())
                .sourceType(XpSourceType.MARKET_CHEST)
                .referenceId(credit.orderId())
                .countedInCourse(true)
                .xp(credit.amount())
                .build());
        StudentCourse state = enrollment.toModel();
        state.addXp(credit.amount());
        enrollment.updateFrom(state);
        badgeEvaluator.awardXpThresholds(credit.courseId(), credit.studentId(), enrollment.getTotalXp());
        log.info(message("event.chest-xp-credited", eventId, credit.amount(), credit.studentId(), credit.orderId()));
        return true;
    }

    private boolean alreadyCredited(UUID eventId, ChestXpCreditPayload credit) {
        if (movements.existsByEventId(eventId)) {
            log.debug(message("event.duplicate", eventId));
            return true;
        }
        if (movements.existsBySourceTypeAndReferenceId(XpSourceType.MARKET_CHEST, credit.orderId())) {
            log.info(message("event.chest-xp-order-credited", eventId, credit.orderId()));
            return true;
        }
        return false;
    }

    private String message(String code, Object... args) {
        return messages.getMessage("error." + code, args, Locale.getDefault());
    }
}
