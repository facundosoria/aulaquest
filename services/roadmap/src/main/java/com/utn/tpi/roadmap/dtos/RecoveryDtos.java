package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.entities.RecoveryChallengeCandidateEntity;
import com.utn.tpi.roadmap.entities.RecoveryGenerationJobEntity;
import com.utn.tpi.roadmap.models.RecoveryCandidateSource;
import com.utn.tpi.roadmap.models.RecoveryCandidateStatus;
import com.utn.tpi.roadmap.models.RecoveryJobStatus;
import com.utn.tpi.roadmap.models.RecoveryJobTrigger;
import com.utn.tpi.roadmap.models.RecoveryModality;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Contrato HTTP de la recuperación automática de vida.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals",
        "PMD.MissingStaticMethodInNonInstantiatableClass"})
public final class RecoveryDtos {

    private RecoveryDtos() {
    }

    /**
     * Resultado de reconciliar la recuperación del curso.
     *
     * @param created nodos de recuperación creados
     * @param jobs jobs de generación creados
     * @param skipped secciones salteadas con su motivo
     */
    public record ReconcileView(int created, int jobs, List<SkippedSection> skipped) {
    }

    /**
     * Sección que la reconciliación no tocó.
     *
     * @param sectionId sección
     * @param reason has-recovery, recovery-deleted, no-published-challenge, section-hidden o courses-unavailable
     */
    public record SkippedSection(@JsonProperty("section_id") UUID sectionId, String reason) {
    }

    /**
     * Estado del job de recuperación.
     *
     * @param id job
     * @param courseCohortId cohorte
     * @param roadmapId roadmap
     * @param sectionId sección
     * @param sourceNodeId nodo que disparó, o null
     * @param sourceChallengeId desafío que disparó, o null
     * @param trigger auto o manual
     * @param modality teórico o práctico
     * @param status estado actual
     * @param currentChallengeId propuesta actual, o null
     * @param reviewedBy docente que publicó, o null
     * @param attempts reintentos consumidos
     * @param nextAttemptAt próximo reintento, o null
     * @param errorCode último error, o null
     * @param createdAt alta
     * @param updatedAt última modificación
     */
    public record JobView(UUID id,
                          @JsonProperty("course_cohort_id") UUID courseCohortId,
                          @JsonProperty("roadmap_id") UUID roadmapId,
                          @JsonProperty("section_id") UUID sectionId,
                          @JsonProperty("source_node_id") UUID sourceNodeId,
                          @JsonProperty("source_challenge_id") UUID sourceChallengeId,
                          RecoveryJobTrigger trigger,
                          RecoveryModality modality,
                          RecoveryJobStatus status,
                          @JsonProperty("current_challenge_id") UUID currentChallengeId,
                          @JsonProperty("reviewed_by") UUID reviewedBy,
                          int attempts,
                          @JsonProperty("next_attempt_at") Instant nextAttemptAt,
                          @JsonProperty("error_code") String errorCode,
                          @JsonProperty("created_at") Instant createdAt,
                          @JsonProperty("updated_at") Instant updatedAt) {

        /**
         * Arma la vista desde la entidad.
         * @param job job persistido
         * @param now instante actual, para saber si la reserva sigue vigente
         * @return la vista pública
         */
        public static JobView of(RecoveryGenerationJobEntity job, Instant now) {
            // Mientras un reintento tiene el job reservado, next_attempt_at guarda el
            // vencimiento de la reserva y no un intento agendado: no se muestra. Una
            // reserva vencida (la instancia se cayó) deja ver que el job está atrasado.
            Instant nextAttemptAt = job.isLeased(now) ? null : job.getNextAttemptAt();
            return new JobView(job.getId(), job.getCourseCohortId(), job.getRoadmapId(), job.getSectionId(),
                    job.getSourceNodeId(), job.getSourceChallengeId(), job.getTrigger(), job.getModality(),
                    job.getStatus(), job.getCurrentChallengeId(), job.getReviewedBy(), job.getAttempts(),
                    nextAttemptAt, job.getErrorCode(), job.getCreatedAt(), job.getUpdatedAt());
        }
    }

