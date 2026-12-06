package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage;
import ar.edu.utn.frc.tup.p4.criteria.spec.NormalizedRubric;
import ar.edu.utn.frc.tup.p4.criteria.spec.RubricDocument;
import ar.edu.utn.frc.tup.p4.dtos.CriteriaView;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationProfileLibraryRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.RefactoringStaticAnalysis;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.EvaluationProfileInUseException;
import ar.edu.utn.frc.tup.p4.exceptions.EvaluationProfileNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.exceptions.NotApplicableRubricException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringRubricChangedEvent;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Owns exact rubric selection, immutable custom versions and attempt pinning. */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class EvaluationRubricService {
    /** The only configurable dimensions. */
    private static final Set<String> DIMENSIONS = Set.of("correctness", "performance", "complexity", "style");

    /** Largest integer weight a single dimension may take; all weights total this value. */
    private static final int MAX_WEIGHT = 100;

    /** Mode identifier of a published preset selection. */
    private static final String MODE_PRESET = "preset";

    /** Mode identifier of a custom weights selection. */
    private static final String MODE_CUSTOM = "custom";

    /** Partial unique index on the active display name of a professor, PostgreSQL only. */
    private static final String LIBRARY_NAME_INDEX = "uq_rubric_library_name";

    /** Mode identifier of the selection of a reusable profile from the professor library. */
    private static final String MODE_LIBRARY = "library";

    /** Published and challenge-owned profile versions. */
    private final EvaluationProfileJpaRepository profiles;
    /** Immutable weights of each profile version. */
    private final ProfileDimensionWeightJpaRepository weights;
    /** Authoring lock and scope. */
    private final PracticalChallengeJpaRepository challenges;
    /** Attempt lock for one-time legacy pinning. */
    private final AttemptJpaRepository attempts;
    /** Historical corrections take precedence for legacy attempts. */
    private final EngineCorrectionJpaRepository corrections;
    /** Existing rubric mapper. */
    private final EvaluationProfileMapper mapper;
    /** Actual static applicability, independent of weights. */
    private final StaticAnalyzerRegistry analyzers;
    /** Remote performance remains uncalibrated. */
    private final EngineService engine;
    /** Languages the deployment serves, which also own the presets and the criteria that apply. */
    private final ToolchainRegistry toolchains;
    /** Document, validation and presentation of the configurable criteria. */
    private final CriteriaRubricSupport criteriaSupport;
    /** Course-cohort access rule: view to read the rubric, edit to select or change it. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Publishes the rubric changes that must invalidate a refactoring baseline; absent in unit-built instances. */
    private ApplicationEventPublisher events;

    /** Refactoring analyzers; absent in unit-built instances. */
    private RefactoringStaticAnalysis refactoringStaticAnalysis;

    /** Organization ownership for challenge rubric operations. */
    private OrganizationAccess organizationAccess;

    /**
     * Wires organization checks for challenge rubric operations.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Wires the refactoring static analysis used to validate refactoring rubrics.
     * @param analysis the refactoring static-analysis capability
     */
    @Autowired(required = false)
    public void setRefactoringStaticAnalysis(RefactoringStaticAnalysis analysis) {
        this.refactoringStaticAnalysis = analysis;
    }

    /**
     * Wires the publisher used to revalidate a refactoring baseline after a rubric change.
     * @param publisher the application event publisher
     */
    @Autowired(required = false)
    public void setEvents(ApplicationEventPublisher publisher) {
        this.events = publisher;
    }

    /**
     * Returns the latest active version of each published preset, never custom profiles.
     * @return complete preset catalog
     */
    @Transactional(readOnly = true)
    public List<EvaluationRubricResponse> catalog() {
        Map<String, EvaluationProfileEntity> latest = new LinkedHashMap<>();
        profiles.findAllByOwnerChallengeIdIsNullAndActiveTrueOrderByNameAscVersionDesc()
                .stream().filter(profile -> toolchains.isEnabled(profile.getLanguage()))
                .forEach(profile -> latest.putIfAbsent(profile.getName(), profile));
        return latest.values().stream().map(this::response).toList();
    }

    /**
     * Reads authoring configuration; legacy names/defaults are resolved and selected once, by a caller who may edit.
     * @param challengeId materialized challenge identifier
     * @param callerId authenticated professor identifier who may view the challenge
     * @return complete selected rubric
     */
    @Transactional
    public EvaluationRubricResponse read(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = viewedChallenge(challengeId, callerId);
        EvaluationProfileEntity profile = challengeProfile(challenge);
        requireCompatible(profile, challenge, false);
        if (challenge.getEvaluationProfileId() == null && challengeAccess.canEdit(challenge, callerId)) {
            challenge.selectEvaluationProfile(profile);
            publishRubricChanged(challenge);
        }
        return response(profile, isRefactoring(challenge));
    }

    /**
     * Reads the pinned or default rubric of a challenge without changing it. It is used by the refactoring
     * baseline and preview, which must apply the same style checks as the correction.
     * @param challenge the challenge whose rubric is resolved
     * @return the engine rubric
     */
    @Transactional(readOnly = true)
    public EvaluationProfile engineProfileOf(PracticalChallengeEntity challenge) {
        return engineProfile(challengeProfile(challenge));
    }

    /**
     * Serializes semantic retries and only inserts a custom version when configuration changes.
     * @param challengeId materialized challenge identifier
     * @param callerId authenticated professor identifier
     * @param request exact preset reference and optional custom weights
     * @return complete selected rubric
     */
    @Transactional
    public EvaluationRubricResponse select(String challengeId, String callerId, EvaluationRubricRequest request) {
        PracticalChallengeEntity challenge = editedChallenge(challengeId, callerId);
        requireServedLanguage(challenge);
        if (request != null && MODE_LIBRARY.equals(request.mode())) {
            return selectLibrary(challenge, callerId, request);
        }
        if (request != null && request.libraryProfileId() != null) {
            throw invalid("library_profile_id is only valid with mode library");
        }
        EvaluationProfileEntity base = preset(request);
        requireCompatible(base, challenge, true);
        EvaluationProfileEntity selected;
        if (MODE_PRESET.equals(request.mode())) {
            if (request.weights() != null || request.styleChecks() != null) {
                throw invalid("Preset selection must not include weights or style_checks");
            }
            selected = base;
        } else if (MODE_CUSTOM.equals(request.mode())) {
            Custom spec = customSpec(base, request.weights(), request.styleChecks(), isRefactoring(challenge));
            selected = equivalentCustom(challenge, base, spec);
            if (selected == null) {
                selected = createCustom(challenge, base, spec);
            }
        } else {
            throw invalid("Mode must be preset, custom or library");
        }
        requireDimensionsToApply(response(selected).weights(), selected.getLanguage(), isRefactoring(challenge));
        requireApplicable(response(selected).weights(), selected.getLanguage(), isRefactoring(challenge));
        challenge.selectEvaluationProfile(selected);
        publishRubricChanged(challenge);
        return response(selected, isRefactoring(challenge));
    }

    /**
     * Lists the active reusable profiles of a professor, never anyone else's and never presets.
     * @param callerId authenticated professor identifier
     * @return the library of the professor, ordered by display name
     */
    @Transactional(readOnly = true)
    public List<EvaluationRubricResponse> libraryOf(String callerId) {
        return profiles.findAllByOwnerProfessorIdAndActiveTrueOrderByLibraryNameAsc(callerId).stream()
                .filter(profile -> toolchains.isEnabled(profile.getLanguage())).map(this::response).toList();
    }

    /**
     * Saves a reusable custom profile in the private library of a professor, validated like a per-challenge
     * custom rubric. It is a new immutable row owned by the professor and no challenge.
     * @param callerId authenticated professor identifier
     * @param request display name, exact base preset and custom weights
     * @return the saved profile
     */
    @Transactional
    public EvaluationRubricResponse createLibraryProfile(String callerId, EvaluationProfileLibraryRequest request) {
        if (request == null) {
            throw invalid("A profile name, preset and weights are required");
        }
        String name = request.name() == null ? "" : request.name().strip();
        if (name.isEmpty() || name.length() > EvaluationProfileLibraryRequest.NAME_MAX_LENGTH) {
            throw invalid("The profile name must have 1 to " + EvaluationProfileLibraryRequest.NAME_MAX_LENGTH
                    + " characters");
        }
        EvaluationProfileEntity base = preset(request.presetName(), request.presetVersion());
        if (!toolchains.isEnabled(base.getLanguage())) {
            throw invalid("The language " + base.getLanguage() + " is not served by this deployment");
        }
        Custom spec = customSpec(base, request.weights(), request.styleChecks(), false);
        if (profiles.existsByOwnerProfessorIdAndLibraryNameIgnoreCaseAndActiveTrue(callerId, name)) {
            throw invalid(duplicateName(name));
        }
        EvaluationProfileEntity saved;
        try {
            saved = persist(EvaluationProfileEntity.builder().name("library-" + UUID.randomUUID()).version(1)
                    .ownerProfessorId(callerId).libraryName(name), base, spec);
            profiles.flush();
        } catch (DataIntegrityViolationException concurrent) {
            // Two concurrent saves of one name: the partial unique index answers like the pre-check does.
            if (concurrent.getMostSpecificCause().getMessage() != null
                    && concurrent.getMostSpecificCause().getMessage().contains(LIBRARY_NAME_INDEX)) {
                throw new InvalidEvaluationRubricException(duplicateName(name), concurrent);
            }
            throw concurrent;
        }
        return response(saved);
    }

    private static String duplicateName(String name) {
        return "You already have an active library profile named '" + name + "'";
    }

    /**
     * Retires a library profile so it is no longer listed nor selectable. The row is kept untouched, so the
     * attempts that already pinned it still resolve it; a profile a challenge still selects cannot be retired.
     * @param callerId authenticated professor identifier
     * @param profileId exact library profile identifier
     * @throws EvaluationProfileNotFoundException if it is not an active profile of the caller
     * @throws EvaluationProfileInUseException if a challenge still selects it
     */
    @Transactional
    public void deleteLibraryProfile(String callerId, UUID profileId) {
        // Exclusive row lock: a concurrent select (shared lock on the same row) either finished before
        // and its challenge is seen below, or waits and then sees the profile retired.
        EvaluationProfileEntity profile = lockedOwnedProfile(profileId, callerId)
                .filter(EvaluationProfileEntity::isActive).orElseThrow(EvaluationProfileNotFoundException::new);
        if (challenges.existsByEvaluationProfileId(profile.getId())) {
            throw new EvaluationProfileInUseException();
        }
        profiles.deactivateLibraryProfile(profile.getId());
    }

    // The professor's own immutable row is referenced as is: attempts pin the exact profile id, so there is
    // nothing to fork. A foreign or missing id answers exactly the same, so existence is not leaked.
    private EvaluationRubricResponse selectLibrary(PracticalChallengeEntity challenge, String callerId,
            EvaluationRubricRequest request) {
        if (request.libraryProfileId() == null) {
            throw invalid("library_profile_id is required for mode library");
        }
        if (request.presetName() != null || request.presetVersion() != null || request.weights() != null
                || request.styleChecks() != null) {
            throw invalid("Library selection must not include preset_name, preset_version, weights or style_checks");
        }
        EvaluationProfileEntity profile = lockedOwnedProfile(request.libraryProfileId(), callerId)
                .orElseThrow(() -> invalid("The evaluation profile is outside the challenge scope"));
        requireCompatible(profile, challenge, true);
        requireDimensionsToApply(response(profile).weights(), profile.getLanguage(), isRefactoring(challenge));
        requireApplicable(response(profile).weights(), profile.getLanguage(), isRefactoring(challenge));
        challenge.selectEvaluationProfile(profile);
        publishRubricChanged(challenge);
        return response(profile, isRefactoring(challenge));
    }

    // Row lock first, then the read: whoever selects or retires a profile sees the committed state of the other.
    private Optional<EvaluationProfileEntity> lockedOwnedProfile(UUID profileId, String callerId) {
        return profiles.lockByIdAndOwnerProfessorId(profileId, callerId).flatMap(owner -> profiles.findById(profileId));
    }

    private Custom customSpec(EvaluationProfileEntity base, Map<String, BigDecimal> values, List<String> checkIds,
            boolean refactoring) {
        EvaluationRubricResponse.Weights custom = validateWeights(values);
        requireDimensionsToApply(custom, base.getLanguage(), refactoring);
        Set<StyleCheck> styleChecks = validateStyleChecks(checkIds, custom, base.getLanguage(), refactoring);
        requireApplicable(custom, base.getLanguage(), refactoring);
        return new Custom(custom, styleChecks, base.getCorrectnessThreshold(), null);
    }

    /**
     * Publishes a new immutable version of the rubric of a challenge from a validated document, with
     * its criteria block. Equivalent documents reuse the current version.
     * @param challengeId materialized challenge identifier
     * @param callerId authenticated professor identifier
     * @param rubric the validated rubric
     * @return the complete selected rubric
     */
    @Transactional
    public EvaluationRubricResponse selectDocument(String challengeId, String callerId, NormalizedRubric rubric) {
        PracticalChallengeEntity challenge = editedChallenge(challengeId, callerId);
        requireServedLanguage(challenge);
        RubricDocument document = rubric.document();
        EvaluationProfileEntity base = documentBase(document, challenge);
        requireCompatible(base, challenge, true);
        RubricDocument.Weights base4 = document.base().weights();
        EvaluationRubricResponse.Weights rubricWeights = new EvaluationRubricResponse.Weights(base4.correctness(),
                base4.performance(), base4.complexity(), base4.style(),
                document.criteria() == null ? null : document.criteria().blockWeight());
        requireDimensionsToApply(rubricWeights, base.getLanguage(), isRefactoring(challenge));
        requireApplicable(rubricWeights, base.getLanguage(), isRefactoring(challenge));
        Double threshold = document.base().correctnessThreshold() == null ? base.getCorrectnessThreshold()
                : document.base().correctnessThreshold().doubleValue();
        Set<StyleCheck> styleChecks = validateStyleChecks(document.base().styleChecks(), rubricWeights,
                base.getLanguage(), isRefactoring(challenge));
        String criteriaJson = document.criteria() == null ? null
                : criteriaSupport.criteriaJsonForStorage(document.criteria());
        Custom spec = new Custom(rubricWeights, styleChecks, threshold, criteriaJson);
        EvaluationProfileEntity selected = equivalentCustom(challenge, base, spec);
        if (selected == null) {
            selected = createCustom(challenge, base, spec);
        }
        challenge.selectEvaluationProfile(selected);
        publishRubricChanged(challenge);
        return response(selected, isRefactoring(challenge));
    }

    /**
     * Finds the published preset a document is based on: the exact one it names, or the default
     * preset of its language.
     * @param document the document
     * @return the preset
     * @throws InvalidEvaluationRubricException if the preset is unavailable or of another language
     */
    public EvaluationProfileEntity documentBase(RubricDocument document) {
        return documentBase(document, null);
    }

    /**
     * Finds the published preset a document is based on, preferring the challenge-aware default.
     * @param document the document
     * @param challenge the challenge, or null when the caller has no challenge context
     * @return the preset
     */
    public EvaluationProfileEntity documentBase(RubricDocument document, PracticalChallengeEntity challenge) {
        EvaluationProfileEntity base;
        if (document.base().presetName() == null) {
            String defaultName = challenge == null ? defaultProfileNameOf(document.language())
                    : defaultProfileNameOf(challenge);
            base = profiles.findFirstByNameAndActiveTrueOrderByVersionDesc(defaultName)
                    .orElseThrow(() -> invalid("There is no default preset for " + document.language()));
        } else {
            base = profiles.findByNameAndVersionAndOwnerChallengeIdIsNull(document.base().presetName(),
                    document.base().presetVersion() == null ? 1 : document.base().presetVersion())
                    .filter(EvaluationProfileEntity::isActive)
                    .orElseThrow(() -> invalid("The requested published preset version is unavailable"));
        }
        if (base.getLanguage() != document.language()) {
            throw invalid("The preset " + base.getName() + " is for " + base.getLanguage()
                    + ", not for " + document.language());
        }
        return base;
    }

    /**
     * Rebuilds the document of the rubric a challenge has now.
     * @param challengeId materialized challenge identifier
     * @param callerId authenticated professor identifier
     * @return the document, ready to be exported
     */
    @Transactional
    public RubricDocument currentDocument(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = viewedChallenge(challengeId, callerId);
        EvaluationProfileEntity profile = challengeProfile(challenge);
        requireCompatible(profile, challenge, false);
        EvaluationProfileEntity base = profile.getBaseProfileId() == null ? profile : exact(profile.getBaseProfileId());
        return criteriaSupport.documentOf(engineProfile(profile), base.getName(), base.getVersion());
    }

    /**
     * Requires the language of a stored challenge to be served, before an attempt
     * or a rubric change touches anything. A row that carries no language is a
     * legacy row and counts as Java, which is always served.
     * @param challenge the challenge being attempted or configured
     * @throws ar.edu.utn.frc.tup.p4.exceptions.UnsupportedLanguageException if its language is known but switched off
     */
    public void requireServedLanguage(PracticalChallengeEntity challenge) {
        // The language is read from the catalog id ('<language>-<type>-v1'), which is available on the lazy
        // type without a session: attempts are opened outside any transaction.
        String typeId = challenge.getChallengeType() == null ? null : challenge.getChallengeType().getId();
        if (typeId == null) {
            return;
        }
        for (ProgrammingLanguage language : ProgrammingLanguage.values()) {
            if (typeId.startsWith(language.name().toLowerCase(Locale.ROOT) + "-")) {
                // SQL has no toolchain: the SQL challenges are switched by app.sql.enabled, checked on create and open.
                if (language != ProgrammingLanguage.SQL) {
                    toolchains.require(language);
                }
                return;
            }
        }
    }

    /**
     * Called inside the existing attempt insertion transaction, with its challenge locked.
     * @param attempt attempt being inserted
     * @param current locked current challenge
     */
    public void pinNewAttempt(AttemptEntity attempt, PracticalChallengeEntity current) {
        EvaluationProfileEntity profile = challengeProfile(current);
        requireCompatible(profile, current, true);
        requireApplicable(response(profile).weights(), profile.getLanguage(), isRefactoring(current));
        attempt.pinEvaluationProfile(profile.getId());
    }

    /**
     * Validates before a freeze; caller already holds the attempt write lock.
     * @param attempt locked attempt about to submit
     * @return exact pinned engine rubric
     */
    @Transactional
    public EvaluationProfile pinBeforeSubmission(AttemptEntity attempt) {
        EvaluationProfileEntity profile = pinnedProfile(attempt);
        requireCompatible(profile, attempt.getPracticalChallenge(), false);
        requireApplicable(response(profile).weights(), profile.getLanguage(),
                isRefactoring(attempt.getPracticalChallenge()));
        return engineProfile(profile);
    }

    /**
     * Reads the identifier of the rubric a challenge has now, pinned or default, without changing anything.
     * @param challenge the challenge whose rubric is resolved
     * @return the identifier of its current rubric
     */
    @Transactional(readOnly = true)
    public UUID currentProfileId(PracticalChallengeEntity challenge) {
        return challengeProfile(challenge).getId();
    }

    /**
     * Reads an exact rubric by its identifier without changing anything.
     * @param profileId identifier of a stored evaluation profile
     * @return the engine rubric
     */
    @Transactional(readOnly = true)
    public EvaluationProfile engineProfileById(UUID profileId) {
        return engineProfile(exact(profileId));
    }

    /**
     * Reads the rubric already pinned to an attempt without writing anything. Unlike
     * {@link #pinBeforeSubmission}, it never pins a legacy profile, so it is safe for a
     * read-only regrade that must not change the attempt.
     * @param attempt the attempt whose pinned rubric is read
     * @return the exact pinned engine rubric, or empty when the attempt has no pin
     */
    @Transactional(readOnly = true)
    public Optional<EvaluationProfile> pinnedProfileReadOnly(AttemptEntity attempt) {
        if (attempt.getEvaluationProfileId() == null) {
            return Optional.empty();
        }
        return Optional.of(engineProfile(exact(attempt.getEvaluationProfileId())));
    }

    /**
     * Direct evaluation ignores client profile selectors and persists legacy pinning once.
     * @param attemptId authorized attempt identifier
     * @param language requested solution language
     * @return exact pinned engine rubric
     */
    @Transactional
    public EvaluationProfile forEvaluation(String attemptId, ProgrammingLanguage language) {
        AttemptEntity attempt = attempts.findByIdWithChallengeForUpdate(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        EvaluationProfile profile = pinBeforeSubmission(attempt);
        if (profile.getLanguage() != language) {
            throw invalid("The pinned rubric does not support the requested language");
        }
        return profile;
    }

    private EvaluationProfileEntity pinnedProfile(AttemptEntity attempt) {
        if (attempt.getEvaluationProfileId() != null) {
            return exact(attempt.getEvaluationProfileId());
        }
        EvaluationProfileEntity profile = corrections.findFirstByAttemptIdOrderByCreationDatetimeDesc(attempt.getId())
                .map(correction -> correction.getEvaluationProfile())
                .orElseGet(() -> challengeProfile(attempt.getPracticalChallenge()));
        requireCompatible(profile, attempt.getPracticalChallenge(), false);
        attempt.pinEvaluationProfile(profile.getId());
        return profile;
    }

    private EvaluationProfileEntity challengeProfile(PracticalChallengeEntity challenge) {
        if (challenge.getEvaluationProfileId() != null) {
            return exact(challenge.getEvaluationProfileId());
        }
        String name = challenge.getEvaluationProfileName();
        String fallback = name == null || name.isBlank()
                ? defaultProfileNameOf(challenge) : name;
        return profiles.findFirstByNameAndActiveTrueOrderByVersionDesc(fallback)
                .orElseThrow(() -> invalid("The legacy evaluation profile is unavailable"));
    }

    /**
     * Name of the preset a challenge without a selection reads: the historical
     * default for Java, and the correctness-only preset the other languages ship.
     * @param language the language of the challenge
     * @return the name of the preset to read
     */
    private static String defaultProfileNameOf(ProgrammingLanguage language) {
        return language == ProgrammingLanguage.JAVA ? DatabaseEvaluationProfileProvider.DEFAULT_PROFILE_ID
                : language.name().toLowerCase(Locale.ROOT) + "-correctness";
    }

    private PracticalChallengeEntity viewedChallenge(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = lockedChallenge(challengeId);
        challengeAccess.requireView(challenge, callerId);
        return challenge;
    }

    private static String defaultProfileNameOf(PracticalChallengeEntity challenge) {
        ProgrammingLanguage language = AttemptStackLanguage.ofChallenge(challenge);
        if (language == ProgrammingLanguage.JAVA) {
            return DatabaseEvaluationProfileProvider.DEFAULT_PROFILE_ID;
        }
        boolean refactoring = challenge.getChallengeType() != null
                && PracticalChallengeCatalog.typeOfId(challenge.getChallengeType().getId())
                        .filter(type -> type == ChallengeType.REFACTORING).isPresent();
        return language.name().toLowerCase(Locale.ROOT) + (refactoring ? "-refactoring" : "-correctness");
    }

    private boolean supportsStatic(ProgrammingLanguage language, boolean refactoring) {
        return (refactoring && refactoringStaticAnalysis != null && refactoringStaticAnalysis.supports(language))
                || analyzers.find(language).isPresent();
    }

    /**
     * Language and type of a challenge whose rubric is being validated.
     * @param language the challenge language
     * @param refactoring whether the challenge is a refactoring one
     */
    public record RubricChallenge(ProgrammingLanguage language, boolean refactoring) {
    }

    /**
     * Reads the challenge whose rubric is being validated, after checking that the caller may see
     * it. The challenge, its type, its profile and its language are read in one query so the catalog
     * can be selected after the transaction has closed.
     * @param challengeId the challenge identifier
     * @param callerId the authenticated professor identifier
     * @return the language and type of the challenge
     * @throws PracticalChallengeNotFoundException when the challenge does not exist or the caller
     *         may not see it
     */
    public RubricChallenge rubricChallenge(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = challenges.findByIdWithCatalog(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId));
        challengeAccess.requireView(challenge, callerId);
        String stored = challenge.getChallengeType().getProfile().getLanguage().getName();
        ProgrammingLanguage language = ProgrammingLanguage.fromStoredName(stored)
                .orElseThrow(() -> new IllegalStateException("The challenge language is not recognized"));
        return new RubricChallenge(language, isRefactoring(challenge));
    }

    private static boolean isRefactoring(PracticalChallengeEntity challenge) {
        return challenge != null && challenge.getChallengeType() != null
                && PracticalChallengeCatalog.typeOfId(challenge.getChallengeType().getId())
                        .filter(type -> type == ChallengeType.REFACTORING).isPresent();
    }

    private void publishRubricChanged(PracticalChallengeEntity challenge) {
        if (events != null && isRefactoring(challenge)) {
            events.publishEvent(new RefactoringRubricChangedEvent(challenge.getId()));
        }
    }

    private PracticalChallengeEntity editedChallenge(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = lockedChallenge(challengeId);
        challengeAccess.requireEdit(challenge, callerId);
        return challenge;
    }

    private PracticalChallengeEntity lockedChallenge(String challengeId) {
        return challenges.findByIdForReferenceUpdate(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId));
    }

    private RuntimeException missingChallenge(String challengeId) {
        var missing = new PracticalChallengeNotFoundException(challengeId);
        return organizationAccess == null ? missing : organizationAccess.missingResource(missing);
    }

    private EvaluationProfileEntity preset(EvaluationRubricRequest request) {
        return request == null ? preset(null, null) : preset(request.presetName(), request.presetVersion());
    }

    private EvaluationProfileEntity preset(String presetName, BigDecimal presetVersion) {
        if (presetName == null || presetName.isBlank()
                || presetVersion == null || presetVersion.scale() > 0
                || presetVersion.compareTo(BigDecimal.ONE) < 0
                || presetVersion.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0) {
            throw invalid("An exact preset_name and positive integer preset_version are required");
        }
        return profiles.findByNameAndVersionAndOwnerChallengeIdIsNull(
                presetName, presetVersion.intValueExact())
                .filter(EvaluationProfileEntity::isActive)
                .orElseThrow(() -> invalid("The requested published preset version is unavailable"));
    }

    private EvaluationRubricResponse.Weights validateWeights(Map<String, BigDecimal> values) {
        String rule = "Provide all four integer weights from 0 to 100, totaling exactly 100";
        if (values == null) {
            throw invalid(rule + ": weights is missing");
        }
        if (!values.keySet().equals(DIMENSIONS)) {
            throw invalid(rule + ": " + keyProblems(values.keySet()));
        }
        List<String> badValues = values.entrySet().stream()
                .filter(entry -> entry.getValue() == null || entry.getValue().scale() > 0
                        || entry.getValue().signum() < 0 || entry.getValue().compareTo(BigDecimal.valueOf(MAX_WEIGHT)) > 0)
                .map(Map.Entry::getKey).sorted().toList();
        if (!badValues.isEmpty()) {
            throw invalid(rule + ": not an integer from 0 to 100 in " + String.join(", ", badValues));
        }
        BigDecimal total = values.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (total.compareTo(BigDecimal.valueOf(MAX_WEIGHT)) != 0) {
            throw invalid(rule + ": they total " + total.toPlainString());
        }
        return new EvaluationRubricResponse.Weights(values.get("correctness").intValueExact(),
                values.get("performance").intValueExact(), values.get("complexity").intValueExact(),
                values.get("style").intValueExact());
    }

    private String keyProblems(Set<String> keys) {
        List<String> missing = DIMENSIONS.stream().filter(key -> !keys.contains(key)).sorted().toList();
        List<String> unknown = keys.stream().filter(key -> !DIMENSIONS.contains(key)).sorted().toList();
        List<String> problems = new ArrayList<>();
        if (!missing.isEmpty()) {
            problems.add("missing " + String.join(", ", missing));
        }
        if (!unknown.isEmpty()) {
            problems.add("unknown " + String.join(", ", unknown));
        }
        return String.join("; ", problems);
    }

    private Set<StyleCheck> validateStyleChecks(List<String> ids, EvaluationRubricResponse.Weights custom,
            ProgrammingLanguage language, boolean refactoring) {
        boolean refactoringCatalog = refactoring && refactoringStaticAnalysis != null;
        if (ids == null) {
            return defaultStyleChecksOf(language, refactoringCatalog);
        }
        Set<StyleCheck> catalog = styleCheckCatalogOf(language, refactoringCatalog);
        Set<StyleCheck> checks = EnumSet.noneOf(StyleCheck.class);
        for (String id : ids) {
            StyleCheck check = StyleCheck.find(id).orElseThrow(() -> invalid("Unknown style check "
                    + (id == null ? "null" : "'" + id + "'") + "; allowed: " + String.join(", ", styleCheckIds(StyleCheck.all()))));
            if (!catalog.contains(check)) {
                throw new NotApplicableRubricException(catalog.isEmpty()
                        ? "The language " + language + " has no static analyzer, so style_checks must be empty"
                        : "The style check '" + id + "' does not apply to " + language + "; allowed: "
                                + String.join(", ", styleCheckIds(catalog)));
            }
            checks.add(check);
        }
        if (checks.isEmpty() && custom.style() > 0) {
            throw invalid("style_checks is empty but the style weight is " + custom.style()
                    + "; select at least one style check or set the style weight to 0");
        }
        return checks;
    }

    private Set<StyleCheck> defaultStyleChecksOf(ProgrammingLanguage language, boolean refactoringCatalog) {
        return refactoringCatalog
                ? refactoringStaticAnalysis.defaultStyleChecksOf(language)
                : analyzers.defaultStyleChecksOf(language);
    }

    private Set<StyleCheck> styleCheckCatalogOf(ProgrammingLanguage language, boolean refactoringCatalog) {
        return refactoringCatalog
                ? refactoringStaticAnalysis.styleChecksOf(language)
                : analyzers.styleChecksOf(language);
    }

    private List<String> styleCheckIds(Set<StyleCheck> checks) {
        List<String> ids = new ArrayList<>();
        for (StyleCheck check : StyleCheck.values()) {
            if (checks.contains(check)) {
                ids.add(check.name());
            }
        }
        return ids;
    }

    private void requireCompatible(EvaluationProfileEntity profile, PracticalChallengeEntity challenge,
            boolean requireActive) {
        if (requireActive && !profile.isActive()) {
            throw invalid("The evaluation profile is unavailable for new attempts");
        }
        if (profile.getOwnerChallengeId() != null && !profile.getOwnerChallengeId().equals(challenge.getId())) {
            throw invalid("The evaluation profile is outside the challenge scope");
        }
        // A library profile belongs to a professor: only the challenges that professor created may use it.
        // Any editor of the challenge may select, but the link still names the creator; see access-control.md.
        if (profile.getOwnerProfessorId() != null && !profile.getOwnerProfessorId().equals(challenge.getUserCreatorId())) {
            throw invalid("The evaluation profile is outside the challenge scope");
        }
        // The stored name is read as everywhere else (case and blanks tolerant), so a row written as "Java" or
        // " java" does not turn every rubric operation of its challenge into a language mismatch.
        String language = challenge.getChallengeType().getProfile().getLanguage().getName();
        if (ProgrammingLanguage.fromStoredName(language).filter(profile.getLanguage()::equals).isEmpty()) {
            throw invalid("The evaluation profile does not support the challenge language");
        }
    }

    private void requireApplicable(EvaluationRubricResponse.Weights values, ProgrammingLanguage language,
            boolean refactoring) {
        int applicable = values.correctness() + (values.customCriteria() == null ? 0 : values.customCriteria());
        if (supportsStatic(language, refactoring)) {
            applicable += values.complexity() + values.style();
        }
        if (!engine.isAsynchronous()) {
            applicable += values.performance();
        }
        if (applicable == 0) {
            throw invalid("All selected weight is NOT_APPLICABLE: remote performance is uncalibrated "
                    + "and static dimensions require a registered language analyzer");
        }
    }

    /**
     * Rejects weight on a dimension the language cannot produce. A language with
     * no static analyzer weighs correctness alone, so a custom rubric must leave
     * the weight of the others at 0. A language with an analyzer (Java) passes
     * unchanged.
     * @param values the custom weights
     * @param language the language of the rubric
     * @param refactoring whether the challenge is a refactoring one
     */
    private void requireDimensionsToApply(EvaluationRubricResponse.Weights values, ProgrammingLanguage language,
            boolean refactoring) {
        List<String> applicable = refactoring && refactoringStaticAnalysis != null
                ? refactoringStaticAnalysis.applicableDimensionsOf(language)
                : analyzers.applicableDimensionsOf(language);
        Map<String, Integer> weighed = new LinkedHashMap<>();
        weighed.put("performance", values.performance());
        weighed.put("complexity", values.complexity());
        weighed.put("style", values.style());
        List<String> rejected = weighed.entrySet().stream()
                .filter(entry -> entry.getValue() > 0 && !applicable.contains(entry.getKey()))
                .map(Map.Entry::getKey).toList();
        if (!rejected.isEmpty()) {
            throw new NotApplicableRubricException("The " + String.join(", ", rejected)
                    + " dimension(s) do not apply to " + language + " (it can weigh "
                    + String.join(", ", applicable) + "); set their weight to 0");
        }
    }

    private EvaluationProfileEntity equivalentCustom(PracticalChallengeEntity challenge, EvaluationProfileEntity base,
            Custom spec) {
        if (challenge.getEvaluationProfileId() == null) {
            return null;
        }
        EvaluationProfileEntity current = exact(challenge.getEvaluationProfileId());
        return Objects.equals(current.getOwnerChallengeId(), challenge.getId())
                && Objects.equals(current.getBaseProfileId(), base.getId())
                && response(current).weights().equals(spec.weights())
                && Objects.equals(current.getCorrectnessThreshold(), spec.threshold())
                && StyleCheck.fromStored(current.getStyleChecks()).equals(spec.styleChecks())
                && criteriaSupport.sameCriteria(storedCriteria(current), spec.criteriaJson()) ? current : null;
    }

    private String storedCriteria(EvaluationProfileEntity profile) {
        return weights.findAllByEvaluationProfileId(profile.getId()).stream()
                .filter(row -> DimensionType.CUSTOM_CRITERIA.name().equals(row.getDimension()))
                .map(ProfileDimensionWeightEntity::getParams).findFirst().orElse(null);
    }

    private EvaluationProfileEntity createCustom(PracticalChallengeEntity challenge, EvaluationProfileEntity base,
            Custom spec) {
        int version = profiles.findFirstByOwnerChallengeIdOrderByVersionDesc(challenge.getId())
                .map(profile -> profile.getVersion() + 1).orElse(1);
        return persist(EvaluationProfileEntity.builder().name("challenge-" + challenge.getId()).version(version)
                .ownerChallengeId(challenge.getId()), base, spec);
    }

    // Stores one immutable custom row with its weights; the caller decides who owns it.
    private EvaluationProfileEntity persist(EvaluationProfileEntity.EvaluationProfileEntityBuilder owner,
            EvaluationProfileEntity base, Custom spec) {
        EvaluationRubricResponse.Weights custom = spec.weights();
        EvaluationProfileEntity profile = profiles.save(owner
                .baseProfileId(base.getId()).correctnessThreshold(spec.threshold())
                .styleChecks(StyleCheck.toStored(spec.styleChecks()))
                .language(base.getLanguage()).sandboxImageId(base.getSandboxImageId()).active(true).build());
        Map<DimensionType, Integer> configured = Map.of(DimensionType.CORRECTNESS, custom.correctness(),
                DimensionType.PERFORMANCE, custom.performance(), DimensionType.COMPLEXITY, custom.complexity(),
                DimensionType.STYLE, custom.style());
        configured.forEach((dimension, weight) -> weights.save(ProfileDimensionWeightEntity.builder()
                .evaluationProfile(profile).dimension(dimension.name()).weight(weight).build()));
        if (spec.criteriaJson() != null) {
            weights.save(ProfileDimensionWeightEntity.builder().evaluationProfile(profile)
                    .dimension(DimensionType.CUSTOM_CRITERIA.name()).weight(custom.customCriteria())
                    .params(spec.criteriaJson()).build());
        }
        return profile;
    }

    private EvaluationProfileEntity exact(UUID id) {
        return profiles.findById(id).orElseThrow(() -> invalid("The exact evaluation profile is unavailable"));
    }

    private EvaluationProfile engineProfile(EvaluationProfileEntity profile) {
        return mapper.toProfile(profile, weights.findAllByEvaluationProfileId(profile.getId()));
    }

    private EvaluationRubricResponse response(EvaluationProfileEntity profile) {
        return response(profile, false);
    }

    private EvaluationRubricResponse response(EvaluationProfileEntity profile, boolean refactoring) {
        EvaluationProfileEntity base = profile.getBaseProfileId() == null ? profile : exact(profile.getBaseProfileId());
        EvaluationProfile rubric = engineProfile(profile);
        boolean withCriteria = rubric.getCriteria() != null;
        RubricDocument document = withCriteria
                ? criteriaSupport.documentOf(rubric, base.getName(), base.getVersion()) : null;
        NormalizedRubric normalized = withCriteria ? criteriaSupport.validate(document, refactoring).rubric() : null;
        CriteriaView view = withCriteria ? criteriaSupport.viewOf(document, normalized) : null;
        boolean preset = profile.getOwnerChallengeId() == null && profile.getOwnerProfessorId() == null;
        List<String> applicable = refactoring && refactoringStaticAnalysis != null
                ? refactoringStaticAnalysis.applicableDimensionsOf(profile.getLanguage())
                : analyzers.applicableDimensionsOf(profile.getLanguage());
        Set<StyleCheck> available = refactoring && refactoringStaticAnalysis != null
                ? refactoringStaticAnalysis.styleChecksOf(profile.getLanguage())
                : analyzers.styleChecksOf(profile.getLanguage());
        return new EvaluationRubricResponse(preset ? MODE_PRESET : MODE_CUSTOM,
                profile.getId(), profile.getName(), profile.getVersion(), base.getName(), base.getVersion(),
                profile.getLanguage(), profile.getCorrectnessThreshold(), new EvaluationRubricResponse.Weights(
                    rubric.weightOf(DimensionType.CORRECTNESS).intValueExact(),
                    rubric.weightOf(DimensionType.PERFORMANCE).intValueExact(),
                    rubric.weightOf(DimensionType.COMPLEXITY).intValueExact(),
                    rubric.weightOf(DimensionType.STYLE).intValueExact(),
                    withCriteria ? rubric.weightOf(DimensionType.CUSTOM_CRITERIA).intValueExact() : null),
                styleCheckIds(rubric.getStyleChecks()), applicable, styleCheckIds(available), view,
                normalized == null ? null : normalized.effective().dimensions(), profile.getLibraryName());
    }


    // What a new custom version stores.
    private record Custom(EvaluationRubricResponse.Weights weights, Set<StyleCheck> styleChecks, Double threshold,
            String criteriaJson) {
    }

    private InvalidEvaluationRubricException invalid(String message) {
        return new InvalidEvaluationRubricException(message);
    }
}
