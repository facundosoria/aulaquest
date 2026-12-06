package com.utn.tpi.roadmap.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Evalúa la racha después del commit, sin retener el lock de su actualización. */
@Component
@RequiredArgsConstructor
@Slf4j
class StreakActivityBadgeListener {

    /** Evaluador idempotente; abre una transacción propia y bloquea la matrícula. */
    private final BadgeEvaluator badges;

    /**
     * Un fallo del premio cosmético no revierte la lectura ya confirmada.
     * @param event actividad confirmada por el listener de días
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRegistered(ActivityDayEventListener.Registered event) {
        try {
            badges.awardActivityStreak(event.courseCohortId(), event.studentId());
        } catch (RuntimeException error) {
            log.error("No se pudo evaluar la insignia de racha de {} en {}",
                    event.studentId(), event.courseCohortId(), error);
        }
    }
}
