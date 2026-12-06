package com.utn.tpi.roadmap.entities;

import com.utn.tpi.roadmap.models.RecoveryCandidateSource;
import com.utn.tpi.roadmap.models.RecoveryCandidateStatus;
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
 * Tabla {@code recovery_challenge_candidate}: desafío del pool de recuperación
 * de una sección. El nodo de recuperación conserva su {@code challengeId} ancla;
 * los candidatos publicados solo amplían la rotación.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "recovery_challenge_candidate")
@SuppressWarnings({"PMD.CommentSize", "PMD.NullAssignment"})
public class RecoveryChallengeCandidateEntity {

    /** Largo del título. */
    private static final int TITLE_LENGTH = 160;

    /** Largo de las columnas de códigos cortos. */
    private static final int SHORT_CODE_LENGTH = 16;

    /** Identificador del candidato. */
    @Id
    @GeneratedValue
    private UUID id;

    /** Organización dueña. */
    @TenantId
    @Column(name = "organization_id", nullable = false, updatable = false)
    private UUID organizationId;

    /** Cohorte. */
    @Column(name = "course_cohort_id", nullable = false, updatable = false)
    private UUID courseCohortId;

    /** Roadmap. */
    @Column(name = "roadmap_id", nullable = false, updatable = false)
    private UUID roadmapId;

    /** Sección dueña del pool. */
    @Column(name = "section_id", nullable = false, updatable = false)
    private UUID sectionId;

    /** Job que lo generó, si aplica. */
    @Column(name = "job_id")
    private UUID jobId;

    /** Desafío del Motor. */
    @Column(name = "challenge_id", nullable = false, updatable = false)
    private UUID challengeId;

    /** Título para mostrar en el drawer sin consultar el catálogo. */
    @Column(length = TITLE_LENGTH)
    private String title;

    /** Modalidad. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = SHORT_CODE_LENGTH)
    private RecoveryModality type;

    /** Origen del candidato. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = SHORT_CODE_LENGTH)
    private RecoveryCandidateSource source;

    /** Marcador de origen para que la biblioteca excluya los generados. */
    @Column(nullable = false, length = SHORT_CODE_LENGTH)
    private String origin = "RECOVERY";

    /** Estado en el pool. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = SHORT_CODE_LENGTH)
    private RecoveryCandidateStatus status;

    /** Alta. */
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    /** Última modificación. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Momento en que entró al pool. */
    @Column(name = "activated_at")
    private Instant activatedAt;

    /** Baja lógica, si alguna vez se retira del pool. */
    @Column(name = "deleted_at")
    private Instant deletedAt;

    /**
     * Crea un candidato.
     * @param courseCohortId cohorte
     * @param roadmapId roadmap
     * @param sectionId sección
     * @param jobId job que lo generó, o null
     * @param challengeId desafío
     * @param title título visible, o null
     * @param type modalidad
     * @param source origen
     * @param status estado inicial
     * @param now momento
     * @return el candidato listo para persistir
     */
    public static RecoveryChallengeCandidateEntity of(UUID courseCohortId, UUID roadmapId, UUID sectionId,
                                                      UUID jobId, UUID challengeId, String title,
                                                      RecoveryModality type, RecoveryCandidateSource source,
                                                      RecoveryCandidateStatus status, Instant now) {
        RecoveryChallengeCandidateEntity candidate = new RecoveryChallengeCandidateEntity();
        candidate.courseCohortId = courseCohortId;
        candidate.roadmapId = roadmapId;
        candidate.sectionId = sectionId;
        candidate.jobId = jobId;
        candidate.challengeId = challengeId;
        candidate.title = title;
        candidate.type = type;
        candidate.source = source;
        candidate.status = status;
        candidate.createdAt = now;
        candidate.updatedAt = now;
        candidate.activatedAt = status == RecoveryCandidateStatus.PUBLISHED ? now : null;
        return candidate;
    }

    /**
     * Publica el candidato y lo deja disponible para la rotación.
     * @param now momento
     */
    public void publish(Instant now) {
        this.status = RecoveryCandidateStatus.PUBLISHED;
        this.activatedAt = now;
        this.updatedAt = now;
    }

    /**
     * Marca el candidato como descartado sin borrarlo.
     * @param now momento
     */
    public void discard(Instant now) {
        this.status = RecoveryCandidateStatus.DISCARDED;
        this.updatedAt = now;
    }
}
