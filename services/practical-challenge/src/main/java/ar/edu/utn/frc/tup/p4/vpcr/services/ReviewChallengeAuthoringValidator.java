package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;

import java.util.ArrayList;
import java.util.List;

/** Coordinates local VPCR metadata and file validation. */
final class ReviewChallengeAuthoringValidator {
    /** Metadata validator. */
    private final ReviewChallengeMetadataValidator metadataValidator;
    /** File validator. */
    private final ReviewChallengeFileValidator fileValidator;

    ReviewChallengeAuthoringValidator(ReviewChallengeMetadataValidator metadataRules,
            ReviewChallengeFileValidator fileRules) {
        this.metadataValidator = metadataRules;
        this.fileValidator = fileRules;
    }

    /** Validates a draft request and preserves every structured problem.
     * @param request authoring request
     */
    void validate(ReviewChallengeRequest request) {
        ReviewChallengeValidationResult result = validateDraft(request);
        if (!result.isValid()) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID,
                    "Review challenge is invalid", result.problems());
        }
    }

    /** Validates the authoring request without generating or persisting a diff.
     * @param request authoring request
     * @param requireDifference whether at least one file must change
     * @return all blocking problems and warnings
     */
    ReviewChallengeValidationResult validateAuthoring(ReviewChallengeRequest request,
            boolean requireDifference) {
        return validateAuthoring(request, requireDifference, true, true);
    }

    /** Validates the format and limits of a draft without requiring completeness.
     * @param request draft request
     * @return blocking format problems and warnings
     */
    ReviewChallengeValidationResult validateDraft(ReviewChallengeRequest request) {
        return validateAuthoring(request, false, false, false);
    }

    private ReviewChallengeValidationResult validateAuthoring(ReviewChallengeRequest request,
            boolean requireDifference, boolean complete, boolean requireFiles) {
        List<ReviewChallengeValidationProblem> problems = new ArrayList<>();
        List<ReviewChallengeValidationProblem> warnings = new ArrayList<>();
        if (request == null) {
            problems.add(new ReviewChallengeValidationProblem(null, "request", "is required"));
        } else {
            metadataValidator.validate(request, complete, problems);
            ReviewChallengeValidationResult files = fileValidator.validate(request, requireDifference, requireFiles);
            problems.addAll(files.problems());
            warnings.addAll(files.warnings());
        }
        return new ReviewChallengeValidationResult(problems, warnings);
    }

    /** Returns file inputs in canonical authoring shape.
     * @param request authoring request
     * @return files keyed by path
     */
    java.util.Map<String, ReviewChallengeRequest.FileInput> normalizedFiles(ReviewChallengeRequest request) {
        return fileValidator.normalizedFiles(request);
    }

    /** Returns the statement from the current authoring contract.
     * @param request authoring request
     * @return statement text
     */
    String statement(ReviewChallengeRequest request) {
        return request.getStatement() == null ? "" : request.getStatement();
    }
}
