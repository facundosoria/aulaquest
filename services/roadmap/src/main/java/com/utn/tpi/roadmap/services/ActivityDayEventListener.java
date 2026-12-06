package com.utn.tpi.roadmap.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.context.ApplicationEventPublisher;

import java.util.UUID;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Registra el día de actividad recién cuando confirma la transacción que lo
 * originó (HU-73, T-73.1). Así un rollback del completado o de la lectura no
 * deja una actividad ni una racha huérfanas. Corre en una transacción propia
 * para que el día y el caché de racha se escriban fuera de la transacción ya
 * confirmada.
 */
@Component
@Slf4j
@RequiredArgsConstructor
class ActivityDayEventListener {

    /** Registro efectivo del día. */
    private final ActivityDayService activityDays;

    /** Evalúa la insignia cuando la actividad y su caché ya confirmaron. */
    private final ApplicationEventPublisher events;

    /**
     * Actividad registrada, pendiente de confirmar en la transacción del listener.
     * @param studentId alumno
     * @param courseCohortId cohorte
     */
    record Registered(UUID studentId, UUID courseCohortId) {
    }

    /**
     * Persiste el día pedido después del commit; sin transacción activa se
     * ejecuta en el acto ({@code fallbackExecution}).
     * @param event estudiante y cohorte a registrar
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRequested(ActivityDayService.Requested event) {
        try {
            activityDays.registerNow(event.studentId(), event.courseCohortId());
            events.publishEvent(new Registered(event.studentId(), event.courseCohortId()));
        } catch (RuntimeException ex) {
            // La actividad es cosmética: no debe convertir un completado ya
            // confirmado en un fallo del consumidor ni mandarlo a la DLT.
            log.error("No se pudo registrar la actividad de {} en {}: {}",
                    event.studentId(), event.courseCohortId(), ex.getMessage(), ex);
        }
    }
}
