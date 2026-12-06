package com.utn.tpi.roadmap.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Escucha los pedidos de recálculo de disponibilidad y los ejecuta después del
 * commit (#252). Se separa del publicador para no crear un ciclo de beans con
 * {@code CourseCohortSyncService}.
 */
@Component
@Slf4j
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class MandatoryAvailabilityEventListener {

    /** Recálculo en transacción propia. */
    private final MandatoryAvailabilityRecalculator recalculator;

    /**
     * Recalcula al confirmar la transacción. Si no hay transacción activa, se
     * ejecuta en el acto ({@code fallbackExecution}).
     *
     * @param event estudiante y cohorte a recalcular
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRequested(MandatoryAvailabilityEvents.Requested event) {
        try {
            recalculator.recalculateStudent(event.courseCohortId(), event.studentId());
        } catch (RuntimeException ex) {
            log.error("No se pudo recalcular la disponibilidad de {} en {}: {}",
                    event.studentId(), event.courseCohortId(), ex.getMessage(), ex);
        }
    }
}
