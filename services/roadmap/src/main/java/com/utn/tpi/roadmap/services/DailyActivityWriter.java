package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.entities.DailyActivityEntity;
import com.utn.tpi.roadmap.repositories.DailyActivityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Inserta un día con actividad en su propia transacción (HU-73, T-73.1).
 * Postgres invalida toda la transacción en curso ante una violación de
 * constraint, así que el intento corre aparte y la violación sale de acá:
 * quien llama la atrapa y la trata como duplicado de una carrera (el día ya
 * quedó registrado).
 */
@Component
@RequiredArgsConstructor
class DailyActivityWriter {

    /** Días con actividad. */
    private final DailyActivityRepository activities;

    /**
     * Inserta el día y flushea al toque: si choca el unique constraint,
     * salta acá y no en un commit posterior.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param activityDay día calendario
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    void save(UUID studentId, UUID courseCohortId, LocalDate activityDay) {
        activities.saveAndFlush(DailyActivityEntity.builder()
                .studentId(studentId)
                .courseCohortId(courseCohortId)
                .activityDay(activityDay)
                .build());
    }
}
