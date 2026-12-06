package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeAuthoringResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewContentVersionJpaRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** Builds the DTO used by VPCR authoring reads. */
final class ReviewChallengeAuthoringSupport {
    /** Default pull-request author per authoring language. */
    private static final Map<String, String> DEFAULT_AUTHORS = Map.of(
            "es", "compañero",
            "en", "classmate",
            "pt", "colega");
    /** Default author used when the authoring language is not supported. */
    private static final String FALLBACK_AUTHOR = "classmate";
    /** Highest pull-request number the publication step assigns. */
    private static final int MAX_DEFAULT_NUMBER = 200;
    /** Version repository. */
    private final ReviewContentVersionJpaRepository versionRepository;
    /** Expected finding mapper. */
    private final ReviewExpectedFindingSupport findingSupport;
    /** Authoring validation support. */
    private final ReviewChallengeContentSupport contentSupport;

    ReviewChallengeAuthoringSupport(ReviewContentVersionJpaRepository versions,
            ReviewExpectedFindingSupport findings, ReviewChallengeContentSupport content) {
        this.versionRepository = versions;
        this.findingSupport = findings;
        this.contentSupport = content;
    }

    /**
     * Fills the optional pull-request number and author when the teacher left
     * them empty. The values are applied in memory before validation, so the
     * published version and its content hash carry the same values.
     * @param version persisted content version
     * @param language authoring language of the request, may be null
     */
    void applyPullRequestDefaults(ReviewContentVersionEntity version, String language) {
        if (version.getPrNumber() == null) {
            version.setPrNumber(ThreadLocalRandom.current().nextInt(1, MAX_DEFAULT_NUMBER + 1));
        }
        if (version.getPrAuthor() == null || version.getPrAuthor().isBlank()) {
            version.setPrAuthor(defaultAuthor(language));
        }
    }

    private static String defaultAuthor(String language) {
        if (language == null) {
            return FALLBACK_AUTHOR;
        }
        return DEFAULT_AUTHORS.getOrDefault(language, FALLBACK_AUTHOR);
    }

    /** Maps an aggregate or its requested version without exposing JPA entities.
     * @param entity challenge aggregate
     * @param requestedVersion requested version, or null for current
     * @return authoring response
     */
    ReviewChallengeAuthoringResponse response(ReviewChallengeEntity entity, Integer requestedVersion) {
        ReviewContentVersionEntity version = versionRepository == null || entity.getId() == null
                ? null : versionRepository.findByContentIdAndVersionNumber(entity.getId(),
                        requestedVersion == null ? entity.getVersionNumber() : requestedVersion).orElse(null);
        if (requestedVersion != null && version == null) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                    "Review challenge content version not found");
        }
        if (version == null) {
            return new ReviewChallengeAuthoringResponse(
                    entity.getTitle(),
                    entity.getDescription(),
                    null,
                    null,
                    List.of(),
                    List.of(),
                    null,
                    entity.getVersionNumber(),
                    entity.getLockVersion(),
                    entity.getStatus(),
                    entity.getContentHash(),
                    null,
                    List.of(),
                    List.of(),
                    List.of());
        }
        ReviewChallengeRequest.PullRequest pullRequest = ReviewChallengeRequest.PullRequest.builder()
                .number(version.getPrNumber()).title(version.getPrTitle()).description(version.getPrDescription())
                .author(version.getPrAuthor()).state(version.getPrState()).headBranch(version.getPrHeadBranch())
                .baseBranch(version.getPrBaseBranch()).build();
        List<String> conventions = version.getConventions() == null || version.getConventions().isBlank()
                ? List.of() : List.of(version.getConventions().split("\\n"));
        List<ReviewChallengeRequest.FileInput> files = version.getFiles().stream()
                .sorted(java.util.Comparator.comparing(
                        ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentFileEntity::getPosition))
                .map(file -> ReviewChallengeRequest.FileInput.builder().path(file.getPath())
                        .originalContent(file.getOriginalContent()).modifiedContent(file.getModifiedContent()).build())
                .toList();
        ReviewChallengeRequest diffRequest = ReviewChallengeRequest.builder().title(version.getTitle())
                .statement(version.getStatement()).language(version.getLanguage())
                .files(files).build();
        List<FileDiff> fileDiffs = contentSupport.generateStructuredDiff(diffRequest);
        String diffHash = informationalDiffHash(fileDiffs);
        ReviewChallengeValidationResult validation = contentSupport.validateVersion(version);
        List<ReviewChallengeValidationProblem> problems = new ArrayList<>(validation.problems());
        problems.addAll(findingSupport.validateDraft(version));
        return new ReviewChallengeAuthoringResponse(version.getTitle(), version.getStatement(), version.getLanguage(),
                pullRequest, conventions, files,
                version.getId(), version.getVersionNumber(), entity.getLockVersion(), version.getStatus(),
                version.getContentHash(), diffHash, problems, validation.warnings(), findingSupport.responses(version));
    }

    /**
     * The hash is informational: a bad draft must not break the read.
     * @param fileDiffs the diffs of the draft
     * @return the diff hash, or null when the draft cannot be hashed
     */
    private static String informationalDiffHash(List<FileDiff> fileDiffs) {
        try {
            return new ReviewAnchorIdentitySupport().diffHash(fileDiffs);
        } catch (RuntimeException failure) {
            return null;
        }
    }
}
