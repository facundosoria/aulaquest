package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.RecoveryChallengeUseEntity;
import com.utn.tpi.roadmap.events.ChallengeClosurePayload;
import com.utn.tpi.roadmap.events.ChallengeType;
import com.utn.tpi.roadmap.repositories.RecoveryChallengeUseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

/**
 * Registra el cierre de un intento {@code LIVES} para que el nodo de
 * recuperación abra otro desafío la próxima vez. Rota con el cierre,
 * no con la aprobación: un intento fallido o abortado también consume
 * su elección.
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class RecoveryChallengeRotationService {

    /** Usos de recuperación ya registrados. */
    private final RecoveryChallengeUseRepository uses;

    /**
     * Registra el cierre de un intento de recuperación. Es idempotente por
     * evento y por intento: un reenvío de Kafka o una re-clausura del mismo
     * intento no rotan dos veces.
     * @param eventId evento del envelope
     * @param payload cierre del Motor
     */
    @Transactional
    public void recordClosure(UUID eventId, ChallengeClosurePayload payload) {
        if (payload == null || payload.challengeType() != ChallengeType.LIVES
                || payload.nodeId() == null || payload.attemptId() == null
                || payload.challengeId() == null) {
            return;
        }
        if (uses.existsByEventId(eventId) || uses.existsByAttemptId(payload.attemptId())) {
            log.debug("Recovery rotation already recorded for event {} or attempt {}",
                    eventId, payload.attemptId());
            return;
        }
        // El cierre del intento ordena la rotación, no la llegada del evento:
        // si un cierre viejo se entrega después, no gana la posición de último uso.
        Instant usedAt = payload.result() != null && payload.result().completedAt() != null
                ? payload.result().completedAt()
                : Instant.now();
        uses.save(RecoveryChallengeUseEntity.builder()
                .eventId(eventId)
                .attemptId(payload.attemptId())
                .studentId(payload.userId())
                .courseCohortId(payload.courseId())
                .nodeId(payload.nodeId())
                .challengeId(payload.challengeId())
                .usedAt(usedAt)
                .build());
    }
}
