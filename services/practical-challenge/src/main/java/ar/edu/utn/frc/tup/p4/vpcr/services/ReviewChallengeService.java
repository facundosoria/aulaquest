package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException;
import ar.edu.utn.frc.tup.p4.services.ChallengeLanguagePolicy;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeAuthoringResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewContentStatusResponse;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.vpcr.repositories.ReviewContentVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.vpcr.exceptions.VpcrValidationException;
import org.springframework.beans.factory.annotation.Autowired;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.List;
import java.util.Optional;
import java.util.Objects;

/** Application service for VPCR authoring and published content. */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ReviewChallengeService {
    /** Published content status. */
    private static final String READY_STATUS = "READY";
    /** Stable authoring validation message. */
    private static final String INVALID_CHALLENGE_MESSAGE = "Review challenge is invalid";
    /** Challenge authoring repository. */
    private final ReviewChallengeJpaRepository repository;
    /** Practical challenge repository. */
    private final PracticalChallengeJpaRepository challengeRepository;
    /** Immutable version repository. */
    private final ReviewContentVersionJpaRepository versionRepository;
    /** Content validation and mapping support. */
    private final ReviewChallengeContentSupport contentSupport;
    /** Draft version persistence support. */
    private final ReviewChallengeVersionSupport versionSupport;
    /** Authoring response mapping support. */
    private final ReviewChallengeAuthoringSupport authoringSupport;
    /** Private expected finding support. */
    private final ReviewExpectedFindingSupport findingSupport;
    /** Canonical content hash support. */
    private final ReviewContentHashSupport hashSupport;
    /** Shared challenge ownership and course access support. */
    private final ReviewChallengeAccessSupport accessSupport;
    /** Creation policy, so authoring follows the same language switch as creation. */
    private final ChallengeLanguagePolicy languagePolicy;

    /**
     * Creates the authoring service with the shared teacher access policy.
     * @param challengeContentRepository content repository
     * @param mapper JSON mapper
     * @param challenges practical challenge repository
     * @param versions immutable version repository
     * @param accessPolicy shared course membership policy
     * @param challengeLanguagePolicy creation policy of the challenge language
     */
    @Autowired
    public ReviewChallengeService(ReviewChallengeJpaRepository challengeContentRepository,
            ObjectMapper mapper,
            PracticalChallengeJpaRepository challenges,
            ReviewContentVersionJpaRepository versions,
            TeachingCourseAccessPolicy accessPolicy,
            ChallengeLanguagePolicy challengeLanguagePolicy) {
        this.repository = challengeContentRepository;
        this.challengeRepository = challenges;
        this.versionRepository = versions;
        this.accessSupport = new ReviewChallengeAccessSupport(challenges, accessPolicy);
        this.languagePolicy = challengeLanguagePolicy;
        this.contentSupport = new ReviewChallengeContentSupport(mapper, new ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService());
        this.findingSupport = new ReviewExpectedFindingSupport(mapper);
        this.hashSupport = new ReviewContentHashSupport(mapper);
        this.versionSupport = createVersionSupport(versions, contentSupport, findingSupport);
        this.authoringSupport = new ReviewChallengeAuthoringSupport(versions, findingSupport, contentSupport);
    }

    private static ReviewChallengeVersionSupport createVersionSupport(
            ReviewContentVersionJpaRepository versions, ReviewChallengeContentSupport support,
            ReviewExpectedFindingSupport findings) {
        return versions == null ? null : new ReviewChallengeVersionSupport(versions, support, findings);
    }

    /** Secure authoring entry point. Subclasses must preserve ownership checks.
     * @param challengeId challenge identifier
     * @param callerId authenticated caller
     * @param request content request
     * @return persisted draft
     */
    @Transactional
    public ReviewChallengeEntity createChallenge(String challengeId, String callerId,
            ReviewChallengeRequest request) {
        if (challengeRepository == null) {
            throw new IllegalStateException("Challenge ownership policy is unavailable");
        }
        PracticalChallengeEntity challenge = accessSupport.requireOwner(challengeId, callerId);
        ProgrammingLanguage challengeLanguage = accessSupport.challengeLanguage(challenge);
        requireAuthoringLanguage(challengeLanguage);
        if (request != null) {
            applyEffectiveLanguage(request, challengeLanguage);
        }
        contentSupport.validate(request);
        ReviewChallengeEntity current = repository.findByChallengeId(challengeId).orElse(null);
        if (current != null) {
            requireCurrentVersion(current, request);
        }
        ReviewChallengeEntity saved;
        if (current == null) {
            saved = repository.save(buildEntity(challengeId, request));
        } else {
            if (READY_STATUS.equals(current.getStatus())) {
                current.setVersionNumber(current.getVersionNumber() + 1);
            }
            applyDraft(current, request);
            saved = repository.save(current);
        }
        if (versionSupport != null) {
            versionSupport.persistDraftVersion(saved, request);
        }
        return saved;
    }

    private void requireCurrentVersion(ReviewChallengeEntity current, ReviewChallengeRequest request) {
        if (!Objects.equals(current.getLockVersion(), request.getLockVersion())) {
            throw new VpcrValidationException(PracticalErrorCode.CONFLICT,
                    "The VPCR draft was modified after it was read");
        }
    }

    private void requireAuthoringLanguage(ProgrammingLanguage language) {
        if (languagePolicy == null) {
            return;
        }
        try {
            languagePolicy.requireCreatable(ChallengeType.VIRTUAL_PEER_CODE_REVIEW, language);
        } catch (UnsupportedLanguageException refused) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID,
                    INVALID_CHALLENGE_MESSAGE,
                    List.of(new ReviewChallengeValidationProblem(null, "language", refused.getMessage())), refused);
        }
    }

    private static void applyEffectiveLanguage(ReviewChallengeRequest request,
            ProgrammingLanguage challengeLanguage) {
        String normalized = VpcrLanguages.normalize(request.getLanguage());
        if (normalized == null) {
            request.setLanguage(challengeLanguage.name());
            return;
        }
        ProgrammingLanguage requested = VpcrLanguages.parse(normalized).orElseThrow(() ->
                new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID,
                        INVALID_CHALLENGE_MESSAGE,
                        List.of(new ReviewChallengeValidationProblem(null, "language",
                                "must be one of " + VpcrLanguages.acceptedDescription()))));
        if (requested != challengeLanguage) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID,
                    INVALID_CHALLENGE_MESSAGE,
                    List.of(new ReviewChallengeValidationProblem(null, "language",
                            "must match the challenge language " + challengeLanguage.name())));
        }
        request.setLanguage(challengeLanguage.name());
    }

    /** Saves a draft and returns the authoring projection.
     * @param challengeId practical challenge identifier
     * @param callerId authenticated author
     * @param request draft request
     * @return authoring response without persistence internals
     */
    @Transactional
    public ReviewChallengeAuthoringResponse saveDraft(String challengeId, String callerId,
            ReviewChallengeRequest request) {
        ReviewChallengeEntity saved = createChallenge(challengeId, callerId, request);
        return findAuthoringByChallengeId(challengeId, callerId)
                .orElseGet(() -> authoringSupport.response(saved, null));
    }

    /** Applies a request to a mutable draft aggregate.
     * @param entity draft aggregate
     * @param request content request
     */
    private void applyDraft(ReviewChallengeEntity entity, ReviewChallengeRequest request) {
        contentSupport.validate(request);
        entity.setTitle(request.getTitle() == null ? "" : request.getTitle());
        entity.setDescription(contentSupport.statement(request));
        entity.setDiff(contentSupport.serializeDiff(request));
        entity.setStatus("DRAFT");
        entity.setContentHash(null);
    }

    /** Builds a new aggregate from a request.
     * @param challengeId challenge identifier
     * @param request content request
     * @return new aggregate
     */
    private ReviewChallengeEntity buildEntity(String challengeId, ReviewChallengeRequest request) {
        String diff = contentSupport.serializeDiff(request);

        return ReviewChallengeEntity.builder()
            .challengeId(challengeId)
            .title(request.getTitle() == null ? "" : request.getTitle())
            .description(contentSupport.statement(request))
            .diff(diff)
            .build();
    }

    /* version persistence moved to ReviewChallengeVersionSupport */
    /** Resolves the current READY version when an inline attempt starts.
     * @param challengeId challenge identifier
     * @return immutable version identifier
     */
    @Transactional(readOnly = true)
    public UUID resolveReadyVersionForAttempt(String challengeId) {
        if (versionRepository == null) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED,
                    "VPCR versioning is unavailable");
        }
        ReviewChallengeEntity aggregate = repository.findByChallengeId(challengeId)
                .orElseThrow(() -> new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED,
                        "Review challenge content is not ready"));
        return versionRepository.findFirstByContentIdAndStatusOrderByVersionNumberDesc(aggregate.getId(), READY_STATUS)
                .map(ReviewContentVersionEntity::getId)
                .orElseThrow(() -> new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_PUBLISHED,
                        "Review challenge version is not ready"));
    }

    /** Finds challenge content for a teacher assigned to its course.
     * @param challengeId challenge identifier
     * @param callerId authenticated caller
     * @return optional content
     */
    @Transactional(readOnly = true)
    public Optional<ReviewChallengeEntity> findByChallengeId(String challengeId, String callerId) {
        accessSupport.requireTeacherAccess(challengeId, callerId);
        return repository.findByChallengeId(challengeId);
    }

    /** Finds the authoring projection without exposing a persistence entity.
     * @param challengeId challenge identifier
     * @param callerId authenticated author
     * @return optional authoring response
     */
    @Transactional(readOnly = true)
    public Optional<ReviewChallengeAuthoringResponse> findAuthoringByChallengeId(String challengeId,
            String callerId) {
        return findAuthoringByChallengeId(challengeId, callerId, null);
    }

    /** Finds an authoring projection for a requested content version.
     * @param challengeId challenge identifier
     * @param callerId authenticated author
     * @param requestedVersion requested version, or null for the current version
     * @return optional authoring response
     */
    @Transactional(readOnly = true)
    public Optional<ReviewChallengeAuthoringResponse> findAuthoringByChallengeId(String challengeId,
            String callerId, Integer requestedVersion) {
        Optional<ReviewChallengeEntity> result = findByChallengeId(challengeId, callerId);
        return result.map(entity -> authoringSupport.response(entity, requestedVersion));
    }

    /** Reports whether the VPCR content of a challenge is READY and which version
     * carries it. Content readiness is distinct from challenge publication in the
     * Engine lifecycle: a READY version means authoring content is frozen, not that
     * the Engine has published the challenge.
     * @param challengeId challenge identifier
     * @param callerId authenticated caller (teacher of the course or owner)
     * @return content readiness and the READY version number, null when not ready
     * @throws VpcrValidationException with {@link PracticalErrorCode#PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND}
     *         when no VPCR content exists for the challenge
     */
    @Transactional(readOnly = true)
    public ReviewContentStatusResponse contentStatus(String challengeId, String callerId) {
        ReviewChallengeEntity entity = findByChallengeId(challengeId, callerId)
                .orElseThrow(() -> new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                        "Review challenge content not found"));
        boolean ready = READY_STATUS.equals(entity.getStatus());
        Integer versionNumber = ready ? entity.getVersionNumber() : null;
        return new ReviewContentStatusResponse(ready, versionNumber);
    }

    /**
     * Checks access to a teacher-facing VPCR operation without changing content.
     * @param challengeId practical challenge identifier
     * @param callerId authenticated teacher
     * @return the owned challenge
     */
    @Transactional(readOnly = true)
    public PracticalChallengeEntity authorizeAuthoringAccess(String challengeId, String callerId) {
        return accessSupport.requireOwner(challengeId, callerId);
    }

    /**
     * Authorizes a preview and applies the challenge language to its content.
     * @param challengeId practical challenge identifier
     * @param callerId authenticated teacher
     * @param content preview content, may be null
     */
    @Transactional(readOnly = true)
    public void authorizeAuthoringContent(String challengeId, String callerId, ReviewChallengeRequest content) {
        PracticalChallengeEntity challenge = accessSupport.requireOwner(challengeId, callerId);
        ProgrammingLanguage challengeLanguage = accessSupport.challengeLanguage(challenge);
        requireAuthoringLanguage(challengeLanguage);
        if (content != null) {
            applyEffectiveLanguage(content, challengeLanguage);
        }
    }

    private ReviewChallengeAuthoringResponse publishReady(String challengeId, String readyBy, String language) {
        ReviewChallengeEntity entity = repository.findByChallengeId(challengeId)
                .orElseThrow(() -> new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                        "Review challenge not found"));
        if (READY_STATUS.equals(entity.getStatus())) {
            return authoringSupport.response(entity, null);
        }
        ReviewContentVersionEntity version = versionRepository.findByContentIdAndVersionNumber(
                entity.getId(), entity.getVersionNumber()).orElseThrow(() -> new VpcrValidationException(
                        PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_NOT_FOUND,
                        "Review challenge version not found"));
        authoringSupport.applyPullRequestDefaults(version, language);
        List<ReviewChallengeValidationProblem> problems = new java.util.ArrayList<>();
        ReviewChallengeValidationResult result = contentSupport.validateVersion(version);
        problems.addAll(result.problems());
        problems.addAll(findingSupport.validateReady(version));
        if (!problems.isEmpty()) {
            throw new VpcrValidationException(PracticalErrorCode.PRACTICAL_REVIEW_CHALLENGE_INVALID,
                    INVALID_CHALLENGE_MESSAGE, problems);
        }
        version.setStatus(READY_STATUS);
        version.setReadyAt(java.time.Instant.now());
        version.setReadyBy(readyBy);
        version.setContentHash(hashSupport.contentHash(version));
        versionRepository.save(version);
        entity.setStatus(READY_STATUS);
        entity.setContentHash(version.getContentHash());
        repository.save(entity);
        return authoringSupport.response(entity, null);
    }

    /** Publishes content after checking ownership.
     * @param challengeId challenge identifier
     * @param callerId authenticated caller
     * @param language authoring language of the default pull-request author
     * @return published content
     */
    @Transactional
    public ReviewChallengeAuthoringResponse markReady(String challengeId, String callerId, String language) {
        PracticalChallengeEntity challenge = accessSupport.requireOwner(challengeId, callerId);
        requireAuthoringLanguage(accessSupport.challengeLanguage(challenge));
        return publishReady(challengeId, callerId, language);
    }

}
