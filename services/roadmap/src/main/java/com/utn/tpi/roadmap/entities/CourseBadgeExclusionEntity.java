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
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code course_badge_exclusion}: insignia del sistema apagada en una
 * cohorte. Única por cohorte e insignia; reactivarla borra la fila.
 */
@Entity
@Table(name = "course_badge_exclusion")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class CourseBadgeExclusionEntity {

    /** Owning organization. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Identificador. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Cohorte (Courses, courseCohortId) donde la insignia está apagada. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Insignia del sistema apagada. */
    @Column(name = "badge_id", nullable = false)
    private UUID badgeId;

    /** Momento en que se apagó. */
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
