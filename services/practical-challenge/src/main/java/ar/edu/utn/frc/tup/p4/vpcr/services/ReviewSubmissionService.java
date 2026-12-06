package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;
import ar.edu.utn.frc.tup.p4.services.AttemptReadAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionGradeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewSubmissionGradeJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewSubmissionJpaRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/** Application service for authenticated VPCR submissions. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ReviewSubmissionService {
    /** Message of every refused read, so a foreign attempt cannot be told apart. */
    private static final String NOT_FOUND = "Review submission not found";
    /** Submission persistence support. */
    private final ReviewSubmissionPersistenceSupport persistenceSupport;
    /** Attempt freeze service. */
    private final AttemptFreezeService attemptFreezeService;
    /** Attempt repository. */
    private final AttemptJpaRepository attemptRepository;
    /** Submission validation support. */
    private final ReviewSubmissionValidationSupport validationSupport;
    /** Server-owned submission context support. */
    private final ReviewSubmissionContextSupport contextSupport;
    /** Submission hash support. */
    private final ReviewSubmissionHashSupport hashSupport = new ReviewSubmissionHashSupport(
            new ReviewSubmissionCommentNormalizer("\n"));
    /** Shared authorization policy for attempt reads. */
    private final AttemptReadAccessPolicy attemptReadAccessPolicy;
    /** Automatic VPCR grader, absent only in isolated unit tests. */
    private final ReviewSubmissionGrader submissionGrader;
    /** Persisted VPCR grades, absent only in isolated unit tests. */
    private final ReviewSubmissionGradeJpaRepository gradeRepository;

    /** @param submissions submission repository
     * @param comments comment repository
     * @param freezer attempt freeze service
     * @param attempts attempt repository
     * @param context resolver of the server-owned content context
     * @param mapper JSON mapper
     * @param readAccessPolicy shared attempt read policy
     * @param grader automatic VPCR grader
     * @param grades persisted VPCR grades */
    @Autowired
    public ReviewSubmissionService(ReviewSubmissionJpaRepository submissions,
            ReviewCommentJpaRepository comments, AttemptFreezeService freezer,
            AttemptJpaRepository attempts, ReviewSubmissionContextSupport context,
            ObjectMapper mapper, AttemptReadAccessPolicy readAccessPolicy,
            ReviewSubmissionGrader grader, ReviewSubmissionGradeJpaRepository grades) {
        this.attemptFreezeService = freezer;
        this.attemptRepository = attempts;
        this.validationSupport = new ReviewSubmissionValidationSupport(mapper);
        this.contextSupport = context;
        this.persistenceSupport = new ReviewSubmissionPersistenceSupport(submissions, comments, validationSupport);
        this.attemptReadAccessPolicy = readAccessPolicy;
        this.submissionGrader = grader;
        this.gradeRepository = grades;
    }

    /** Compatibility constructor for isolated unit tests without automatic grading.
     * @param submissions submission repository
     * @param comments comment repository
     * @param freezer attempt freeze service
     * @param attempts attempt repository
     * @param context resolver of the server-owned content context
     * @param mapper JSON mapper
     * @param readAccessPolicy shared attempt read policy */
    public ReviewSubmissionService(ReviewSubmissionJpaRepository submissions,
            ReviewCommentJpaRepository comments, AttemptFreezeService freezer,
            AttemptJpaRepository attempts, ReviewSubmissionContextSupport context,
            ObjectMapper mapper, AttemptReadAccessPolicy readAccessPolicy) {
        this(submissions, comments, freezer, attempts, context, mapper, readAccessPolicy, null, null);
    }

    /** Reads a submission after authenticating ownership and VPCR type.
     * @param attemptId attempt identifier
     * @param callerId authenticated caller
     * @return optional submission
     */
    @Transactional(readOnly = true)
    public Optional<ReviewSubmissionEntity> findByAttemptId(String attemptId, String callerId) {
        AttemptEntity attempt = attemptRepository.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                        NOT_FOUND));
        if (callerId == null || !AttemptOwnership.isOwner(attempt, callerId) || !isVpcr(attempt)) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                    NOT_FOUND);
        }
        return persistenceSupport.findByAttemptIdWithComments(attemptId);
    }

    /** Reads a submission for a teacher of the attempt's course or the challenge creator.
     * Follows the same student-data-reader rule used by inline challenges: an active
     * teacher of the cohort may read it, and a challenge without a cohort may be read
     * by its creator. The student is never admitted here.
     * @param attemptId attempt identifier
     * @param callerId authenticated teacher caller
     * @return optional submission
     */
    @Transactional(readOnly = true)
    public Optional<ReviewSubmissionEntity> findByAttemptIdForTeacher(String attemptId, String callerId) {
        AttemptEntity attempt = attemptRepository.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                        NOT_FOUND));
        if (callerId == null || !isVpcr(attempt)) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                    NOT_FOUND);
        }
        attemptReadAccessPolicy.authorizeTeacherOrUncohortedChallengeCreator(attempt, callerId,
                attempt.getPracticalChallenge().getUserCreatorId());
        return persistenceSupport.findByAttemptIdWithComments(attemptId);
    }

    /** Secure submission entry point; ownership and content are server-derived.
     * @param request submission request
     * @param callerId authenticated caller
     * @return persisted submission and whether it is a replay
     */
    @Transactional
    public ReviewSubmissionOutcome submitReview(ReviewSubmissionRequest request, String callerId) {
        requireHashableShape(request);
        if (callerId == null) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                    NOT_FOUND);
        }
        validationSupport.normalize(request);
        AttemptEntity attempt = contextSupport.attemptAndOwnership(request.getAttemptId(), callerId);
        String hash = hashSupport.contentHash(request);
        ReviewSubmissionEntity existing = persistenceSupport.existing(request, hash);
        if (existing != null) {
            return new ReviewSubmissionOutcome(existing, true, existingGrade(attempt, existing));
        }
        Instant now = Instant.now();
        if (attempt.getDeadline() != null && now.isAfter(attempt.getDeadline())) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_INLINE_DEADLINE_PASSED,
                    "The deadline of attempt " + request.getAttemptId() + " has passed");
        }
        ReviewSubmissionContextSupport.Context context = contextSupport.contextFor(attempt);
        validationSupport.validate(request, contextSupport.snapshot(context));
        ReviewSubmissionEntity savedSubmission = persistenceSupport.persist(request, context, hash,
                snapshot(context), contentVersionNumber(context));
        persistenceSupport.persistComments(request, savedSubmission);
        ReviewSubmissionEntity responseSubmission = savedSubmission;
        if (attemptFreezeService != null) {
            attemptFreezeService.freezeInline(request.getAttemptId(), null, null);
        }
        ReviewSubmissionGradeEntity grade = grade(attempt, responseSubmission, context);
        return new ReviewSubmissionOutcome(responseSubmission, false, grade);
    }

    /** Reads the grade of the authenticated student's own submission.
     * @param attemptId attempt identifier
     * @param callerId authenticated student
     * @return latest grade, if any
     */
    @Transactional(readOnly = true)
    public Optional<ReviewSubmissionGradeEntity> findGradeForStudent(String attemptId, String callerId) {
        if (findByAttemptId(attemptId, callerId).isEmpty()) {
            return Optional.empty();
        }
        return latestGrade(attemptId);
    }

    /** Reads the grade of a submission visible to a teacher.
     * @param attemptId attempt identifier
     * @param callerId authenticated teacher
     * @return latest grade, if any
     */
    @Transactional(readOnly = true)
    public Optional<ReviewSubmissionGradeEntity> findGradeForTeacher(String attemptId, String callerId) {
        if (findByAttemptIdForTeacher(attemptId, callerId).isEmpty()) {
            return Optional.empty();
        }
        return latestGrade(attemptId);
    }

    private Optional<ReviewSubmissionGradeEntity> latestGrade(String attemptId) {
        if (gradeRepository == null) {
            return Optional.empty();
        }
        return gradeRepository.findFirstByAttemptIdOrderByRevisionDesc(attemptId);
    }

    private ReviewSubmissionGradeEntity existingGrade(AttemptEntity attempt, ReviewSubmissionEntity submission) {
        if (gradeRepository == null) {
            return null;
        }
        return gradeRepository.findFirstByAttemptIdOrderByRevisionDesc(attempt.getId())
                .orElseGet(() -> grade(attempt, submission, contextSupport.contextFor(attempt)));
    }

    private ReviewSubmissionGradeEntity grade(AttemptEntity attempt, ReviewSubmissionEntity submission,
            ReviewSubmissionContextSupport.Context context) {
        if (submissionGrader == null || gradeRepository == null) {
            return null;
        }
        if (context.version() == null) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED,
                    "The VPCR content version is not ready");
        }
        return submissionGrader.grade(attempt, submission, context.version());
    }

    private boolean isVpcr(AttemptEntity attempt) {
        return attempt.getPracticalChallenge().getChallengeType() != null
                && PracticalChallengeCatalog.typeOfId(attempt.getPracticalChallenge().getChallengeType().getId())
                .filter(type -> type == ChallengeType.VIRTUAL_PEER_CODE_REVIEW)
                .isPresent();
    }

    private Integer contentVersionNumber(ReviewSubmissionContextSupport.Context context) {
        return context.version() == null ? context.content().getVersionNumber() : context.version().getVersionNumber();
    }

    private String snapshot(ReviewSubmissionContextSupport.Context context) {
        return contextSupport.snapshot(context);
    }

    private void requireHashableShape(ReviewSubmissionRequest request) {
        if (request == null || request.getAttemptId() == null || request.getDecision() == null
                || request.getComments() == null || request.getComments().isEmpty()) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_SUBMISSION_INVALID,
                    "Review submission is invalid");
        }
    }
}
