package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentFileEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewContentVersionJpaRepository;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeSet;

/** Persists mutable VPCR drafts without changing immutable READY versions. */
final class ReviewChallengeVersionSupport {
    /** Initial content version number. */
    private static final int FIRST_VERSION = 1;
    /** Version repository. */
    private final ReviewContentVersionJpaRepository versionRepository;
    /** Content mapping and validation support. */
    private final ReviewChallengeContentSupport contentSupport;
    /** Expected finding validation and mapping. */
    private final ReviewExpectedFindingSupport findingSupport;

    ReviewChallengeVersionSupport(ReviewContentVersionJpaRepository versions,
            ReviewChallengeContentSupport support, ReviewExpectedFindingSupport findings) {
        this.versionRepository = versions;
        this.contentSupport = support;
        this.findingSupport = findings;
    }

    /** Stores the draft corresponding to an aggregate.
     * @param aggregate challenge aggregate
     * @param request draft request
     */
    void persistDraftVersion(ReviewChallengeEntity aggregate, ReviewChallengeRequest request) {
        if (aggregate == null || aggregate.getId() == null) {
            return;
        }
        int number = aggregate.getVersionNumber() == null ? FIRST_VERSION : aggregate.getVersionNumber();
        ReviewContentVersionEntity version = versionRepository
                .findByContentIdAndVersionNumber(aggregate.getId(), number).orElse(null);
        boolean created = version == null;
        if (version == null) {
            version = createDraft(aggregate, request, number);
        } else if (version.isReady()) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID,
                    "A READY VPCR version is immutable");
        }
        applyMetadata(version, request);
        persistFiles(version, request);
        if (request.getExpectedFindings() == null && created && number > FIRST_VERSION) {
            ReviewContentVersionEntity currentVersion = version;
            versionRepository.findByContentIdAndVersionNumber(aggregate.getId(), number - 1)
                    .ifPresent(previous -> currentVersion.setExpectedFindings(
                            findingSupport.reconcile(previous, currentVersion)));
        } else if (request.getExpectedFindings() != null) {
            version.setExpectedFindings(findingSupport.toEntities(request, version, false));
        }
        versionRepository.save(version);
    }

    private ReviewContentVersionEntity createDraft(ReviewChallengeEntity aggregate,
            ReviewChallengeRequest request, int number) {
        return ReviewContentVersionEntity.builder().content(aggregate).versionNumber(number).status("DRAFT")
                .title(request.getTitle() == null ? "" : request.getTitle()).statement(contentSupport.statement(request))
                .language(request.getLanguage())
                .prNumber(request.getPullRequest() == null ? null : request.getPullRequest().getNumber())
                .prTitle(request.getPullRequest() == null ? null : request.getPullRequest().getTitle())
                .prDescription(request.getPullRequest() == null ? null : request.getPullRequest().getDescription())
                .prAuthor(request.getPullRequest() == null ? null : request.getPullRequest().getAuthor())
                .prState(pullRequestState(request))
                .prHeadBranch(request.getPullRequest() == null ? null : request.getPullRequest().getHeadBranch())
                .prBaseBranch(request.getPullRequest() == null ? null : request.getPullRequest().getBaseBranch())
                .diff(contentSupport.serializeDiff(request))
                .files(new ArrayList<>()).build();
    }

    private void applyMetadata(ReviewContentVersionEntity version, ReviewChallengeRequest request) {
        String statement = contentSupport.statement(request);
        version.setTitle(request.getTitle() == null ? "" : request.getTitle());
        version.setStatement(statement);
        version.setLanguage(request.getLanguage());
        ReviewChallengeRequest.PullRequest pullRequest = request.getPullRequest();
        version.setPrNumber(pullRequest == null ? null : pullRequest.getNumber());
        version.setPrTitle(pullRequest == null ? null : pullRequest.getTitle());
        version.setPrDescription(pullRequest == null ? null : pullRequest.getDescription());
        version.setPrAuthor(pullRequest == null ? null : pullRequest.getAuthor());
        version.setPrState(pullRequestState(request));
        version.setPrHeadBranch(pullRequest == null ? null : pullRequest.getHeadBranch());
        version.setPrBaseBranch(pullRequest == null ? null : pullRequest.getBaseBranch());
        version.setConventions(request.getConventions() == null ? null : String.join("\n", request.getConventions()));
        version.setDiff(contentSupport.serializeDiff(request));
    }

    private static String pullRequestState(ReviewChallengeRequest request) {
        String state = request.getPullRequest() == null ? null : request.getPullRequest().getState();
        return state == null || state.isBlank() ? null : state;
    }

    private void persistFiles(ReviewContentVersionEntity version, ReviewChallengeRequest request) {
        int position = 0;
        var files = contentSupport.normalizedFiles(request);
        Map<String, ReviewContentFileEntity> existing = new HashMap<>();
        for (ReviewContentFileEntity file : version.getFiles()) {
            existing.put(file.getPath(), file);
        }
        for (String path : new TreeSet<>(files.keySet())) {
            var file = files.get(path);
            ReviewContentFileEntity current = existing.remove(path);
            if (current == null) {
                version.getFiles().add(ReviewContentFileEntity.builder().version(version).path(path)
                        .position(position++).originalContent(file.getOriginalContent())
                        .modifiedContent(file.getModifiedContent()).build());
            } else {
                current.setPosition(position++);
                current.setOriginalContent(file.getOriginalContent());
                current.setModifiedContent(file.getModifiedContent());
            }
        }
        version.getFiles().removeIf(file -> !files.containsKey(file.getPath()));
    }
}
