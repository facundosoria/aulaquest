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
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code badge_award}: insignia otorgada a un estudiante (HU-20, T-20.1).
 * Única por cohorte, estudiante e insignia, aun dada de baja. No se edita.
 */
@Entity
@Table(name = "badge_award")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class BadgeAwardEntity {

    /** Owning organization. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Identificador. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Cohorte (Courses, courseCohortId). */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Estudiante. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Insignia otorgada. */
    @Column(name = "badge_id", nullable = false)
    private UUID badgeId;

    /** Momento del otorgamiento. */
    @Column(name = "awarded_at", nullable = false, updatable = false)
    private Instant awardedAt;

    /** Nodo con el que se ganó, como se llamaba al otorgarla; null si no apunta a uno. */
    @Column(name = "node_name", updatable = false)
    private String nodeName;

    /** Nombre de la unidad de ese nodo al otorgarla. */
    @Column(name = "unit_name", updatable = false)
    private String unitName;

    /** Momento de la baja lógica; null si está vigente (RF-NFR-01). */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** Marca la baja lógica. */
    public void softDelete() {
        this.deletedAt = Instant.now();
    }
}
