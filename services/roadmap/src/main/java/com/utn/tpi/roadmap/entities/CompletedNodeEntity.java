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
import java.util.UUID;

/**
 * Tabla {@code completed_node}: nodo superado por un estudiante (KPI-06/07).
 * La baja de un nodo o de una unidad le retira el aprobado (baja lógica), pero
 * conserva el XP y las insignias: son recompensas. Los dependientes ya aprobados
 * conservan su aprobado y su recompensa; la relación con el nodo dado de baja
 * deja de exigirse.
 */
@Entity
@Table(name = "completed_node")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class CompletedNodeEntity {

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

    /** Nodo superado. */
    @Column(name = "node_id", nullable = false)
    private UUID nodeId;

    /** Whether this completion entered a locked unit through the cross-unit exception. */
    @Column(name = "entered_via_cross_unit_exception", nullable = false)
    private boolean enteredViaCrossUnitException;

    /** Momento en que se superó. */
    @CreationTimestamp
    @Column(name = "completed_at", nullable = false, updatable = false)
    private Instant completedAt;

    /** Momento de la baja lógica; null si está vigente (RF-NFR-01). */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** Marca la baja lógica. */
    public void softDelete() {
        this.deletedAt = Instant.now();
    }
}
