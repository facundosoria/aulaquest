package com.utn.tpi.roadmap.entities;

import jakarta.persistence.Column;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * Base con baja lógica (RF-NFR-01): nunca hay borrado físico.
 * Cada entidad agrega {@code @SQLRestriction("deleted_at IS NULL")}.
 */
@Getter
@NoArgsConstructor
@MappedSuperclass
public class BaseEntity {

    /** Identificador. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Momento de alta. */
    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Momento de la baja lógica; null si está vigente. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /** Marca la baja lógica. */
    public void softDelete() {
        softDelete(Instant.now());
    }

    /**
     * Marca la baja lógica en el instante dado por el llamador.
     * @param at momento de la baja
     */
    public void softDelete(Instant at) {
        this.deletedAt = at;
    }

    /** Revierte la baja lógica (reactivación); null = vigente. */
    @SuppressWarnings("PMD.NullAssignment")
    public void softRestore() {
        this.deletedAt = null;
    }
}
