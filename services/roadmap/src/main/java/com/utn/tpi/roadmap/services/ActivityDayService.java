package com.utn.tpi.roadmap.services;

import com.utn.tpi.roadmap.common.time.StudentZone;
import com.utn.tpi.roadmap.repositories.DailyActivityRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import com.utn.tpi.roadmap.entities.DailyActivityEntity;

/**
 * Registra los días con actividad de cada estudiante en cada cohorte
 * (HU-73, T-73.1). Base de la racha: el cálculo vive en T-73.2, acá solo
 * se persiste el hecho. Es cosmético: registrar nunca cambia desbloqueos,
 * lecturas ni XP (CA5).
 */
@Slf4j
@Service
public class ActivityDayService {

    /** Días con actividad. */
    private final DailyActivityRepository activities;

    /** Inserta el día en su propia transacción (idempotente ante carreras). */
    private final DailyActivityWriter writer;

    /** Actualiza el caché de la racha máxima (T-73.2). */
    private final StreakService streaks;

    /** Publica el pedido de registro diferido al commit. */
    private final ApplicationEventPublisher events;

    /** Reloj del día calendario; fijo en tests. */
    private final Clock clock;

    /**
     * @param repository días con actividad
     * @param inserter inserción en transacción propia
     * @param streakService actualiza el caché de la racha máxima
     * @param publisher publicador de eventos de aplicación
     */
    @Autowired
    public ActivityDayService(DailyActivityRepository repository, DailyActivityWriter inserter,
                              StreakService streakService, ApplicationEventPublisher publisher) {
        this(repository, inserter, streakService, publisher, Clock.systemUTC());
    }

    /**
     * Solo tests: reloj fijo para el corte del día.
     * @param repository días con actividad
     * @param inserter inserción en transacción propia
     * @param streakService actualiza el caché de la racha máxima
     * @param publisher publicador de eventos de aplicación
     * @param activityClock reloj utilizado para derivar el día
     */
    ActivityDayService(DailyActivityRepository repository, DailyActivityWriter inserter,
                       StreakService streakService, ApplicationEventPublisher publisher, Clock activityClock) {
        this.activities = Objects.requireNonNull(repository, "repository");
        this.writer = Objects.requireNonNull(inserter, "inserter");
        this.streaks = Objects.requireNonNull(streakService, "streakService");
        this.events = Objects.requireNonNull(publisher, "publisher");
        this.clock = Objects.requireNonNull(activityClock, "activityClock");
    }

    /**
     * Solo tests: reloj fijo y sin publicación de eventos (los tests que usan
     * este constructor registran el día de forma directa).
     * @param repository días con actividad
     * @param inserter inserción en transacción propia
     * @param streakService actualiza el caché de la racha máxima
     * @param activityClock reloj utilizado para derivar el día
     */
    ActivityDayService(DailyActivityRepository repository, DailyActivityWriter inserter,
                       StreakService streakService, Clock activityClock) {
        this(repository, inserter, streakService, event -> { }, activityClock);
    }

    /**
     * Pedido de registro de un día de actividad que se resuelve al confirmar
     * la transacción que lo originó.
     *
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     */
    public record Requested(UUID studentId, UUID courseCohortId) {
    }

    /**
     * Registra el día de {@code at} para el estudiante en la cohorte.
     * Idempotente: una carrera sobre el mismo día se descarta en silencio.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param at momento de la actividad
     */
    public void register(UUID studentId, UUID courseCohortId, Instant at) {
        register(studentId, courseCohortId, at, true);
    }

    /**
     * Registra el día dentro de la transacción en curso. Lo usa el completado
     * de un desafío: la actividad y la racha deben confirmar o revertirse con
     * el completado, y la insignia de racha se evalúa en esa misma transacción.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     * @param at momento de la actividad
     */
    public void registerInCurrentTransaction(UUID studentId, UUID courseCohortId, Instant at) {
        register(studentId, courseCohortId, at, false);
    }

    private void register(UUID studentId, UUID courseCohortId, Instant at, boolean ownTransaction) {
        Objects.requireNonNull(studentId, "studentId");
        Objects.requireNonNull(courseCohortId, "courseCohortId");
        Objects.requireNonNull(at, "at");
        LocalDate day = LocalDate.ofInstant(at, StudentZone.ID);
        if (activities.existsByStudentIdAndCourseCohortIdAndActivityDay(studentId, courseCohortId, day)) {
            return;
        }
        Optional<DailyActivityEntity> deleted = activities
                .findIncludingDeleted(studentId, courseCohortId, day);
        if (deleted.isPresent()) {
            activities.reactivateById(deleted.get().getId());
            return;
        }
        if (ownTransaction) {
            try {
                writer.save(studentId, courseCohortId, day);
            } catch (DataIntegrityViolationException ex) {
                log.debug("Daily activity already registered for student {} on {}", studentId, day);
            }
        } else {
            activities.saveAndFlush(DailyActivityEntity.builder()
                    .studentId(studentId)
                    .courseCohortId(courseCohortId)
                    .activityDay(day)
                    .build());
        }
        streaks.updateMaxStreak(studentId, courseCohortId, day);
    }

    /**
     * Registra el día de hoy (según el reloj) para el estudiante.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     */
    public void registerNow(UUID studentId, UUID courseCohortId) {
        register(studentId, courseCohortId, clock.instant());
    }

    /**
     * Pide registrar el día de hoy cuando confirme la transacción en curso.
     * Si la transacción hace rollback no se registra nada: la actividad no
     * puede sobrevivir a un completado o una lectura que no se confirmaron.
     * Sin transacción activa el listener lo ejecuta en el acto.
     * @param studentId estudiante
     * @param courseCohortId cohorte (Courses, courseCohortId)
     */
    public void registerAfterCommit(UUID studentId, UUID courseCohortId) {
        Objects.requireNonNull(studentId, "studentId");
        Objects.requireNonNull(courseCohortId, "courseCohortId");
        events.publishEvent(new Requested(studentId, courseCohortId));
    }
}
