package com.utn.tpi.roadmap.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Día con actividad de un estudiante en una cohorte (HU-73, T-73.1).
 * Un día cuenta si el alumno completó un nodo o leyó un contenido obligatorio.
 * Append-only (DEC-005) con baja lógica (RF-NFR-01): nunca se borra físicamente.
 * La unicidad por (estudiante, cohorte, día) se garantiza en la base mediante
 * un índice parcial que solo aplica a filas activas (deleted_at IS NULL).
 */
@Entity
@Table(name = "daily_activity")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class DailyActivityEntity {

    /** Owning organization. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Identificador. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Estudiante. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Cohorte del curso (Courses, courseCohortId). */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Día calendario con actividad, en la zona de los alumnos. */
    @Column(name = "activity_day", nullable = false)
    private LocalDate activityDay;

    /** Momento en que se registró. */
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Momento de la baja lógica; {@code null} mientras esté vigente. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** Marca la baja lógica de la fila. */
    public void softDelete() {
        this.deletedAt = Instant.now();
    }
}
