package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewCommentEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewSubmissionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewCommentJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewSubmissionJpaRepository;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Coordinates persistence and uniqueness handling for one-shot submissions. */
final class ReviewSubmissionPersistenceSupport {
    /** Submission repository. */
    private final ReviewSubmissionJpaRepository submissions;
    /** Comment repository. */
    private final ReviewCommentJpaRepository comments;
    /** Comment normalization and validation support. */
    private final ReviewSubmissionValidationSupport validation;

    ReviewSubmissionPersistenceSupport(ReviewSubmissionJpaRepository submissionRepository,
            ReviewCommentJpaRepository commentRepository, ReviewSubmissionValidationSupport validationSupport) {
        submissions = submissionRepository;
        comments = commentRepository;
        validation = validationSupport;
    }

    Optional<ReviewSubmissionEntity> findByAttemptIdWithComments(String attemptId) {
        return submissions.findByAttemptIdWithComments(attemptId);
    }

    ReviewSubmissionEntity existing(ReviewSubmissionRequest request, String hash) {
        ReviewSubmissionEntity existing = submissions.findByAttemptIdWithComments(request.getAttemptId())
                .orElse(null);
        if (existing == null || hash.equals(existing.getContentHash())) {
            return existing;
        }
        if (request.getIdempotencyKey() != null
                && request.getIdempotencyKey().equals(existing.getIdempotencyKey())) {
            throw alreadySubmitted("Idempotency key was already used for different content");
        }
        throw alreadySubmitted("Submission already exists for this attempt");
    }

    ReviewSubmissionEntity persist(ReviewSubmissionRequest request, ReviewSubmissionContextSupport.Context context,
            String hash, String snapshot, Integer versionNumber) {
        ReviewSubmissionEntity submission = ReviewSubmissionEntity.builder()
                .attemptId(request.getAttemptId()).summary(request.getSummary()).decision(request.getDecision())
                .status("SUBMITTED").contentHash(hash).idempotencyKey(request.getIdempotencyKey())
                .contentVersionId(context == null || context.version() == null ? null : context.version().getId())
                .contentVersionNumber(versionNumber).contentSnapshot(snapshot).submittedAt(Instant.now()).build();
        try {
            return submissions.saveAndFlush(submission);
        } catch (DataIntegrityViolationException conflict) {
            throw alreadySubmitted("Submission already exists for this attempt", conflict);
        }
    }

    List<ReviewCommentEntity> persistComments(ReviewSubmissionRequest request, ReviewSubmissionEntity submission) {
        List<ReviewCommentEntity> result = new ArrayList<>();
        for (int position = 0; position < request.getComments().size(); position++) {
            var input = request.getComments().get(position);
            result.add(ReviewCommentEntity.builder().reviewSubmission(submission).position(position)
                    .filePath(validation.normalizeNullable(input.getFilePath()))
                    .targetType(validation.defaultTarget(input.getTargetType()))
                    .startLine(input.getStartLine()).endLine(input.getEndLine()).side(input.getSide())
                    .prPart(input.getPrPart()).branchRole(input.getBranchRole()).severity(input.getSeverity())
                    .body(validation.normalize(input.getBody()))
                    .suggestedFix(input.getSuggestedFix() == null ? null
                            : validation.normalize(input.getSuggestedFix())).build());
        }
        comments.saveAll(result);
        submission.attachComments(result);
        return result;
    }

    private VpcrValidationException alreadySubmitted(String message) {
        return new VpcrValidationException(
                ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_REVIEW_ALREADY_SUBMITTED, message);
    }

    private VpcrValidationException alreadySubmitted(String message, Throwable cause) {
        return new VpcrValidationException(
                ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode.PRACTICAL_REVIEW_ALREADY_SUBMITTED,
                message, cause);
    }
}
