package com.utn.tpi.roadmap;

import com.utn.tpi.roadmap.entities.StudentCourseEntity;
import com.utn.tpi.roadmap.models.StudentCourse;
import com.utn.tpi.roadmap.repositories.StudentCourseRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Migración V24 sobre H2 modo PostgreSQL con Flyway real: la columna
 * {@code student_course.recovery_pending} existe, es NOT NULL con default
 * {@code false} y sobrevive el ida y vuelta de JPA. El SQL es estándar, así que
 * la misma migración aplica en PostgreSQL (producción).
 */
@SpringBootTest
class RecoveryPendingPersistenceTest {

    /** Matrículas, contra la base real de test. */
    @Autowired
    private StudentCourseRepository studentCourses;

    private StudentCourseEntity newRow() {
        StudentCourseEntity row = new StudentCourseEntity();
        row.setCourseCohortId(UUID.randomUUID());
        row.setStudentId(UUID.randomUUID());
        row.setActive(true);
        row.setLives(3);
        return row;
    }

    /**
     * El valor {@code true} se persiste y se relee.
     */
    @Test
    void recoveryPendingRoundTrips() {
        StudentCourseEntity row = newRow();
        row.setRecoveryPending(true);

        StudentCourseEntity saved = studentCourses.saveAndFlush(row);

        assertThat(studentCourses.findById(saved.getId()).orElseThrow().isRecoveryPending()).isTrue();
    }

    /**
     * Una fila sin valor explícito queda en {@code false} (default de la base).
     */
    @Test
    void recoveryPendingDefaultsToFalse() {
        StudentCourseEntity saved = studentCourses.saveAndFlush(newRow());

        assertThat(studentCourses.findById(saved.getId()).orElseThrow().isRecoveryPending()).isFalse();
    }

    /**
     * El UPDATE dirigido cambia solo {@code recovery_pending}: no reescribe el
     * XP ni las vidas de la fila (evita el lost update).
     */
    @Test
    void targetedUpdateTouchesOnlyRecoveryPending() {
        StudentCourseEntity row = newRow();
        row.setTotalXp(500L);
        row.setLives(2);
        StudentCourseEntity saved = studentCourses.saveAndFlush(row);

        int updated = studentCourses.updateRecoveryPending(saved.getCourseCohortId(), saved.getStudentId(), true);

        assertThat(updated).isEqualTo(1);
        StudentCourseEntity reloaded = studentCourses.findById(saved.getId()).orElseThrow();
        assertThat(reloaded.isRecoveryPending()).isTrue();
        assertThat(reloaded.getTotalXp()).isEqualTo(500L);
        assertThat(reloaded.getLives()).isEqualTo(2);
    }

    /**
     * Un update de progreso (XP) no revierte {@code recovery_pending}: no lo copia.
     */
    @Test
    void progressUpdateDoesNotRevertRecoveryPending() {
        StudentCourseEntity saved = studentCourses.saveAndFlush(newRow());
        studentCourses.updateRecoveryPending(saved.getCourseCohortId(), saved.getStudentId(), true);

        StudentCourseEntity loaded = studentCourses.findById(saved.getId()).orElseThrow();
        StudentCourse model = loaded.toModel();
        model.addXp(250L);
        loaded.updateFrom(model);
        studentCourses.saveAndFlush(loaded);

        assertThat(studentCourses.findById(saved.getId()).orElseThrow().isRecoveryPending()).isTrue();
    }
}
