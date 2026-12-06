package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.models.StudentCourse;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code student_course}. La fila la crea la inscripción (Courses, #6).
 */
@Entity
@Table(name = "student_course")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@NoArgsConstructor
public class StudentCourseEntity extends BaseEntity {

    /** Organization that owns this course enrollment. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Cohorte (Courses, courseCohortId). */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Estudiante. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Inscripción activa. */
    @Column(nullable = false)
    private boolean active;

    /**
     * Último evento de matrícula aplicado. Solo lo cambian los UPDATE dirigidos:
     * guardar una foto vieja de la entidad no puede retrocederlo.
     */
    @Column(name = "enrollment_event_at", updatable = false)
    private Instant enrollmentEventAt;

    /** XP acumulado. */
    @Column(name = "total_xp", nullable = false)
    private long totalXp;

    /** Vidas vigentes. */
    @Column(nullable = false)
    private int lives;

    /** Vidas perdidas, histórico. */
    @Column(name = "lost_lives", nullable = false)
    private int lostLives;

    /**
     * Proyección local de "no tiene vidas libres" (V24). Informativa: el Gate
     * sigue leyendo Accounting y nunca decide con este valor.
     */
    @Column(name = "recovery_pending", nullable = false)
    private boolean recoveryPending;

    /** Racha máxima guardada (HU-73, T-73.2). */
    @Column(name = "max_streak", nullable = false)
    private int maxStreak;

    /**
     * Arma el modelo.
     * @return el modelo
     */
    public StudentCourse toModel() {
        return StudentCourse.builder()
                .courseCohortId(courseCohortId)
                .studentId(studentId)
                .active(active)
                .totalXp(totalXp)
                .lives(lives)
                .lostLives(lostLives)
                .recoveryPending(recoveryPending)
                .maxStreak(maxStreak)
                .build();
    }

    /**
     * Copia a la entidad el estado que calculó el modelo.
     * @param model estado actualizado
     */
    public void updateFrom(StudentCourse model) {
        totalXp = model.getTotalXp();
        lives = model.getLives();
        lostLives = model.getLostLives();
        // recovery_pending NO se copia: lo escribe SOLO RecoveryPendingService con
        // un UPDATE dirigido; un update de progreso no debe revertirlo con un valor viejo.
        // max_streak tampoco: lo escribe SOLO StreakService cuando la racha lo supera.
    }
}
