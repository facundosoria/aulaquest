package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.models.RecoveryJobStatus;
import com.utn.tpi.roadmap.models.RecoveryJobTrigger;
import com.utn.tpi.roadmap.models.RecoveryModality;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.TenantId;

import java.time.Instant;
import java.util.UUID;

/**
 * Tabla {@code recovery_generation_job}: recuperación de vida de una sección.
 * La generación con IA corre en el front con la sesión del docente; el job
 * guarda el estado para que el staff retome la revisión desde cualquier
 * instancia. {@code activeSlot} impone un solo job activo por sección.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "recovery_generation_job")
@SuppressWarnings({"PMD.CommentSize", "PMD.NullAssignment"})
public class RecoveryGenerationJobEntity {

    /** Largo de la columna de estado. */
    private static final int STATUS_LENGTH = 24;

    /** Largo de las columnas de modalidad, origen y error. */
    private static final int CODE_LENGTH = 64;

    /** Largo de las columnas de enums cortos. */
    private static final int SHORT_CODE_LENGTH = 16;

    /** Identificador del job. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Organización dueña, para correrlo fuera de una request. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Cohorte de la sección. */
    @Column(name = "course_cohort_id", nullable = false, updatable = false)
    private UUID courseCohortId;

    /** Roadmap de la sección. */
    @Column(name = "roadmap_id", nullable = false, updatable = false)
    private UUID roadmapId;

    /** Sección que recibe la recuperación. */
    @Column(name = "section_id", nullable = false, updatable = false)
    private UUID sectionId;

    /** Nodo que disparó el job; null en un job manual. */
    @Column(name = "source_node_id")
    private UUID sourceNodeId;

    /** Desafío que disparó el job; null en un job manual. */
    @Column(name = "source_challenge_id")
    private UUID sourceChallengeId;

    /** Auto o manual. */
    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, length = SHORT_CODE_LENGTH)
    private RecoveryJobTrigger trigger;

    /** Modalidad de la recuperación; el alta automática elige teórico mientras el práctico está oculto. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = SHORT_CODE_LENGTH)
    private RecoveryModality modality;

    /** Estado actual. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = STATUS_LENGTH)
    private RecoveryJobStatus status;

    /** Desafío de la propuesta actual, si ya se generó. */
    @Column(name = "current_challenge_id")
    private UUID currentChallengeId;

    /** Docente que publicó la recuperación. */
    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    /** Reintentos consumidos. */
    @Column(nullable = false)
    private int attempts;

    /** Momento del próximo reintento de publicación. */
    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    /**
     * Reserva del reintento automático en curso; null si nadie lo tiene tomado.
     * Vence junto con {@code nextAttemptAt}.
     */
    @Column(name = "publish_lease_id")
    private UUID publishLeaseId;

    /** Último error, si hubo. */
    @Column(name = "error_code", length = CODE_LENGTH)
    private String errorCode;

    /** Alta del job. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Última modificación. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Sección mientras el job está activo; null en los terminales. */
    @Column(name = "active_slot")
    private UUID activeSlot;

    /**
     * Crea un job en cola.
     * @param courseCohortId cohorte
     * @param roadmapId roadmap
     * @param sectionId sección
     * @param sourceNodeId nodo que disparó, o null
     * @param sourceChallengeId desafío que disparó, o null
     * @param trigger origen
     * @param modality modalidad elegida
     * @param now momento del alta
     * @return el job listo para persistir
     */
    public static RecoveryGenerationJobEntity queued(UUID courseCohortId, UUID roadmapId, UUID sectionId,
                                                     UUID sourceNodeId, UUID sourceChallengeId,
                                                     RecoveryJobTrigger trigger, RecoveryModality modality,
                                                     Instant now) {
        RecoveryGenerationJobEntity job = new RecoveryGenerationJobEntity();
        job.courseCohortId = courseCohortId;
        job.roadmapId = roadmapId;
        job.sectionId = sectionId;
        job.sourceNodeId = sourceNodeId;
        job.sourceChallengeId = sourceChallengeId;
        job.trigger = trigger;
        job.modality = modality;
        job.status = RecoveryJobStatus.QUEUED;
        job.attempts = 0;
        job.createdAt = now;
        job.updatedAt = now;
        job.activeSlot = sectionId;
        return job;
    }

    /**
     * Marca la última modificación y anula la reserva del reintento: lo que el
     * worker validó antes de este cambio ya no vale.
     * @param now momento
     */
    public void touch(Instant now) {
        this.updatedAt = now;
        this.publishLeaseId = null;
    }

    /**
     * Indica si un reintento automático tiene el job reservado ahora.
     * @param now momento de la consulta
     * @return true si hay una reserva sin vencer
     */
    public boolean isLeased(Instant now) {
        return publishLeaseId != null && nextAttemptAt != null && nextAttemptAt.isAfter(now);
    }

    /**
     * Cierra el job y libera el lugar activo de la sección.
     * @param finalStatus estado terminal
     * @param now momento
     */
    public void finish(RecoveryJobStatus finalStatus, Instant now) {
        this.status = finalStatus;
        this.activeSlot = null;
        this.currentChallengeId = null;
        this.nextAttemptAt = null;
        this.errorCode = null;
        touch(now);
    }
}
