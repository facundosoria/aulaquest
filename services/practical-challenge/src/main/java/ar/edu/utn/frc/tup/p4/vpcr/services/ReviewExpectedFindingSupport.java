package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewExpectedFindingResponse;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingAnchorEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewExpectedFindingEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Maps valid private authoring findings to persistence and response models. */
final class ReviewExpectedFindingSupport {
    /** D36 identity calculator. */
    private final ReviewAnchorIdentitySupport identity;
    /** Finding validator. */
    private final ReviewExpectedFindingValidator validator;
    /** JSON mapper for persisted diffs. */
    private final ObjectMapper objectMapper;

    /** Creates finding support.
     * @param mapper JSON mapper for persisted diffs
     */
    ReviewExpectedFindingSupport(ObjectMapper mapper) {
        identity = new ReviewAnchorIdentitySupport();
        validator = new ReviewExpectedFindingValidator(identity);
        objectMapper = mapper;
    }

    /** Converts request findings to entities after validating every anchor.
     * @param request authoring request
     * @param version draft version
     * @param requireValidFinding whether at least one valid finding is required
     * @return finding entities
     */
    List<ReviewExpectedFindingEntity> toEntities(ReviewChallengeRequest request,
            ReviewContentVersionEntity version, boolean requireValidFinding) {
        List<ReviewChallengeRequest.ExpectedFindingInput> inputs = request.getExpectedFindings() == null
                ? List.of() : request.getExpectedFindings();
        List<FileDiff> files = readDiff(version.getDiff());
        Map<String, FileDiff> byPath = files.stream().collect(Collectors.toMap(FileDiff::path, Function.identity()));
        String diffHash = identity.diffHash(files);
        List<ReviewChallengeValidationProblem> problems = validator.validate(inputs, byPath, diffHash,
                requireValidFinding);
        if (!problems.isEmpty()) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID,
                    "Expected findings are invalid", problems);
        }
        return inputs.stream().map(input -> toEntity(input, version, byPath, diffHash)).toList();
    }

    /** Maps persisted findings to the private authoring response.
     * @param version content version
     * @return private finding projections
     */
    List<ReviewExpectedFindingResponse> responses(ReviewContentVersionEntity version) {
        return version.getExpectedFindings().stream().map(finding -> new ReviewExpectedFindingResponse(
                finding.getTitle(), finding.getSeverity(), finding.getFilePath(),
                finding.getAnchors().stream().map(anchor -> new ReviewExpectedFindingResponse.Anchor(
                        anchor.getSide(), anchor.getStartLine(), anchor.getEndLine(), anchor.getDiffHash(),
                        anchor.getFingerprint(), anchor.isStale())).toList(), finding.getExplanation())).toList();
    }

    /** Validates persisted findings before READY.
     * @param version version being published
     * @return READY validation problems
     */
    List<ReviewChallengeValidationProblem> validateReady(ReviewContentVersionEntity version) {
        List<FileDiff> files = readDiff(version.getDiff());
        Map<String, FileDiff> byPath = files.stream().collect(Collectors.toMap(FileDiff::path, Function.identity()));
        return validator.validatePersisted(version, byPath, identity.diffHash(files));
    }

    /** Validates persisted findings without the READY minimum.
     * @param version draft or published version
     * @return finding validation problems
     */
    List<ReviewChallengeValidationProblem> validateDraft(ReviewContentVersionEntity version) {
        List<FileDiff> files = readDiff(version.getDiff());
        Map<String, FileDiff> byPath = files.stream().collect(Collectors.toMap(FileDiff::path, Function.identity()));
        return validator.validatePersisted(version, byPath, identity.diffHash(files), false);
    }

    /** Copies findings from a READY version and reconciles them against a new draft.
     * @param previous previous immutable version
     * @param current new draft version
     * @return reconciled private findings
     */
    List<ReviewExpectedFindingEntity> reconcile(ReviewContentVersionEntity previous,
            ReviewContentVersionEntity current) {
        Map<String, FileDiff> oldFiles = readDiff(previous.getDiff()).stream()
                .collect(Collectors.toMap(FileDiff::path, Function.identity()));
        Map<String, FileDiff> newFiles = readDiff(current.getDiff()).stream()
                .collect(Collectors.toMap(FileDiff::path, Function.identity()));
        String newHash = identity.diffHash(newFiles.values().stream().toList());
        return previous.getExpectedFindings().stream().map(finding -> {
            ReviewExpectedFindingEntity copy = ReviewExpectedFindingEntity.builder().version(current)
                    .title(finding.getTitle()).severity(finding.getSeverity()).filePath(finding.getFilePath())
                    .explanation(finding.getExplanation()).build();
            FileDiff oldFile = oldFiles.get(finding.getFilePath());
            FileDiff newFile = newFiles.get(finding.getFilePath());
            finding.getAnchors().forEach(anchor -> copy.getAnchors().add(reconciledAnchor(
                    copy, anchor, oldFile, newFile, newHash)));
            return copy;
        }).toList();
    }

    private ReviewExpectedFindingAnchorEntity reconciledAnchor(ReviewExpectedFindingEntity finding,
            ReviewExpectedFindingAnchorEntity previous, FileDiff oldFile, FileDiff newFile, String diffHash) {
        ReviewAnchorIdentitySupport.Reconciliation result = oldFile == null || newFile == null
                ? new ReviewAnchorIdentitySupport.Reconciliation(true, null, null)
                : identity.reconcile(oldFile, newFile, previous.getSide(), previous.getStartLine(),
                        previous.getEndLine());
        boolean shifted = !result.stale() && (!Objects.equals(result.startLine(), previous.getStartLine())
                || !Objects.equals(result.endLine(), previous.getEndLine()));
        return ReviewExpectedFindingAnchorEntity.builder().finding(finding).position(previous.getPosition())
                .side(previous.getSide()).startLine(previous.getStartLine()).endLine(previous.getEndLine())
                .diffHash(diffHash).fingerprint(previous.getFingerprint())
                .stale(result.stale() || shifted).build();
    }

    private ReviewExpectedFindingEntity toEntity(ReviewChallengeRequest.ExpectedFindingInput input,
            ReviewContentVersionEntity version, Map<String, FileDiff> files, String diffHash) {
        ReviewExpectedFindingEntity finding = ReviewExpectedFindingEntity.builder().version(version)
                .title(input.getTitle()).severity(input.getSeverity()).filePath(input.getFilePath())
                .explanation(input.getExplanation()).build();
        List<ReviewChallengeRequest.ExpectedFindingAnchorInput> anchors = input.getAnchors();
        for (int index = 0; index < anchors.size(); index++) {
            ReviewChallengeRequest.ExpectedFindingAnchorInput inputAnchor = anchors.get(index);
            FileDiff file = files.get(input.getFilePath());
            boolean stale = !diffHash.equals(inputAnchor.getDiffHash())
                    || !identity.fingerprint(file, inputAnchor.getSide(), inputAnchor.getStartLine(),
                    inputAnchor.getEndLine()).equals(inputAnchor.getFingerprint());
            finding.getAnchors().add(ReviewExpectedFindingAnchorEntity.builder().finding(finding)
                    .position(index).side(inputAnchor.getSide()).startLine(inputAnchor.getStartLine())
                    .endLine(inputAnchor.getEndLine()).diffHash(inputAnchor.getDiffHash())
                    .fingerprint(inputAnchor.getFingerprint()).stale(stale).build());
        }
        return finding;
    }

    private List<FileDiff> readDiff(String diff) {
        if (diff == null || diff.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(diff, new TypeReference<>() { });
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored review diff is invalid", exception);
        }
    }
}
