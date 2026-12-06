package com.utn.tpi.roadmap.entities;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code student_mandatory_availability}: último estado emitido
 * de disponibilidad de desafíos obligatorios y opcionales para un estudiante
 * en un curso (HU-252, Tema 11).
 */
@Entity
@Table(name = "student_mandatory_availability")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Setter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public class StudentMandatoryAvailabilityEntity extends BaseEntity {

    /** Organization that owns the deduplicated availability state. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Cohorte del estudiante. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Estudiante evaluado. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Desafíos obligatorios completados. */
    @Column(name = "mandatory_completed_count", nullable = false)
    private int mandatoryCompletedCount;

    /** Desafíos obligatorios disponibles (desbloqueados o completados). */
    @Column(name = "mandatory_available_count", nullable = false)
    private int mandatoryAvailableCount;

    /** Desafíos opcionales disponibles (desbloqueados o completados). */
    @Column(name = "optional_available_count", nullable = false)
    private int optionalAvailableCount;

    /** Momento en que ocurrió el cálculo / cambio. */
    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;
}
