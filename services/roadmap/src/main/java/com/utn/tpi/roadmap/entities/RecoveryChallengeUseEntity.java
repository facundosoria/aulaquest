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
 * Tabla {@code recovery_challenge_use}: intento {@code LIVES} cerrado
 * que ya consumió una elección del desafío de un nodo de recuperación.
 * El nodo rota sobre el pool de la cohorte cada vez que uno de sus
 * intentos se cierra, en vez de quedar fijo por (alumno, nodo).
 */
@Entity
@Table(name = "recovery_challenge_use")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class RecoveryChallengeUseEntity {

    /** Owning organization. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Identificador. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Evento de cierre que originó la rotación. */
    @Column(name = "event_id", nullable = false, updatable = false)
    private UUID eventId;

    /** Intento del Motor; un intento rota una sola vez. */
    @Column(name = "attempt_id", nullable = false, updatable = false)
    private UUID attemptId;

    /** Estudiante que jugó la recuperación. */
    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    /** Cohorte del roadmap. */
    @Column(name = "course_cohort_id", nullable = false)
    private UUID courseCohortId;

    /** Nodo de recuperación desde el que se abrió el intento. */
    @Column(name = "node_id", nullable = false)
    private UUID nodeId;

    /** Desafío que abrió ese intento. */
    @Column(name = "challenge_id", nullable = false)
    private UUID challengeId;

    /**
     * Momento en que se cerró el intento ({@code result.completed_at} del
     * evento), no el momento en que Roadmap lo consumió: la rotación ordena
     * por cuándo terminó el intento, aunque Kafka entregue los cierres fuera
     * de orden o reintente uno viejo.
     */
    @Column(name = "used_at", nullable = false, updatable = false)
    private Instant usedAt;
}
