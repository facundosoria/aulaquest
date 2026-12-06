package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.models.UnlockOrigin;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code node_unlock}: desbloqueo ya alcanzado por un estudiante, con
 * la causa que lo abrió (T-03.3). Solo se agrega y no se revierte, igual que
 * {@code completed_node}. Ver {@link UnlockOrigin} para los dos orígenes.
 */
@Entity
@Table(name = "node_unlock")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class NodeUnlockEntity {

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

    /** Nodo desbloqueado. */
    @Column(name = "node_id", nullable = false)
    private UUID nodeId;

    /** Por qué se registró: progreso del alumno o XP mínimo. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private UnlockOrigin origin;

    /** Nodo que el alumno superó para abrir este, solo en {@code PROGRESS}. */
    @Column(name = "unlocked_by_node_id")
    private UUID unlockedByNodeId;

    /** Evento que trajo el resultado, solo en {@code PROGRESS}. */
    @Column(name = "unlocked_by_event_id")
    private UUID unlockedByEventId;

    /** Momento en que se registró el desbloqueo. */
    @CreationTimestamp
    @Column(name = "unlocked_at", nullable = false, updatable = false)
    private Instant unlockedAt;
}
