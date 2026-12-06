package com.utn.tpi.roadmap.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code course_settings}: ajustes propios de Roadmap sobre un curso de
 * Courses (HU-57, T-57.1). La clave es el curso, no un id propio, por eso no
 * extiende {@link BaseEntity}; sin fila rigen los valores por defecto.
 */
@Entity
@Table(name = "course_settings")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@NoArgsConstructor
public class CourseSettingsEntity {

    /** Organization that owns the course settings. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Cohorte (Courses, courseCohortId). */
    @Id
    @Column(name = "course_cohort_id")
    private UUID courseCohortId;

    /** Si el curso admite más de un roadmap vigente (DEC-017); false por defecto. */
    @Column(name = "multiple_roadmaps_allowed", nullable = false)
    private boolean multipleRoadmapsAllowed;

    /** Último cambio. */
    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Momento de alta. */
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Baja lógica (RF-NFR-01); los ajustes no se dan de baja hoy. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /**
     * Ajustes nuevos de un curso, con los valores por defecto.
     * @param cohortId cohorte
     */
    public CourseSettingsEntity(UUID cohortId) {
        this.courseCohortId = cohortId;
    }
}
