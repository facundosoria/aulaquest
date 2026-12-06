package com.utn.tpi.roadmap.services.recovery;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Evalúa la recuperación al confirmar el alta o la edición del desafío. Un
 * fallo del job nunca revierte el nodo que lo disparó.
 */
@Component
@Slf4j
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidCatchingGenericException"})
public class RecoveryTriggerListener {

    /** Creación del job o del nodo de recuperación. */
    private final RecoveryProvisioningService provisioning;

    /**
     * Procesa el desafío iniciable después del commit.
     * @param event nodo y sección que lo dispararon
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onChallengeStartable(ChallengeStartable event) {
        try {
            provisioning.handleStartable(event);
        } catch (RuntimeException failure) {
            log.error("No se pudo preparar la recuperación de la sección {}: {}",
                    event.sectionId(), failure.getMessage(), failure);
        }
    }
}
