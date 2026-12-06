package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengePreviewResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewContentStudentResponse;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLine;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewAnchorPreviewResponse;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;

/** Generates non-persistent VPCR previews. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ReviewChallengePreviewService {
    /** Original diff side. */
    private static final String OLD_SIDE = "OLD";
    /** Modified diff side. */
    private static final String NEW_SIDE = "NEW";

    /** JSON mapper. */
    private final ObjectMapper objectMapper;
    /** Content validation and diff support. */
    private final ReviewChallengeContentSupport contentSupport;
    /** Authoring service, which owns the challenge language and access checks. */
    private ReviewChallengeService authoringService;

    /** Creates the preview service.
     * @param mapper JSON mapper
     */
    public ReviewChallengePreviewService(ObjectMapper mapper) {
        this.objectMapper = mapper;
        this.contentSupport = new ReviewChallengeContentSupport(mapper, new ReviewDiffService());
    }

    /**
     * Wires the authoring service so previews apply the same challenge-language and access rules as a save.
     * @param service authoring service
     */
    @Autowired(required = false)
    public void setAuthoringService(ReviewChallengeService service) {
        this.authoringService = service;
    }

    /** Generates the legacy serialized preview used by direct callers.
     * @param request preview request
     * @return serialized structured diff
     */
    String preview(ReviewChallengeRequest request) {
        contentSupport.validate(request);
        try {
            return objectMapper.writeValueAsString(contentSupport.generateStructuredDiff(request));
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Unable to serialize review diff", exception);
        }
    }

    /** Generates the student preview projection.
     * @param request preview request
     * @return typed student preview
     */
    @Transactional(readOnly = true)
    ReviewContentStudentResponse previewStructured(ReviewChallengeRequest request) {
        contentSupport.validate(request);
        try {
            var files = contentSupport.generateStructuredDiff(request);
            return contentSupport.studentPreviewResponse(request, files);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Unable to generate review diff", exception);
        }
    }

    /**
     * Generates the authoring preview contract after applying the challenge language and access rules.
     * @param challengeId practical challenge identifier
     * @param callerId authenticated author
     * @param request preview request
     * @return structured files and validation warnings
     */
    @Transactional(readOnly = true)
    public ReviewChallengePreviewResponse previewAuthoring(String challengeId, String callerId,
            ReviewChallengeRequest request) {
        requireAuthoringService().authorizeAuthoringContent(challengeId, callerId, request);
        return previewAuthoring(request);
    }

    /** Generates the authoring preview contract.
     * @param request preview request
     * @return structured files and validation warnings
     */
    @Transactional(readOnly = true)
    ReviewChallengePreviewResponse previewAuthoring(ReviewChallengeRequest request) {
        ReviewChallengeValidationResult validation = contentSupport.validateDraft(request);
        if (!validation.isValid()) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID,
                    "Review challenge is invalid", validation.problems());
        }
        var fileDiffs = contentSupport.generateStructuredDiff(request);
        String diffHash = new ReviewAnchorIdentitySupport().diffHash(fileDiffs);
        var files = fileDiffs.stream()
                .map(ReviewChallengePreviewResponse.DiffFile::from).toList();
        return new ReviewChallengePreviewResponse(files, validation.warnings().stream()
                .map(ReviewChallengeValidationProblem::message).toList(), diffHash);
    }

    /**
     * Previews the identity of an anchor after applying the challenge language and access rules.
     * @param challengeId practical challenge identifier
     * @param callerId authenticated author
     * @param content current unsaved authoring draft
     * @param filePath repository-relative file path
     * @param side diff side (OLD or NEW)
     * @param startLine inclusive first line
     * @param endLine inclusive last line
     * @return diff hash, fingerprint, validity and problems
     */
    @Transactional(readOnly = true)
    public ReviewAnchorPreviewResponse anchorPreview(String challengeId, String callerId,
            ReviewChallengeRequest content, String filePath, String side, Integer startLine, Integer endLine) {
        requireAuthoringService().authorizeAuthoringContent(challengeId, callerId, content);
        return anchorPreview(content, filePath, side, startLine, endLine);
    }

    /** Previews the identity of an anchor on the served diff without persisting.
     * @param content current unsaved authoring draft
     * @param filePath repository-relative file path
     * @param side diff side (OLD or NEW)
     * @param startLine inclusive first line
     * @param endLine inclusive last line
     * @return diff hash, fingerprint, validity and problems
     */
    ReviewAnchorPreviewResponse anchorPreview(ReviewChallengeRequest content,
            String filePath, String side, Integer startLine, Integer endLine) {
        List<ReviewChallengeValidationProblem> problems = new ArrayList<>();
        if (content == null) {
            problems.add(new ReviewChallengeValidationProblem(null, "content", "is required"));
            return new ReviewAnchorPreviewResponse(null, null, false, problems);
        }
        addAnchorArgumentProblems(problems, filePath, side, startLine, endLine);
        if (!problems.isEmpty()) {
            return new ReviewAnchorPreviewResponse(null, null, false, problems);
        }
        ReviewChallengeValidationResult validation = contentSupport.validateDraft(content);
        if (!validation.isValid()) {
            problems.addAll(validation.problems());
            return new ReviewAnchorPreviewResponse(null, null, false, problems);
        }
        List<FileDiff> files = contentSupport.generateStructuredDiff(content);
        String diffHash = new ReviewAnchorIdentitySupport().diffHash(files);
        FileDiff file = files.stream()
                .filter(f -> filePath.equals(f.path())).findFirst().orElse(null);
        if (file == null) {
            problems.add(new ReviewChallengeValidationProblem(null, "anchor.file_path",
                    "file is not present in the diff"));
            return new ReviewAnchorPreviewResponse(diffHash, null, false, problems);
        }
        ReviewAnchorIdentitySupport identity = new ReviewAnchorIdentitySupport();
        List<DiffLine> selected = identity.select(file, side, startLine, endLine);
        if (!coversRange(selected, side, startLine, endLine)) {
            problems.add(new ReviewChallengeValidationProblem(null, "anchor",
                    "range is not present in the " + side + " side of the diff"));
            return new ReviewAnchorPreviewResponse(diffHash, null, false, problems);
        }
        String fingerprint = identity.fingerprint(file, side, startLine, endLine);
        return new ReviewAnchorPreviewResponse(diffHash, fingerprint, true, problems);
    }

    private static void addAnchorArgumentProblems(List<ReviewChallengeValidationProblem> problems,
            String filePath, String side, Integer startLine, Integer endLine) {
        if (filePath == null || filePath.isBlank()) {
            problems.add(new ReviewChallengeValidationProblem(null, "anchor.file_path", "is required"));
        }
        if (!OLD_SIDE.equals(side) && !NEW_SIDE.equals(side)) {
            problems.add(new ReviewChallengeValidationProblem(null, "anchor.side", "must be OLD or NEW"));
        }
        if (startLine == null || startLine < 1) {
            problems.add(new ReviewChallengeValidationProblem(null, "anchor.start_line", "must be >= 1"));
        }
        if (endLine == null || endLine < 1) {
            problems.add(new ReviewChallengeValidationProblem(null, "anchor.end_line", "must be >= 1"));
        }
        if (startLine != null && endLine != null && endLine < startLine) {
            problems.add(new ReviewChallengeValidationProblem(null, "anchor.end_line",
                    "must be >= start_line"));
        }
    }

    private static boolean coversRange(List<DiffLine> selected, String side, Integer startLine, Integer endLine) {
        if (selected.isEmpty() || selected.size() != endLine - startLine + 1) {
            return false;
        }
        boolean old = OLD_SIDE.equals(side);
        DiffLine first = selected.get(0);
        DiffLine last = selected.get(selected.size() - 1);
        return startLine.equals(old ? first.oldLine() : first.newLine())
                && endLine.equals(old ? last.oldLine() : last.newLine());
    }

    private ReviewChallengeService requireAuthoringService() {
        if (authoringService == null) {
            throw new IllegalStateException("Review authoring service is unavailable");
        }
        return authoringService;
    }
}

