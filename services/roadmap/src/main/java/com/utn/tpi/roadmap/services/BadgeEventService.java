package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.events.BadgeAwardedPayload;
import com.utn.tpi.roadmap.events.outbox.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Avisa al resto del sistema que se otorgó una insignia (HU-21, T-21.2).
 * El evento va al outbox en la misma transacción que el otorgamiento: si
 * el otorgamiento se revierte, el evento también. El topic es el de los
 * eventos de Roadmap ({@code app.kafka.topics.roadmap-events}); mientras
 * esté vacío, la fila queda {@code PENDING}.
 */
@Service
@RequiredArgsConstructor
public class BadgeEventService {

    /** Outbox transaccional (T-01.12.5). */
    private final OutboxService outbox;

    /**
     * Encola {@code BADGE_AWARDED}. Lo llama el evaluador de criterios
     * (T-21.1) dentro de la transacción que guarda el otorgamiento.
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param studentId estudiante que ganó la insignia
     * @param badgeId insignia otorgada
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void badgeAwarded(UUID courseCohortId, UUID studentId, UUID badgeId) {
        outbox.enqueue(OutboxService.BADGE_AWARDED, OutboxService.AGGREGATE_BADGE, badgeId, courseCohortId,
                studentId, new BadgeAwardedPayload(courseCohortId, studentId, badgeId));
    }
}
