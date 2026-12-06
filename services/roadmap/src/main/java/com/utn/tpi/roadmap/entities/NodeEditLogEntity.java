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
 * Tabla {@code node_edit_log}: cada edición de un nodo con su autor y los
 * campos cambiados (HU-41, CA6, T-41.4). Append-only: las filas nunca se
 * actualizan. Baja lógica (RF-NFR-01, sin excepciones).
 */
@Entity
@Table(name = "node_edit_log")
@SQLRestriction("deleted_at IS NULL")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class NodeEditLogEntity {

    /** Owning organization. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Identificador. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Nodo editado. */
    @Column(name = "node_id", nullable = false)
    private UUID nodeId;

    /** Profesor que editó: null en escrituras sin autor (tests, seed). */
    @Column(name = "edited_by")
    private UUID editedBy;

    /** Nombres de los campos cambiados, como arreglo JSON. */
    @Column(name = "changed_fields", nullable = false)
    private String changedFields;

    /** Momento de la edición. */
    @CreationTimestamp
    @Column(name = "edited_at", nullable = false, updatable = false)
    private Instant editedAt;

    /** Momento de la baja lógica; null si está vigente (RF-NFR-01). */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** Marca la baja lógica. */
    public void softDelete() {
        this.deletedAt = Instant.now();
    }
}
