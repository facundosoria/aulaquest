package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.attempts.AttemptReviewResponse;
import ar.edu.utn.frc.tup.p4.dtos.attempts.TeacherAttemptReviewResponse;
import ar.edu.utn.frc.tup.p4.dtos.corrections.GradeRectificationResponse;
import ar.edu.utn.frc.tup.p4.dtos.integrity.review.IntegrityReviewDetail;
import ar.edu.utn.frc.tup.p4.entities.ContentEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationEntity;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationRepository;
import ar.edu.utn.frc.tup.p4.repositories.GradeRectificationRepository;
import ar.edu.utn.frc.tup.p4.repositories.IntegrityFlagRepository;
import ar.edu.utn.frc.tup.p4.repositories.ManualCorrectionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * D22 - La vista docente de un intento entregado ({@code GET /attempts/{id}/teacher-review}): la revision
 * con clave y puntajes que arma {@link AttemptReviewService}, mas la nota vigente, el historial de
 * rectificaciones, las alertas de integridad y las correcciones manuales de cada pregunta.
 */
@Service
@RequiredArgsConstructor
public class TeacherAttemptReviewService {

    /** La evaluacion del intento entregado. */
    private final EvaluationRepository evaluations;

    /** El contenido compuesto con sus preguntas. */
    private final ContentRepository contents;

    /** Lectura del curso del contenido. */
    private final ContentAccessGuard access;

    /** La revision con clave y puntajes, la misma proyeccion que ve el alumno. */
    private final AttemptReviewService reviews;

    /** D22: historial inmutable de la nota total. */
    private final GradeRectificationRepository rectifications;

    /** Regla unica de la autoridad de la nota (O-6). */
    private final GradeRevisionService revisions;

    /** D22: alertas activas de la evaluacion. */
    private final IntegrityFlagRepository integrityFlags;

    /** HU121: las correcciones manuales de cada pregunta abierta. */
    private final ManualCorrectionRepository manualCorrections;

    /** Lectura de la evidencia de las alertas, guardada como texto JSON. */
    private final JsonMapper mapper;

    /**
     * D22 - El autor del contenido ve un intento entregado con respuestas, clave, nota vigente y alertas.
     * @param organizationId HU112: caller organization
     * @param teacherId profesor del gateway
     * @param attemptId intento entregado
     * @return vista docente del intento
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TeacherAttemptReviewResponse teacherReview(final UUID organizationId, final String teacherId,
                                                       final UUID attemptId) {
        final EvaluationEntity evaluation = evaluations.findByDeliveryIdAndOrganizationId(attemptId, organizationId)
                .filter(found -> !found.isDeleted())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el intento entregado"));
        final ContentEntity content = contents.findByIdAndOrganizationIdAndDeletedAtIsNull(
                        evaluation.getContentId(), organizationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "no existe el contenido"));
        access.requireReader(content, teacherId);
        final boolean manuallyAdjusted = revisions.isManuallyAdjusted(evaluation);
        final AttemptReviewResponse base = reviews.teacherProjection(attemptId, evaluation, content, manuallyAdjusted);
        final List<GradeRectificationResponse> history = rectifications
                .findByEvaluationIdOrderByGradeRevisionAsc(evaluation.getId()).stream()
                .map(entry -> new GradeRectificationResponse(entry.getId(), entry.getGradeRevision(),
                        entry.getPreviousGrade(), entry.getNewGrade(), entry.getOrigin(), entry.getReason(),
                        entry.getActorId(), entry.getRectifiedAt()))
                .toList();
        final List<IntegrityReviewDetail.Flag> flags = integrityFlags
                .findByEvaluationIdAndDeletedAtIsNullOrderByCreatedAtAscIdAsc(evaluation.getId()).stream()
                .map(flag -> new IntegrityReviewDetail.Flag(flag.getId(), flag.getCode().name(),
                        flag.getSeverity().name(), flag.getStatus().name(), flag.getCreatedAt(),
                        evidenceSequences(flag.getEvidence())))
                .toList();
        final List<TeacherAttemptReviewResponse.ManualCorrectionRef> corrections = manualCorrections
                .findCorrectionRefsOf(evaluation.getId()).stream()
                .map(ref -> new TeacherAttemptReviewResponse.ManualCorrectionRef(ref.itemVersionId(), ref.id()))
                .toList();
        return new TeacherAttemptReviewResponse(base.attemptId(), base.status(), base.grade(), base.gradeScale(),
                base.answersRevealed(), base.questions(),
                evaluation.hasRecoverableGrade() ? evaluation.getGrade() : null, manuallyAdjusted, history, flags,
                corrections);
    }

    private List<Long> evidenceSequences(final String evidence) {
        final List<Long> sequences = new ArrayList<>();
        try {
            mapper.readTree(evidence).path("seqs").forEach(value -> sequences.add(value.longValue()));
        } catch (JacksonException ex) {
            return List.of();
        }
        return sequences;
    }
}