    /**
     * Desafío del pool de recuperación.
     *
     * @param id candidato
     * @param challengeId desafío del Motor
     * @param title título visible, o null
     * @param type modalidad
     * @param source origen
     * @param status estado
     * @param jobId job que lo generó, o null
     * @param createdAt alta
     */
    public record CandidateView(UUID id,
                                @JsonProperty("challenge_id") UUID challengeId,
                                String title,
                                RecoveryModality type,
                                RecoveryCandidateSource source,
                                RecoveryCandidateStatus status,
                                @JsonProperty("job_id") UUID jobId,
                                @JsonProperty("created_at") Instant createdAt) {

        /**
         * Arma la vista desde la entidad.
         * @param candidate candidato persistido
         * @return la vista pública
         */
        public static CandidateView of(RecoveryChallengeCandidateEntity candidate) {
            return new CandidateView(candidate.getId(), candidate.getChallengeId(), candidate.getTitle(),
                    candidate.getType(), candidate.getSource(), candidate.getStatus(), candidate.getJobId(),
                    candidate.getCreatedAt());
        }
    }

    /**
     * Una fila del drawer: el ancla, un desafío de la sección o un candidato.
     *
     * @param challengeId desafío
     * @param title título visible, o null
     * @param type modalidad
     * @param nodeId nodo que lo aporta, o null
     * @param candidateId candidato, o null
     * @param source NODE, GENERATED o MANUAL
     * @param status ACTIVE, ROTATION o DRAFT
     */
    public record RotationItem(@JsonProperty("challenge_id") UUID challengeId,
                               String title,
                               RecoveryModality type,
                               @JsonProperty("node_id") UUID nodeId,
                               @JsonProperty("candidate_id") UUID candidateId,
                               String source,
                               String status) {
    }

    /**
     * Drawer de recuperación de una sección.
     *
     * @param sectionId sección
     * @param sectionName nombre de la sección
     * @param recoveryNodeId nodo de recuperación, o null
     * @param activeChallengeId desafío ancla del nodo, o null
     * @param jobs jobs de la sección
     * @param candidates desafíos generados o manuales del pool
     * @param rotation desafíos que puede abrir el nodo
     */
    public record PoolView(@JsonProperty("section_id") UUID sectionId,
                           @JsonProperty("section_name") String sectionName,
                           @JsonProperty("recovery_node_id") UUID recoveryNodeId,
                           @JsonProperty("active_challenge_id") UUID activeChallengeId,
                           List<JobView> jobs,
                           List<CandidateView> candidates,
                           List<RotationItem> rotation) {
    }

    /**
     * Propuesta generada lista para revisar.
     *
     * @param challengeId desafío creado por el front
     * @param title título visible, opcional
     */
    public record CandidateRequest(@JsonProperty("challenge_id") UUID challengeId, String title) {
    }

    /**
     * Guardar el borrador actual.
     *
     * @param challengeId desafío actual, opcional si el job ya lo conoce
     * @param title título visible, opcional
     */
    public record SaveDraftRequest(@JsonProperty("challenge_id") UUID challengeId, String title) {
    }

    /**
     * Regenerar: mismo tipo u otro.
     *
     * @param mode SAME u OTHER
     * @param keepCurrent true para guardar el actual como borrador antes de generar
     */
    public record RegenerateRequest(RegenerateMode mode,
                                    @JsonProperty("keep_current") boolean keepCurrent) {
    }

    /**
     * Modo de regeneración.
     */
    public enum RegenerateMode {

        /** Conserva la modalidad actual. */
        SAME,

        /** Cambia a la otra modalidad. */
        OTHER
    }

    /**
     * Fallo de generación reportado por el front.
     *
     * @param errorCode código del error, opcional
     */
    public record FailureRequest(@JsonProperty("error_code") String errorCode) {
    }

    /**
     * Publicar y crear/sumar la recuperación.
     *
     * @param challengeId desafío ya publicado en el Motor
     * @param title título visible, opcional
     */
    public record PublishRequest(@JsonProperty("challenge_id") UUID challengeId, String title) {
    }
}
