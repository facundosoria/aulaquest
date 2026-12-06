package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Normalizes and validates the mutable parts of a VPCR submission. */
final class ReviewSubmissionValidationSupport {
    /** Maximum attempt identifier length. */
    private static final int ATTEMPT_ID_LENGTH = 36;
    /** Maximum summary length. */
    private static final int SUMMARY_LENGTH = 1000;
    /** Maximum idempotency key length. */
    private static final int IDEMPOTENCY_KEY_LENGTH = 200;
    /** Maximum comments per submission. */
    private static final int MAX_COMMENTS = 50;
    /** Valid review decisions. */
    private static final Set<String> DECISIONS = Set.of("APPROVE", "REQUEST_CHANGES", "COMMENT_ONLY");
    /** JSON mapper. */
    private final ObjectMapper objectMapper;
    /** Comment validation support. */
    private final ReviewSubmissionCommentSupport commentSupport = new ReviewSubmissionCommentSupport("FILE");

    ReviewSubmissionValidationSupport(ObjectMapper mapper) {
        this.objectMapper = mapper;
    }

    /** Normalizes a request without applying validation rules.
     * @param request request to normalize
     */
    void normalize(ReviewSubmissionRequest request) {
        request.setAttemptId(normalize(request.getAttemptId()));
        request.setDecision(normalize(request.getDecision()));
        request.setSummary(request.getSummary() == null ? null : normalize(request.getSummary()));
        request.setIdempotencyKey(request.getIdempotencyKey() == null ? null : normalize(request.getIdempotencyKey()));
        if (request.getComments() != null) {
            request.getComments().forEach(commentSupport::normalize);
        }
    }

    /** Validates the complete request and reports every invalid comment.
     * @param request normalized request
     * @param diff pinned structured diff
     */
    void validate(ReviewSubmissionRequest request, String diff) {
        List<ReviewChallengeValidationProblem> requestProblems = new ArrayList<>();
        validateRequest(request, requestProblems);
        if (!requestProblems.isEmpty()) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_SUBMISSION_INVALID,
                    "Review submission is invalid", requestProblems);
        }
        Map<String, FileDiff> files = readDiff(diff);
        List<ReviewChallengeValidationProblem> commentProblems = new ArrayList<>();
        for (int index = 0; index < request.getComments().size(); index++) {
            commentSupport.validate(request.getComments().get(index), index, files, commentProblems);
        }
        if (!commentProblems.isEmpty()) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_COMMENT_INVALID,
                    "Review comments are invalid", commentProblems);
        }
    }

    String normalize(String value) {
        return commentSupport.normalizeValue(value);
    }

    String normalizeNullable(String value) {
        return value == null ? null : normalize(value);
    }

    String defaultTarget(String targetType) {
        return commentSupport.defaultTarget(targetType);
    }

    private void validateRequest(ReviewSubmissionRequest request,
            List<ReviewChallengeValidationProblem> problems) {
        if (request.getAttemptId() == null || request.getAttemptId().isBlank()
                || request.getAttemptId().length() > ATTEMPT_ID_LENGTH) {
            problems.add(problem("attempt_id", "must be a valid attempt id"));
        }
        if (request.getDecision() == null || !DECISIONS.contains(request.getDecision())) {
            problems.add(problem("decision", "must be APPROVE, REQUEST_CHANGES or COMMENT_ONLY"));
        }
        if (request.getSummary() != null && request.getSummary().length() > SUMMARY_LENGTH) {
            problems.add(problem("summary", "must contain at most 1000 characters"));
        }
        if (request.getIdempotencyKey() != null && request.getIdempotencyKey().isBlank()) {
            problems.add(problem("idempotency_key", "must not be blank"));
        }
        if (request.getIdempotencyKey() != null && request.getIdempotencyKey().length() > IDEMPOTENCY_KEY_LENGTH) {
            problems.add(problem("idempotency_key", "must contain at most 200 characters"));
        }
        if (request.getComments() == null || request.getComments().isEmpty()) {
            problems.add(problem("comments", "must contain at least one comment"));
        } else if (request.getComments().size() > MAX_COMMENTS) {
            problems.add(problem("comments", "must contain at most 50 comments"));
        }
    }

    private Map<String, FileDiff> readDiff(String diff) {
        if (diff == null || diff.isBlank()) {
            return Map.of();
        }
        try {
            List<FileDiff> files = objectMapper.readValue(diff, new TypeReference<>() { });
            return files.stream().collect(Collectors.toMap(FileDiff::path, value -> value));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Review challenge diff is invalid", exception);
        }
    }

    private ReviewChallengeValidationProblem problem(String field, String message) {
        return new ReviewChallengeValidationProblem(null, field, message);
    }
}
