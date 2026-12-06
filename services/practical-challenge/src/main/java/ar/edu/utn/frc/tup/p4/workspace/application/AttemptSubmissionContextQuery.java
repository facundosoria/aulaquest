package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.dtos.AttemptSubmissionResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.services.CorrectionQueryService;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Duration;
import java.time.Instant;

/** Copies authorized context in a short read transaction before provider I/O. */
@Service
@RequiredArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class AttemptSubmissionContextQuery {
    /** Existing correction access policy for all supported caller roles. */
    private final CorrectionQueryService access;
    /** Safe submission availability and provider configuration resolver. */
    private final SubmissionReadPolicy policy;
    /** Immutable template bindings holding the verified starting commit. */
    private final AttemptTemplateBindingJpaRepository bindings;
    /** Direct attempt load for the evaluator, which has no end-user caller. */
    private final ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository attempts;

    /**
     * Copies authorized submission context before any provider I/O.
     * @param attemptId the authorized attempt identifier
     * @param callerId the authenticated caller identifier
     * @param student whether ownership restrictions apply
     * @param serviceCaller whether the authenticated caller is a microservice
     * @return the authorized read result
     */
    @Transactional(readOnly = true)
    public Context read(String attemptId, String callerId, boolean student, boolean serviceCaller) {
        var attempt = access.authorizedAttempt(attemptId, callerId, student, serviceCaller);
        return context(attempt);
    }

    /**
     * Copies the context of an attempt for a review exchange. The exchange is public, so there
     * are no gateway organization headers; the signed ticket already binds the teacher.
     * @param attemptId the attempt
     * @param teacherId the teacher of the review session
     * @return the authorized read result
     */
    @Transactional(readOnly = true)
    public Context readForReview(String attemptId, String teacherId) {
        var attempt = access.authorizedAttemptForReview(attemptId, teacherId);
        return context(attempt);
    }

    /**
     * Copies the context of an attempt for the evaluator, which has no end-user caller.
     * Callers must be internal background work, never an HTTP operation.
     * @param attemptId attempt being graded
     * @return submission context without user authorization
     */
    @Transactional(readOnly = true)
    public Context readForEvaluation(String attemptId) {
        var attempt = attempts.findById(attemptId)
                .orElseThrow(() -> new ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException(attemptId));
        return context(attempt);
    }

    private Context context(ar.edu.utn.frc.tup.p4.entities.AttemptEntity attempt) {
        GitCourseConfig config = policy.configuration(attempt).orElse(null);
        Instant submitted = attempt.getSubmissionDatetime();
        var metadata = new AttemptSubmissionResponse(attempt.getId(), attempt.motorChallengeId(),
                submitted == null ? null : attempt.getSubmittedSha(), attempt.getCreationDatetime(), submitted,
                elapsed(attempt.getCreationDatetime(), submitted), config != null,
                attempt.getPracticalChallenge().getId());
        String baseSha = bindings.findById(attempt.getId())
                .map(AttemptTemplateBindingEntity::getWorkspaceCommitSha).orElse(null);
        return new Context(metadata, attempt.getRepositoryUrl(), config, baseSha);
    }

    static Long elapsed(Instant created, Instant submitted) {
        if (created == null || submitted == null || submitted.isBefore(created)) {
            return null;
        }
        try {
            return Duration.between(created, submitted).toMillis();
        } catch (ArithmeticException overflow) {
            return null;
        }
    }

    /**
     * Authorized submission context copied out of the read transaction.
     * @param metadata the submission metadata
     * @param repositoryUrl the attempt repository recorded for the attempt
     * @param config the provider configuration, or null when unavailable
     * @param baseSha the verified starting commit, or null without binding
     */
    public record Context(AttemptSubmissionResponse metadata, String repositoryUrl, GitCourseConfig config,
            String baseSha) {
    }
}
