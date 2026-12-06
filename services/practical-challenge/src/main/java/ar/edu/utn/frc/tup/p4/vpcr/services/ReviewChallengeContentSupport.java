package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewContentStudentResponse;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffInput;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

/** Groups validation, diff serialization and student mapping for VPCR content. */
final class ReviewChallengeContentSupport {
    /** Student submission comment limit. */
    private static final int MAX_COMMENTS = 50;
    /** Student comment body limit. */
    private static final int MAX_BODY_CHARS = 2000;
    /** Student suggested-fix limit. */
    private static final int MAX_SUGGESTED_FIX_CHARS = 2000;
    /** Student summary limit. */
    private static final int MAX_SUMMARY_CHARS = 1000;
    /** JSON mapper. */
    private final ObjectMapper objectMapper;
    /** Structured diff service. */
    private final ReviewDiffService diffService;
    /** Local authoring validator. */
    private final ReviewChallengeAuthoringValidator validator;

    ReviewChallengeContentSupport(ObjectMapper mapper, ReviewDiffService service) {
        this.objectMapper = mapper;
        this.diffService = service;
        this.validator = new ReviewChallengeAuthoringValidator(
                new ReviewChallengeMetadataValidator(java.util.Set.of("OPEN", "DRAFT", "MERGED", "CLOSED")),
                new ReviewChallengeFileValidator(service));
    }

    void validate(ReviewChallengeRequest request) {
        validator.validate(request);
    }

    /** Validates draft format and limits without requiring complete metadata.
     * @param request draft request
     * @return blocking format problems and warnings
     */
    ReviewChallengeValidationResult validateDraft(ReviewChallengeRequest request) {
        return validator.validateDraft(request);
    }

    /** Validates the authoring contract without generating or persisting a diff.
     * @param request authoring request
     * @param requireDifference whether at least one file must change
     * @return all blocking problems and warnings
     */
    ReviewChallengeValidationResult validateAuthoring(ReviewChallengeRequest request,
            boolean requireDifference) {
        return validator.validateAuthoring(request, requireDifference);
    }

    /** Validates a persisted version using the complete READY rules.
     * @param version persisted content version
     * @return validation result
     */
    ReviewChallengeValidationResult validateVersion(ReviewContentVersionEntity version) {
        ReviewChallengeRequest.PullRequest pullRequest = toPullRequest(version);
        ReviewChallengeRequest request = ReviewChallengeRequest.builder().title(version.getTitle())
                .statement(version.getStatement()).language(version.getLanguage())
                .pullRequest(pullRequest)
                .files(version.getFiles().stream().map(file -> ReviewChallengeRequest.FileInput.builder()
                        .path(file.getPath()).originalContent(file.getOriginalContent())
                        .modifiedContent(file.getModifiedContent()).build()).toList()).build();
        return validator.validateAuthoring(request, true);
    }

    private ReviewChallengeRequest.PullRequest toPullRequest(ReviewContentVersionEntity version) {
        if (version.getPrNumber() == null && version.getPrTitle() == null
                && version.getPrDescription() == null && version.getPrAuthor() == null
                && version.getPrState() == null && version.getPrHeadBranch() == null
                && version.getPrBaseBranch() == null) {
            return null;
        }
        return ReviewChallengeRequest.PullRequest.builder().number(version.getPrNumber())
                .title(version.getPrTitle()).description(version.getPrDescription())
                .author(version.getPrAuthor()).state(version.getPrState())
                .headBranch(version.getPrHeadBranch()).baseBranch(version.getPrBaseBranch()).build();
    }

    /** Returns the file inputs in the canonical authoring shape.
     * @param request authoring request
     * @return files keyed by path in insertion order
     */
    Map<String, ReviewChallengeRequest.FileInput> normalizedFiles(ReviewChallengeRequest request) {
        return validator.normalizedFiles(request);
    }

    /** Returns the statement from the current authoring contract.
     * @param request authoring request
     * @return statement text
     */
    String statement(ReviewChallengeRequest request) {
        return validator.statement(request);
    }

    String serializeDiff(ReviewChallengeRequest request) {
        try {
            return objectMapper.writeValueAsString(generateStructuredDiff(request));
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Unable to serialize review diff", exception);
        }
    }

    List<FileDiff> generateStructuredDiff(ReviewChallengeRequest request) {
        List<DiffInput> inputs = normalizedFiles(request).values().stream()
                .sorted(java.util.Comparator.comparing(ReviewChallengeRequest.FileInput::getPath))
                .map(file -> new DiffInput(file.getPath(), file.getOriginalContent(), file.getModifiedContent()))
                .toList();
        return diffService.diff(inputs);
    }

    ReviewContentStudentResponse studentResponse(ReviewContentVersionEntity version) {
        try {
            List<FileDiff> files = objectMapper.readValue(version.getDiff() == null ? "[]" : version.getDiff(),
                    new TypeReference<>() { });
            ReviewChallengeRequest.PullRequest pullRequest = ReviewChallengeRequest.PullRequest.builder()
                    .number(version.getPrNumber()).title(version.getPrTitle()).description(version.getPrDescription())
                    .author(version.getPrAuthor()).state(version.getPrState()).headBranch(version.getPrHeadBranch())
                    .baseBranch(version.getPrBaseBranch()).build();
            List<String> conventions = version.getConventions() == null || version.getConventions().isBlank()
                    ? List.of() : List.of(version.getConventions().split("\\n"));
            return new ReviewContentStudentResponse(version.getId(), version.getTitle(), version.getStatement(),
                    version.getLanguage(), pullRequest, conventions,
                    List.of("BLOCKER", "MAJOR", "MINOR", "SUGGESTION"),
                    new ReviewContentStudentResponse.Limits(MAX_COMMENTS, MAX_BODY_CHARS,
                            MAX_SUGGESTED_FIX_CHARS, MAX_SUMMARY_CHARS),
                    new ReviewContentStudentResponse.DiffResponse(
                            files.stream().map(ReviewContentStudentResponse.FileDiffResponse::from).toList()));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored review diff is invalid", exception);
        }
    }

    ReviewContentStudentResponse studentPreviewResponse(ReviewChallengeRequest request,
            List<FileDiff> files) {
        ReviewChallengeRequest.PullRequest pullRequest = request.getPullRequest();
        return new ReviewContentStudentResponse(null, request.getTitle(), request.getStatement(),
                request.getLanguage(), pullRequest,
                request.getConventions() == null ? List.of() : List.copyOf(request.getConventions()),
                List.of("BLOCKER", "MAJOR", "MINOR", "SUGGESTION"),
                new ReviewContentStudentResponse.Limits(MAX_COMMENTS, MAX_BODY_CHARS,
                        MAX_SUGGESTED_FIX_CHARS, MAX_SUMMARY_CHARS),
                new ReviewContentStudentResponse.DiffResponse(
                        files.stream().map(ReviewContentStudentResponse.FileDiffResponse::from).toList()));
    }

}
