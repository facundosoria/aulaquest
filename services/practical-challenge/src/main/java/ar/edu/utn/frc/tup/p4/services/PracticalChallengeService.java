package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.CohortOwnershipPort;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.composition.application.ChallengeStackAgreement;
import ar.edu.utn.frc.tup.p4.composition.application.StackBaseTemplates;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeVariantResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengePagedResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeUpdateRequest;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionRequest;
import ar.edu.utn.frc.tup.p4.dtos.TechnologySelectionResponse;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity.PracticalChallengeEntityBuilder;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.ChallengeVariantNotAllowedException;
import ar.edu.utn.frc.tup.p4.exceptions.CompositionException;
import ar.edu.utn.frc.tup.p4.exceptions.FrontendKindException;
import ar.edu.utn.frc.tup.p4.exceptions.MotorAuthoringContextRejectedException;
import ar.edu.utn.frc.tup.p4.exceptions.MotorAuthoringContextUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.UnsupportedChallengeTypeException;
import ar.edu.utn.frc.tup.p4.enginestub.ChallengeEngineClient;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextPort;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringContextResponse;
import ar.edu.utn.frc.tup.p4.motor.MotorAuthoringVerificationPort;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningDispatcher;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningService;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Use case for creating and querying practical challenges. Creating a challenge
 * only inserts its row in PROVISIONING and queues the background job that
 * creates the exercise template repository it will be provisioned from; the
 * job records the real repository URL and the template version commit sha when
 * it finishes.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class PracticalChallengeService {

    /** How deep the cause of a refused creation is followed, so a chain that loops ends. */
    private static final int MAX_CAUSE_DEPTH = 32;

    /** Logs the reason of a refused creation, which the answer does not carry. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PracticalChallengeService.class);

    /**
     * Initial version assigned to a newly created challenge.
     */
    private static final int INITIAL_VERSION = 1;

    /**
     * Practical challenge repository.
     */
    private final PracticalChallengeJpaRepository repository;

    /**
     * Default type/profile/language catalog.
     */
    private final PracticalChallengeCatalog catalog;

    /**
     * Port to the Engine stub.
     */
    private final ChallengeEngineClient engineClient;

    /**
     * Engine data resolution per challenge.
     */
    private final EngineStubDataResolver engineStubResolver;

    /**
     * Best-effort check of the authoring data just echoed from Motor against
     * what Motor itself holds. Never aborts the creation (see the port
     * Javadoc).
     */
    private final MotorAuthoringVerificationPort motorAuthoringVerifier;

    /**
     * Reads Motor's authoring context, used when a professor arrives from
     * Motor's catalog with a challenge this service does not know yet.
     */
    private final MotorAuthoringContextPort motorAuthoringContext;

    /**
     * Resolves the institutional template Git configuration owned by Backoffice.
     */
    private final OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort;

    /**
     * Resolves the base template of a challenge repository.
     */
    private final BaseTemplateResolver baseTemplateResolver;

    /**
     * Module properties that carry the global base template.
     */
    private final WorkspaceGitProperties gitProperties;

    /**
     * Authoring use cases of the challenge template repository, used to
     * re-derive the statement file when the statement is edited.
     */
    private final WorkspaceService workspaceService;

    /** Reserves the readable repository names of templates and attempts. */
    private final RepositoryNamingService namingService;

    /** Resolves the fresh professor Git author identity from Users. */
    private final ProfessorIdentityProvider professorIdentityProvider;

    /** Rules that decide whether a challenge may exist in a language. */
    private final ChallengeLanguagePolicy languagePolicy;

    /** The composition check the technology catalog publishes, enforced here too. */
    private final ChallengeCompositionAvailability composition;

    /**
     * Starts the background job of a challenge queued by the creation.
     */
    private final ChallengeProvisioningDispatcher provisioningDispatcher;

    /**
     * Reads the provisioning state, used to decide whether an edit can run
     * without the template repository.
     */
    private final ChallengeProvisioningService provisioningService;

    /**
     * The access rule of a challenge: its course cohort decides who sees and
     * edits it, and its creator decides only when it belongs to no cohort.
     */
    private final ChallengeAccessPolicy accessPolicy;

    /** Runs the insert of a variant and the copy of its evaluation configuration in one transaction. */
    private final TransactionTemplate transactions;

    /** Gives a new variant the evaluation configuration of its pool base. */
    private final PoolVariantEvaluationConfigCopier evaluationConfigCopier;

    /**
     * Timing of the phases of the creation. Log-only until Spring wires the
     * metrics-aware instance.
     */
    private ProvisioningTimings timings = ProvisioningTimings.logOnly();

    /** Organization guard, optional only in isolated unit tests. */
    private OrganizationAccess organizationAccess;

    /** Proves a body cohort belongs to the caller organization; absent in isolated unit tests. */
    private CohortOwnershipPort cohortOwnership;

    /**
     * The authoritative resolver of a technology selection. Absent only in a context that never resolves one.
     */
    private TechnologySelectionResolver selectionResolver;

    /**
     * Resolves the base template of a challenge that names a web stack. Absent only in a context that never
     * names one.
     */
    private StackBaseTemplates stackBaseTemplates;

    /**
     * Frozen publications; optional, so a slice without the publication module still builds. A published
     * challenge cannot get pool variants: publications freeze the base only.
     */
    private PublicationStore publications;

    /**
     * Wires the resolver of the base template of a named web stack.
     * @param resolver the stack template resolver
     */
    @Autowired(required = false)
    public void setStackBaseTemplates(StackBaseTemplates resolver) {
        this.stackBaseTemplates = resolver;
    }

    /**
     * Wires the store of the frozen publications, to refuse a variant of a published challenge.
     * @param store the publication store
     */
    @Autowired(required = false)
    public void setPublications(PublicationStore store) {
        this.publications = store;
    }

    /**
     * Wires the resolver that creation consults when a request names its technologies.
     * @param resolver the authoritative technology selection resolver
     */
    @Autowired(required = false)
    public void setTechnologySelectionResolver(TechnologySelectionResolver resolver) {
        this.selectionResolver = resolver;
    }

    /**
     * Wires the timings that also feed the meter registry.
     * @param provisioningTimings the timings of the provisioning flows
     */
    @Autowired(required = false)
    public void setProvisioningTimings(ProvisioningTimings provisioningTimings) {
        this.timings = provisioningTimings;
    }

    /** Wires organization checks for HTTP-backed service calls.
     * @param access the organization access adapter
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /** Wires the proof that a cohort named by the request belongs to the caller organization.
     * @param ownership the course-service backed ownership check
     */
    @Autowired(required = false)
    public void setCohortOwnership(CohortOwnershipPort ownership) {
        this.cohortOwnership = ownership;
    }

    /**
     * Creates a practical challenge: it inserts the row in PROVISIONING and
     * queues the background creation of its template repository in the global
     * organization resolved from Backoffice. A missing institutional configuration
     * fails closed and stores no challenge; the cohort Git configuration is not
     * required to author a template.
     *
     * <p>It accepts the two shapes of the creation request: the complete
     * challenge data, verified against Motor, or the Motor hand-off (the
     * challenge id and the course the professor is authoring for), whose
     * general metadata is read from Motor's authoring context. Idempotent by
     * design: a challenge that already exists here is answered as it is to its
     * creator, without asking Motor, so the hand-off opening can be replayed
     * safely; any other caller gets the same not-found answer as every other
     * read of a challenge they do not own.
     * @param request the challenge data, or the id of the Motor hand-off
     * @param creatorId the id of the creating teacher, or null
     * @return the challenge as this service knows it
     */
    public PracticalChallengeResponse create(PracticalChallengeRequest request, String creatorId) {
        try {
            return timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "total", request.getChallengeId(),
                    () -> createTimed(request, creatorId));
        } catch (RuntimeException failure) {
            // The error handler answers the status without the reason; the creation is retried by the editor, so
            // the cause of a refusal (a slow dependency, a missing configuration) is only ever visible here.
            Throwable root = rootCause(failure);
            LOGGER.warn("CHALLENGE_CREATE_FAILED challengeId={} failure={} message={} rootCause={} rootMessage={}",
                    request.getChallengeId(), failure.getClass().getSimpleName(), failure.getMessage(),
                    root.getClass().getName(), root.getMessage());
            throw failure;
        }
    }

    private static Throwable rootCause(Throwable failure) {
        Throwable current = failure;
        for (int depth = 0; depth < MAX_CAUSE_DEPTH && current.getCause() != null; depth++) {
            current = current.getCause();
        }
        return current;
    }

    private PracticalChallengeResponse createTimed(PracticalChallengeRequest request, String creatorId) {
        String challengeId = request.getChallengeId();
        // Fingerprinted as sent, before the technology selection or any default rewrites the request.
        String requestHash = ChallengeCreationFingerprint.carriesChallengeData(request)
                ? ChallengeCreationFingerprint.of(request) : null;
        applyTechnologySelection(request);
        Optional<PracticalChallengeEntity> existing = repository.findByIdWithCatalog(challengeId);
        if (existing.isPresent()) {
            return answerReplay(existing.get(), request, creatorId, requestHash);
        }
        // Organization remains part of the challenge's tenant ownership; only Git-specific setup is skipped.
        UUID organizationId = organizationAccess == null ? null : organizationAccess.organizationForNewChallenge();
        boolean handOff = request.getTitle() == null || request.getTitle().isBlank()
                || request.getDifficulty() == null;
        if (handOff) {
            timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "motor_authoring_context", challengeId,
                    () -> applyMotorAuthoringContext(request, creatorId));
        }
        boolean isVpcr = request.getType() == ChallengeType.VIRTUAL_PEER_CODE_REVIEW;
        ProfessorIdentity identity = isVpcr ? null
                : professorIdentityProvider.professorIdentityFor(creatorId, organizationId);
        requireCohortInCallerOrganization(request.getCourseCohortId());
        requireCreatorEditsCohort(request, creatorId);
        requireSupportedTypeAndDefaultLanguage(request);
        FrontendKind frontendKind = frontendKindOf(request);
        PracticalChallengeCatalog.requireFrontendSupported(frontendKind, request.getLanguage());
        PracticalChallengeCatalog.requireFrontendAccepted(request.getType(), frontendKind);
        PracticalChallengeCatalog.requireFrontendOffered(frontendKind);
        languagePolicy.requireCreatable(request.getType(), request.getLanguage());
        String stackId = stackIdOf(request.getStackId());
        requireConsoleScope(request, frontendKind, stackId);
        ResolvedBaseTemplate stackTemplate = stackTemplate(stackId, request);
        requireCsharpTemplate(request, frontendKind, isVpcr);
        ChallengeCompositionRules.validate(request, frontendKind);
        requireLegacyPersistence(request, frontendKind, stackTemplate);
        composition.composabilityProblem(request.getLanguage(), frontendKind).ifPresent(reason -> {
            throw new FrontendKindException(PracticalErrorCode.FRONTEND_KIND_UNAVAILABLE, reason);
        });
        // Resolved before any side effect: a missing institutional Git configuration stores nothing anywhere.
        // A VPCR has no Git repository, so it does not resolve the institutional configuration.
        OrganizationGitRepositoryConfig organizationConfig = null;
        if (!isVpcr) {
            organizationConfig = organizationGitRepositoryConfigPort.resolve(organizationId);
        }
        String title = request.getTitle().trim();
        timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "engine_register", challengeId,
                () -> engineClient.registerReceivedChallenge(challengeId, title, request.getDifficulty()));
        if (!handOff && !isVpcr) {
            timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "motor_verify", challengeId,
                    () -> motorAuthoringVerifier.verify(challengeId, callerOrganization(), title,
                            request.getDifficulty()));
        }
        ChallengeTypeEntity challengeType = frontendKind == FrontendKind.NONE
                ? catalog.resolveType(request.getType(), request.getLanguage())
                : catalog.resolveType(request.getType(), request.getLanguage(), frontendKind);
        if (request.getType() != ChallengeType.VIRTUAL_PEER_CODE_REVIEW) {
            requireBaseTemplate(challengeType, request.getLanguage(), frontendKind,
                    request.getPersistenceKind(), stackTemplate);
        }
        if (isVpcr) {
            return createVpcrReady(request, creatorId, challengeType, organizationId, requestHash);
        }
        return createProvisioning(request, creatorId, identity, challengeType, organizationConfig, organizationId,
                requestHash);
    }

    private void requireSupportedTypeAndDefaultLanguage(PracticalChallengeRequest request) {
        if (request.getType() != null && !request.getType().isSupported()) {
            throw new UnsupportedChallengeTypeException(request.getType());
        }
        // SQL_QUERY is only ever written in SQL, so a request that leaves the language out gets it.
        if (request.getLanguage() == null && request.getType() == ChallengeType.SQL_QUERY) {
            request.setLanguage(ProgrammingLanguage.SQL);
        }
    }

    private void requireLegacyPersistence(PracticalChallengeRequest request, FrontendKind frontendKind,
            ResolvedBaseTemplate stackTemplate) {
        if (stackTemplate != null) {
            return;
        }
        // A web stack carries its own persistence in its pinned template, so the legacy Java plus H2 pin
        // (only for a challenge scaffolded from the language base) does not apply to it.
        composition.persistenceProblem(request.getPersistenceKind(), frontendKind).ifPresent(reason -> {
            throw new CompositionException(PracticalErrorCode.PERSISTENCE_KIND_UNAVAILABLE, reason);
        });
    }

    private void requireCsharpTemplate(PracticalChallengeRequest request, FrontendKind frontendKind, boolean isVpcr) {
        if (isVpcr || request.getLanguage() != ProgrammingLanguage.CSHARP) {
            return;
        }
        composition.templateProblem(request.getType(), request.getLanguage(), frontendKind).ifPresent(reason -> {
            throw new CompositionException(PracticalErrorCode.TECHNOLOGY_SELECTION_UNRESOLVED, reason);
        });
    }

    /**
     * Answers a creation replay of an existing challenge with the stored row. The field-level composition and target
     * checks run first, so a different language, frontend, stack or composition names the field; the request
     * fingerprint then catches any other difference (title, statement, difficulty, technologies, course...).
     * @param stored the existing challenge
     * @param request the replayed request
     * @param creatorId the id of the calling teacher
     * @param requestHash the fingerprint of the replayed request, null for a bare hand-off
     * @return the stored challenge
     */
    private PracticalChallengeResponse answerReplay(PracticalChallengeEntity stored, PracticalChallengeRequest request,
            String creatorId, String requestHash) {
        requireOrganization(stored);
        accessPolicy.requireEdit(stored, creatorId);
        if (!ChallengeOwnership.isCreator(stored, creatorId)) {
            throw missingChallenge(stored.getId());
        }
        ChallengeCompositionRules.requireSameAsPublished(stored, request);
        requireSameCreationRequest(stored, requestHash);
        return toResponse(stored, false);
    }

    /**
     * Refuses a replay whose body differs from the request that created the challenge. Rows without a stored
     * fingerprint (created before it existed, or from a bare hand-off) and bare hand-off replays are answered as
     * before, so the hand-off opening can still be replayed safely.
     * @param stored the existing challenge
     * @param requestHash the fingerprint of the replayed request, null for a bare hand-off
     * @throws CompositionException with {@link PracticalErrorCode#COMPOSITION_CONFLICT} on a different body
     */
    private static void requireSameCreationRequest(PracticalChallengeEntity stored, String requestHash) {
        if (stored.getCreationRequestHash() == null || requestHash == null
                || stored.getCreationRequestHash().equals(requestHash)) {
            return;
        }
        throw new CompositionException(PracticalErrorCode.COMPOSITION_CONFLICT,
                "A different creation request already created challenge " + stored.getId());
    }

    /**
     * Requires the creator of a challenge that names a course cohort to edit that cohort. It is the rule a
     * hand-off applies to the cohort Motor names, so both creation shapes answer the same way.
     * @param request the creation request, whose cohort is checked when it names one
     * @param creatorId the id of the creating teacher
     * @throws MotorAuthoringContextRejectedException when the caller does not edit the cohort
     */
    private void requireCreatorEditsCohort(PracticalChallengeRequest request, String creatorId) {
        String cohortId = request.getCourseCohortId();
        if (cohortId != null && !cohortId.isBlank() && !accessPolicy.canEditCohort(cohortId, creatorId)) {
            throw cohortRejection(cohortId, creatorId, new MotorAuthoringContextRejectedException(
                    "The caller does not edit the course cohort of challenge " + request.getChallengeId()));
        }
    }

    /**
     * Chooses the answer to a cohort the caller does not edit. A caller who cannot even see the cohort, whether
     * it does not exist, belongs to another organization or has no teaching role in it, gets the generic 404
     * when organizations are enforced, so the answer does not confirm the cohort exists.
     * @param cohortId the cohort the caller named
     * @param callerId the id of the caller
     * @param rejected the answer used while organizations are not enforced or the caller sees the cohort
     * @return the exception to throw
     */
    private RuntimeException cohortRejection(String cohortId, String callerId, RuntimeException rejected) {
        if (organizationAccess == null || accessPolicy.canViewCohort(cohortId, callerId)) {
            return rejected;
        }
        return organizationAccess.missingResource(rejected);
    }

    /**
     * Fails fast on a missing base template of a challenge type: the background job would only fail later.
     * A challenge created with a web stack is answered by the template that stack is pinned to, which creation
     * already resolved here, so the base template of its type and of the deployment is not consulted for the
     * backend. When that challenge also selects a frontend, the frontend template is resolved too, so a missing
     * frontend pin is refused at creation instead of provisioning an incomplete repository.
     * @param challengeType the catalogue row of the challenge
     * @param language the programming language of the challenge
     * @param frontendKind the selected frontend, {@link FrontendKind#NONE} when there is none
     * @param persistenceKind the persistence of the challenge, null for none
     * @param stackTemplate the template of the web stack the challenge names, null when it names none
     */
    private void requireBaseTemplate(ChallengeTypeEntity challengeType, ProgrammingLanguage language,
            FrontendKind frontendKind, PersistenceKind persistenceKind, ResolvedBaseTemplate stackTemplate) {
        if (stackTemplate != null) {
            if (frontendKind != null && frontendKind != FrontendKind.NONE) {
                baseTemplateResolver.resolveSelectedFrontend(
                        challengeType.getTemplateRepositoryUrl(), challengeType.getTemplateVersionCommitSha(),
                        gitProperties.getGithub().getBaseTemplateRepository(),
                        gitProperties.getGithub().getBaseTemplateCommitSha(), language.templateLanguage(),
                        frontendKind);
            }
            return;
        }
        if (persistenceKind == PersistenceKind.H2) {
            baseTemplateResolver.resolveForPersistence(
                    challengeType.getTemplateRepositoryUrl(), challengeType.getTemplateVersionCommitSha(),
                    gitProperties.getGithub().getBaseTemplateRepository(),
                    gitProperties.getGithub().getBaseTemplateCommitSha(), language.templateLanguage(),
                    frontendKind, persistenceKind);
        } else if (frontendKind == FrontendKind.NONE) {
            baseTemplateResolver.resolve(
                    challengeType.getTemplateRepositoryUrl(),
                    challengeType.getTemplateVersionCommitSha(),
                    gitProperties.getGithub().getBaseTemplateRepository(),
                    gitProperties.getGithub().getBaseTemplateCommitSha(), language.templateLanguage(),
                    frontendKind);
        } else {
            baseTemplateResolver.resolveSelectedFrontend(
                    challengeType.getTemplateRepositoryUrl(), challengeType.getTemplateVersionCommitSha(),
                    gitProperties.getGithub().getBaseTemplateRepository(),
                    gitProperties.getGithub().getBaseTemplateCommitSha(), language.templateLanguage(),
                    frontendKind);
        }
    }

    /**
     * Refuses a frontend or a web stack for a type that is only open to the console project of its language.
     * @param request the creation request
     * @param frontendKind the frontend the request selects
     * @param stackId the stack id the request names, null when it names none
     * @throws FrontendKindException when the request selects a frontend
     * @throws CompositionException when the request names a web stack
     */
    private void requireConsoleScope(PracticalChallengeRequest request, FrontendKind frontendKind, String stackId) {
        languagePolicy.gradedFrontendProblem(request.getType(), request.getLanguage(), frontendKind, stackId)
                .ifPresent(reason -> {
                    throw new FrontendKindException(PracticalErrorCode.FRONTEND_KIND_UNAVAILABLE, reason);
                });
        Optional<String> problem = languagePolicy.consoleScopeProblem(request.getType(), request.getLanguage(),
                frontendKind, stackId != null);
        if (problem.isEmpty()) {
            return;
        }
        if (frontendKind == FrontendKind.NONE) {
            throw new CompositionException(PracticalErrorCode.STACK_UNAVAILABLE, problem.get());
        }
        throw new FrontendKindException(PracticalErrorCode.FRONTEND_KIND_NOT_SUPPORTED, problem.get());
    }

    /**
     * Resolves the base template of a request that names a web stack. The request must name a stack of the
     * bundled contract that this deployment can run, and the stack must agree with the fields the request states
     * next to it; the answer is the template that stack is pinned to, which is configuration and not a copy.
     * @param stackId the stack id the request names, null or blank when it names none
     * @param request the creation request, whose stated fields the stack must agree with
     * @return the pinned template, null when the request names no stack
     * @throws CompositionException when the id is not a stack of the contract, this deployment cannot run it, or
     *         the stack disagrees with the rest of the request
     */
    private ResolvedBaseTemplate stackTemplate(String stackId, PracticalChallengeRequest request) {
        if (stackId == null) {
            return null;
        }
        StackBaseTemplates.RequiredStack required = requireStack(stackId);
        ChallengeStackAgreement.require(required.stack(), request.getLanguage(), frontendKindOf(request),
                request.getPersistenceKind(), request.getTechnologies());
        requireStackAppliesToType(request.getType(), required.stack().id(), required.stack().persistence());
        return required.template();
    }

    /**
     * Refuses a stack the challenge type cannot author. The H2 Spring stack is a service with an in-memory
     * database, outside the refactoring authoring contract.
     * @param type the challenge type
     * @param stackId the stack id
     * @param persistence the persistence the stack carries
     */
    private static void requireStackAppliesToType(ChallengeType type, String stackId, String persistence) {
        ChallengeCompositionRules.stackTypeProblem(type, stackId, persistence).ifPresent(reason -> {
            throw new CompositionException(PracticalErrorCode.STACK_UNAVAILABLE, reason);
        });
    }

    /**
     * Requires a stack of the contract this deployment can run. A deployment that cannot load the contract cannot
     * run any of its stacks, which is refused instead of provisioning the console template in their place.
     * @param stackId the stack id to resolve, not null
     * @return the declared stack and the template it is pinned to
     * @throws CompositionException when this deployment cannot resolve the stack
     */
    private StackBaseTemplates.RequiredStack requireStack(String stackId) {
        if (stackBaseTemplates == null) {
            throw new CompositionException(PracticalErrorCode.STACK_UNAVAILABLE,
                    "this deployment cannot resolve the web stacks, so it cannot run " + stackId);
        }
        return stackBaseTemplates.requireStack(stackId);
    }

    /**
     * The stack id a request names, without the surrounding blanks.
     * @param stackId the stack id the request names, null or blank when it names none
     * @return the trimmed id, null when the request names none
     */
    private static String stackIdOf(String stackId) {
        return stackId == null || stackId.isBlank() ? null : stackId.trim();
    }

    /**
     * Replaces the language, frontend, version and function of a request that names its technologies with what the
     * authoritative resolver says, so the fields sent next to the selection can never disagree with it. A request
     * without technologies is untouched. The resolver also receives the stack the request names, so it answers the
     * persistence and stack rule creation applies below, which stays as the backstop of a request without
     * technologies. Read-only: the resolver stores nothing and this runs before any side effect.
     * @param request the creation request, updated in place
     * @throws CompositionException if the selection does not resolve to a creatable challenge or a field disagrees
     */
    private void applyTechnologySelection(PracticalChallengeRequest request) {
        if (request.getTechnologies() == null) {
            return;
        }
        if (selectionResolver == null) {
            throw new CompositionException(PracticalErrorCode.TECHNOLOGY_SELECTION_UNRESOLVED,
                    "Technology selections cannot be resolved by this service");
        }
        TechnologySelectionResponse answer = selectionResolver.resolve(new TechnologySelectionRequest(
                request.getTechnologies(), request.getExecutionFunction(), request.getType(),
                request.getCompositionVersion(), stackIdOf(request.getStackId())));
        if (!TechnologySelectionResolver.RESOLVED.equals(answer.status())) {
            throw new CompositionException(PracticalErrorCode.TECHNOLOGY_SELECTION_UNRESOLVED,
                    answer.status() + (answer.unsupportedReason() == null ? "" : " " + answer.unsupportedReason())
                            + ": " + answer.message());
        }
        if (request.getLanguage() != null && request.getLanguage() != answer.language()) {
            throw inconsistent("language", request.getLanguage(), answer.language());
        }
        if (request.getFrontendKind() != null && request.getFrontendKind() != answer.frontendKind()) {
            throw inconsistent("frontend_kind", request.getFrontendKind(), answer.frontendKind());
        }
        if (request.getPersistenceKind() != null && request.getPersistenceKind() != answer.persistenceKind()) {
            throw inconsistent("persistence_kind", request.getPersistenceKind(), answer.persistenceKind());
        }
        request.setPersistenceKind(answer.persistenceKind());
        request.setLanguage(answer.language());
        request.setFrontendKind(answer.frontendKind());
        request.setCompositionVersion(answer.compositionVersion());
        request.setExecutionFunction(answer.executionFunction());
        if (answer.language() == ProgrammingLanguage.SQL && request.getType() == null) {
            request.setType(ChallengeType.SQL_QUERY);
        }
    }

    private static CompositionException inconsistent(String field, Object sent, Object resolved) {
        return new CompositionException(PracticalErrorCode.TECHNOLOGY_SELECTION_INCONSISTENT,
                field + " " + sent + " disagrees with the selected technologies, which resolve to " + resolved);
    }

    /**
     * A cohort id in the body is never a source of organization. When tenant filtering is enforced,
     * the course service must confirm it inside the caller organization before anything is stored,
     * so a professor cannot attach another institution's cohort to a row of their own.
     * @param courseCohortId cohort named by the request, possibly absent for legacy callers
     */
    private void requireCohortInCallerOrganization(String courseCohortId) {
        if (cohortOwnership == null || organizationAccess == null || !organizationAccess.isMultiOrgMode()
                || courseCohortId == null || courseCohortId.isBlank()) {
            return;
        }
        cohortOwnership.requireOwnedBy(courseCohortId, organizationAccess.organizationForNewChallenge());
    }

    /**
     * Inserts the row in PROVISIONING — the repository reference is the
     * deterministic name its repository will have, and there is no version
     * commit yet — and queues the background job to start once the insert
     * committed. Everything that can reject the request (Motor, the catalogue,
     * the Git configuration) already ran before this point, and the repository
     * is created later, off the request thread.
     * @param request the creation request
     * @param creatorId the id of the creating teacher
     * @param identity the validated professor Git author identity
     * @param challengeType the catalogue row of the challenge
     * @param organizationConfig the institutional template Git configuration from Backoffice
     * @param organizationId the trusted organization captured for the new challenge
     * @param requestHash the fingerprint of the creation request, null for a bare hand-off
     * @return the challenge as accepted, still PROVISIONING
     */
    private PracticalChallengeResponse createProvisioning(PracticalChallengeRequest request, String creatorId,
            ProfessorIdentity identity, ChallengeTypeEntity challengeType, OrganizationGitRepositoryConfig organizationConfig,
            UUID organizationId, String requestHash) {
        String challengeId = request.getChallengeId();
        Instant creationDatetime = Instant.now();
        ReservedRepository reserved = reserveRepository(challengeId, request.getTitle(), identity, organizationConfig);
        PracticalChallengeEntity challenge = provisioningRow(PracticalChallengeEntity.builder()
                .id(challengeId)
                .organizationId(organizationId)
                .challengeId(challengeId)
                .challengeType(challengeType)
                .statement(request.getStatement().trim())
                .courseId(request.getCourseId())
                .courseCohortId(request.getCourseCohortId())
                .ideTutorial(Boolean.TRUE.equals(request.getIdeTutorial()))
                .compositionVersion(request.getCompositionVersion())
                .executionFunction(request.getExecutionFunction())
                .persistenceKind(request.getPersistenceKind())
                .stackId(stackIdOf(request.getStackId()))
                .creationRequestHash(requestHash)
                .userCreatorId(creatorId), reserved, creationDatetime);
        PracticalChallengeEntity saved;
        try {
            saved = queueProvisioning(challenge, challengeId);
        } catch (DataIntegrityViolationException concurrentCreate) {
            // A simultaneous create with the same challenge id inserted first: answer it as a replay of that row.
            PracticalChallengeEntity winner = repository.findByIdWithCatalog(challengeId)
                    .orElseThrow(() -> concurrentCreate);
            return answerReplay(winner, request, creatorId, requestHash);
        }
        return toResponse(saved, false);
    }

    private PracticalChallengeResponse createVpcrReady(PracticalChallengeRequest request, String creatorId,
            ChallengeTypeEntity challengeType, UUID organizationId, String requestHash) {
        String challengeId = request.getChallengeId();
        Instant creationDatetime = Instant.now();
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id(challengeId)
                .organizationId(organizationId)
                .challengeId(challengeId)
                .challengeType(challengeType)
                .statement(request.getStatement().trim())
                .courseId(request.getCourseId())
                .courseCohortId(request.getCourseCohortId())
                .compositionVersion(request.getCompositionVersion())
                .executionFunction(request.getExecutionFunction())
                .persistenceKind(request.getPersistenceKind())
                .stackId(stackIdOf(request.getStackId()))
                .creationRequestHash(requestHash)
                .userCreatorId(creatorId)
                .repositoryUrl("")
                .provisioningStatus(ProvisioningStatus.READY)
                .provisioningUpdatedAt(creationDatetime)
                .creationDatetime(creationDatetime)
                .version(INITIAL_VERSION)
                .build();
        try {
            PracticalChallengeEntity saved = timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "save",
                    challengeId, () -> repository.save(challenge));
            return toResponse(saved, false);
        } catch (DataIntegrityViolationException concurrentCreate) {
            PracticalChallengeEntity winner = repository.findByIdWithCatalog(challengeId)
                    .orElseThrow(() -> concurrentCreate);
            return answerReplay(winner, request, creatorId, requestHash);
        }
    }

    /**
     * Creates an extra variant of a practical challenge: a new row of the pool of its base, sharing the
     * Motor id of the base. The variant is a complete challenge of its own, whose template repository is
     * provisioned in the background like the base's, but Motor and the Engine are never told about it.
     * Whoever may edit the pool base may add a variant: the creator of a challenge without a cohort, or a professor
     * or coordinator of its cohort. The variant belongs to the teacher who creates it. A variant cannot be the base
     * of another one, and Sokoban challenges have none because their state is kept per student, not per attempt.
     * @param id the id of the row the variant is created from, which must be a pool base
     * @param creatorId the id of the teacher creating the variant
     * @param name the name the teacher gives the variant, or null or blank for none
     * @return the new variant, still PROVISIONING
     * @throws PracticalChallengeNotFoundException when the challenge does not exist or the caller cannot see it;
     *         a caller who sees it but may not edit it (a read-only teacher of its cohort) gets a 403 instead
     * @throws ChallengeVariantNotAllowedException when the row is itself a variant, the challenge is Sokoban,
     *         the base is not READY yet with its version commits recorded, or the challenge is already published
     *         (publications freeze the base only, so a published challenge has no variants)
     * @throws RepositoryConflictException when the reserved repository name collides with the base's
     */
    public PracticalChallengeResponse createVariant(String id, String creatorId, String name) {
        PracticalChallengeEntity base = repository.findByIdWithCatalog(id)
                .orElseThrow(() -> missingChallenge(id));
        accessPolicy.requireEdit(base, creatorId);
        if (!base.isPoolBase()) {
            throw new ChallengeVariantNotAllowedException(
                    "The challenge " + id + " is a variant; create variants from its pool base");
        }
        if (isSokoban(base.getChallengeType())) {
            throw new ChallengeVariantNotAllowedException("Sokoban challenges do not support variants");
        }
        if (!base.isReady() || base.getVersionCommitSha() == null || base.getTestsVersionCommitSha() == null) {
            throw new ChallengeVariantNotAllowedException(
                    "The pool base must be ready before variants can be created");
        }
        if (publications != null && publications.findLatest(base.motorChallengeId()).isPresent()) {
            throw new ChallengeVariantNotAllowedException(
                    "A published challenge cannot get pool variants: publications do not cover pools yet");
        }
        ProfessorIdentity identity = professorIdentityProvider.professorIdentityFor(creatorId, base.getOrganizationId());
        ProgrammingLanguage language = languageOf(base.getChallengeType().getProfile().getLanguage().getName());
        FrontendKind frontendKind = frontendKindOf(base.getChallengeType());
        OrganizationGitRepositoryConfig organizationConfig =
                organizationGitRepositoryConfigPort.resolve(base.getOrganizationId());
        String stackId = base.getStackId();
        requireBaseTemplate(base.getChallengeType(), language, frontendKind, base.getPersistenceKind(),
                stackId == null ? null : requireStack(stackId).template());
        String variantId = UUID.randomUUID().toString();
        String title = engineStubResolver.resolveOrThrow(base.motorChallengeId()).getTitle();
        ReservedRepository reserved = reserveRepository(variantId, title, identity, organizationConfig);
        if (reserved.slug().equalsIgnoreCase(base.getRepositorySlug())) {
            throw new RepositoryConflictException("The variant repository name collides with its base");
        }
        PracticalChallengeEntity variant = provisioningRow(PracticalChallengeEntity.builder()
                .id(variantId)
                .organizationId(base.getOrganizationId())
                .challengeId(base.motorChallengeId())
                .challengeType(base.getChallengeType())
                .statement(base.getStatement())
                .courseId(base.getCourseId())
                .courseCohortId(base.getCourseCohortId())
                .ideTutorial(base.isIdeTutorial())
                .compositionVersion(base.getCompositionVersion())
                .executionFunction(base.getExecutionFunction())
                .persistenceKind(base.getPersistenceKind())
                .stackId(stackId)
                // The variant receives the tree of its base, so it also receives the layout the base was
                // provisioned with; the provisioning keeps it when it copies the content.
                .componentsLayout(base.isComponentsLayout())
                .variantName(name == null || name.isBlank() ? null : name.trim())
                .userCreatorId(creatorId), reserved, Instant.now());
        PracticalChallengeEntity inserted = transactions.execute(status -> insertVariant(id, variant, variantId));
        return toResponse(inserted, false);
    }

    /**
     * Inserts a variant and copies the evaluation configuration of its base in one transaction. The base is read
     * again under its pessimistic lock, so the copy sees one consistent snapshot even when the base is edited at the
     * same time. The provisioning of the variant is queued in the same transaction and starts after it commits.
     * @param baseId the id of the pool base
     * @param variant the variant row, not yet inserted
     * @param variantId the id of the variant row
     * @return the variant as inserted
     * @throws ChallengeVariantNotAllowedException when the base stopped being ready with its version commits recorded
     */
    private PracticalChallengeEntity insertVariant(String baseId, PracticalChallengeEntity variant, String variantId) {
        PracticalChallengeEntity base = repository.findByIdForUpdate(baseId)
                .orElseThrow(() -> new PracticalChallengeNotFoundException(baseId));
        if (!base.isReady() || base.getVersionCommitSha() == null || base.getTestsVersionCommitSha() == null) {
            throw new ChallengeVariantNotAllowedException(
                    "The pool base must be ready before variants can be created");
        }
        PracticalChallengeEntity inserted = queueProvisioning(variant, variantId);
        evaluationConfigCopier.copy(base, inserted);
        return inserted;
    }

    /**
     * Reserves the readable name of a template repository and the URL it has in the institutional organization.
     * @param rowId the id of the row that owns the repository
     * @param title the challenge title the name is derived from
     * @param identity the validated professor Git author identity
     * @param organizationConfig the institutional template Git configuration from Backoffice
     * @return the reserved name and URL
     */
    private ReservedRepository reserveRepository(String rowId, String title, ProfessorIdentity identity,
            OrganizationGitRepositoryConfig organizationConfig) {
        String name = namingService.reserveTemplateName(rowId, title, identity.githubUsername());
        String organization = organizationConfig.organization();
        String url = organization == null || organization.isBlank() ? name : organization + "/" + name;
        return new ReservedRepository(name, url);
    }

    /**
     * Completes a row of a challenge in PROVISIONING with the reserved repository and creation instant.
     * @param fields the builder of the row, without the repository and the provisioning state
     * @param reserved the repository reserved for the row
     * @param creationDatetime the creation instant
     * @return the row, not yet persisted
     */
    private static PracticalChallengeEntity provisioningRow(PracticalChallengeEntityBuilder fields,
            ReservedRepository reserved, Instant creationDatetime) {
        PracticalChallengeEntity challenge = fields
                .repositoryUrl(reserved.url())
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningUpdatedAt(creationDatetime)
                .creationDatetime(creationDatetime)
                .version(INITIAL_VERSION)
                .build();
        challenge.recordRepositorySlug(reserved.slug());
        return challenge;
    }

    /**
     * Inserts a row and queues its background provisioning to start once the insert committed.
     * @param challenge the row to insert
     * @param rowId the id of the row, which the background job works on
     * @return the row as saved
     */
    private PracticalChallengeEntity queueProvisioning(PracticalChallengeEntity challenge, String rowId) {
        return timings.phase(ProvisioningTimings.FLOW_CHALLENGE_CREATE, "save", rowId, () -> {
            PracticalChallengeEntity inserted = repository.save(challenge);
            provisioningDispatcher.submitAfterCommit(rowId);
            return inserted;
        });
    }

    private UUID callerOrganization() {
        return organizationAccess == null ? null : organizationAccess.organizationForNewChallenge();
    }

    /**
     * Fills the creation request with the metadata of the challenge Motor
     * owns: Motor stays the source of truth for the title and the difficulty.
     * The statement starts at its default (it is authored in this service's
     * own authoring page afterwards), the type is the one the professor chose
     * in that hand-off, defaulting to Java algorithms when the request carried
     * none, and the language stays Java (the only supported so far). The course
     * stays the one the caller sent: it resolves the Git configuration of the
     * challenge template.
     *
     * <p>When Motor's context names a course cohort, the challenge belongs to that cohort: the course the request
     * names must be the same one (or none), and the caller must be an editor of it, which replaces the author check.
     * Without a cohort in the context, the challenge keeps the author rule.
     * @param request the bare hand-off request to fill
     * @param professorId the id of the authenticated professor
     * @throws MotorAuthoringContextUnavailableException when Motor has no
     *         context for the challenge, or cannot be reached
     * @throws MotorAuthoringContextRejectedException when the context
     *         belongs to another professor or is not a practical challenge, or when its cohort is not the
     *         one the request names or is not one the caller edits
     */
    private void applyMotorAuthoringContext(PracticalChallengeRequest request, String professorId) {
        String challengeId = request.getChallengeId();
        MotorAuthoringContextResponse context = motorAuthoringContext.fetch(challengeId, callerOrganization())
                .orElseThrow(() -> new MotorAuthoringContextUnavailableException(
                        "Motor does not answer an authoring context for challenge " + challengeId));
        String contextCohortId = context.getCourseCohortId();
        if (contextCohortId != null && !contextCohortId.isBlank()) {
            applyMotorCohort(request, contextCohortId, professorId);
        } else if (context.getAuthorId() == null || !context.getAuthorId().equals(professorId)) {
            throw new MotorAuthoringContextRejectedException(
                    "The challenge " + challengeId + " is authored by another professor");
        }
        if (context.getType() == null || !"PRACTICAL".equalsIgnoreCase(context.getType())) {
            throw new MotorAuthoringContextRejectedException(
                    "The challenge " + challengeId + " is not a practical challenge");
        }
        if (context.getTitle() == null || context.getTitle().isBlank()
                || context.getDifficulty() == null) {
            throw new MotorAuthoringContextRejectedException(
                    "Motor's authoring context of challenge " + challengeId
                            + " carries no title or difficulty");
        }
        request.setTitle(context.getTitle());
        request.setIdeTutorial(Boolean.TRUE.equals(context.getIdeTutorial()));
        request.setStatement("");
        request.setDifficulty(context.getDifficulty());
        if (request.getType() == null) {
            request.setType(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS);
        }
        if (request.getLanguage() == null) {
            request.setLanguage(request.getType() == ChallengeType.SQL_QUERY
                    ? ProgrammingLanguage.SQL : ProgrammingLanguage.JAVA);
        }
    }

    /**
     * Binds a hand-off to the course cohort Motor names for the challenge. The request must name that cohort or
     * none, and the caller must edit it; the cohort is then the one the challenge is created in.
     * @param request the hand-off request to fill
     * @param contextCohortId the cohort Motor's authoring context names
     * @param professorId the id of the authenticated professor
     * @throws MotorAuthoringContextRejectedException when the request names another cohort, or the caller is not
     *         an editor of the cohort
     */
    private void applyMotorCohort(PracticalChallengeRequest request, String contextCohortId, String professorId) {
        String requestedCohortId = request.getCourseCohortId();
        if (requestedCohortId != null && !requestedCohortId.equals(contextCohortId)) {
            throw new MotorAuthoringContextRejectedException(
                    "The cohort of challenge " + request.getChallengeId() + " is not the one the request names");
        }
        if (!accessPolicy.canEditCohort(contextCohortId, professorId)) {
            throw cohortRejection(contextCohortId, professorId, new MotorAuthoringContextRejectedException(
                    "The caller does not edit the course cohort of challenge " + request.getChallengeId()));
        }
        request.setCourseCohortId(contextCohortId);
    }

    /**
     * Edits the statement of a challenge. Only a caller who may edit it may do so: the creator of a challenge
     * without a cohort, or a professor or coordinator of its cohort. The statement is re-derived into the
     * template repository so the
     * challenge row and its content stay consistent. Editing never touches the
     * attempts already started: each one keeps its own repository and commit
     * references, which is the historical academic evidence.
     * @param id the challenge id
     * @param request the new statement
     * @param callerId the id of the editing professor
     * @return the challenge updated
     */
    public PracticalChallengeResponse update(String id, PracticalChallengeUpdateRequest request, String callerId) {
        PracticalChallengeEntity challenge = repository.findByIdWithCatalog(id)
                .orElseThrow(() -> missingChallenge(id));
        requireOrganization(challenge);
        accessPolicy.requireEdit(challenge, callerId);
        ProfessorIdentity identity = hasTemplateRepository(challenge)
                ? professorIdentityProvider.professorIdentityFor(callerId, challenge.getOrganizationId()) : null;
        String statement = request.getStatement().trim();
        if (!challenge.isReady() && !statement.equals(challenge.getStatement())) {
            return updateWithoutRepository(id, request, callerId, challenge, statement);
        }
        if (!statement.equals(challenge.getStatement())) {
            if (identity == null) {
                repository.updateStatement(id, statement);
                return toResponse(repository.findByIdWithCatalog(id)
                        .orElseThrow(() -> new PracticalChallengeNotFoundException(id)), false);
            }
            CommitResult result = workspaceService.commitDerivedStatement(challenge, callerId, statement,
                    request.getExpectedMainSha(), identity);
            if (repository.publishStatementAtVersion(id, result.commitSha(), statement) == 0) {
                throw new TemplateRefConflictException(
                        "A newer template version was accepted while the statement edit was being published;"
                                + " reload and retry");
            }
            workspaceService.publishTemplateCommitted(id);
            return toResponse(repository.findByIdWithCatalog(id)
                    .orElseThrow(() -> new PracticalChallengeNotFoundException(id)), false);
        }
        return toResponse(challenge, false);
    }

    /**
     * Edits the statement of a challenge whose template repository does not
     * exist yet: the statement is only stored in the row, because the template
     * starts as a copy of the base template and its first save derives the
     * statement file from the row. When the template keeps the statement as a
     * file of the repository (the legacy layout), the edit needs the repository
     * and it is refused until it exists. The write is a targeted update that
     * never touches a provisioning column, so it cannot overwrite the state the
     * background job is moving.
     * @param id the challenge id
     * @param request the new statement request, replayed when the challenge turned READY meanwhile
     * @param callerId the id of the editing professor
     * @param challenge the challenge loaded, not READY
     * @param statement the trimmed new statement
     * @return the challenge updated
     */
    private PracticalChallengeResponse updateWithoutRepository(String id, PracticalChallengeUpdateRequest request,
            String callerId, PracticalChallengeEntity challenge, String statement) {
        provisioningService.requireDatabaseOnlyStatementEdit(challenge);
        if (repository.updateStatementWhileNotReady(id, ProvisioningStatus.READY, statement) == 0) {
            return update(id, request, callerId);
        }
        return toResponse(repository.findByIdWithCatalog(id)
                .orElseThrow(() -> missingChallenge(id)), false);
    }

    /**
     * Lists the practical challenges of a creating teacher, degrading rows
     * without Engine data with a fallback value instead of discarding them.
     * @param creatorId the id of the creating teacher, required
     * @return the challenges, from the most recent to the oldest
     */
    @Transactional(readOnly = true)
    public List<PracticalChallengeSummaryResponse> findAll(String creatorId) {
        Objects.requireNonNull(creatorId, "creatorId is required");
        return summaries(organizationAccess != null && organizationAccess.isMultiOrgMode()
                ? repository.findAllByUserCreatorIdAndOrganizationIdOrderByCreationDatetimeDesc(
                        creatorId, organizationAccess.currentPersonOrganization())
                : repository.findAllByUserCreatorIdOrderByCreationDatetimeDesc(creatorId));
    }

    /**
     * Lists the pool bases of a course cohort whoever created them, for a caller who may see the cohort's
     * challenges. Used by the listing filtered by course cohort.
     * @param courseCohortId the cohort the challenges belong to
     * @param callerId the id of the caller, who must hold a teaching role of the cohort that may see it
     * @return the pool bases of the cohort, from the most recent to the oldest
     * @throws CourseAccessDeniedException when the caller holds no teaching role that may see the cohort
     */
    @Transactional(readOnly = true)
    public List<PracticalChallengeSummaryResponse> findAllOfCourse(String courseCohortId, String callerId) {
        if (!accessPolicy.canViewCohort(courseCohortId, callerId)) {
            var denied = new CourseAccessDeniedException();
            throw organizationAccess == null ? denied : organizationAccess.missingResource(denied);
        }
        return summaries(organizationAccess != null && organizationAccess.isMultiOrgMode()
                ? repository.findAllByCourseCohortIdAndOrganizationIdOrderByCreationDatetimeDesc(
                        courseCohortId, organizationAccess.currentPersonOrganization())
                : repository.findAllByCourseCohortIdOrderByCreationDatetimeDesc(courseCohortId));
    }

    /**
     * Lists practical challenges paged for the creator.
     * @param creatorId the creator id, required
     * @param page zero-based page index
     * @param size page size
     * @return the paged summaries
     */
    @Transactional(readOnly = true)
    public PracticalChallengePagedResponse findPaged(String creatorId, int page, int size) {
        Objects.requireNonNull(creatorId, "creatorId is required");
        org.springframework.data.domain.Pageable pageable = org.springframework.data.domain.PageRequest.of(page, size);
        org.springframework.data.domain.Page<PracticalChallengeEntity> pageResult =
                organizationAccess != null && organizationAccess.isMultiOrgMode()
                ? repository.findPoolBasesByUserCreatorIdAndOrganizationId(
                        creatorId, organizationAccess.currentPersonOrganization(), pageable)
                : repository.findPoolBasesByUserCreatorId(creatorId, pageable);
        return toPagedResponse(pageResult);
    }

    /**
     * Lists practical challenges paged for a course cohort.
     * @param courseCohortId the course cohort id, required
     * @param callerId the caller id, required
     * @param page zero-based page index
     * @param size page size
     * @return the paged summaries
     */
    @Transactional(readOnly = true)
    public PracticalChallengePagedResponse findPagedOfCourse(String courseCohortId, String callerId,
            int page, int size) {
        if (!accessPolicy.canViewCohort(courseCohortId, callerId)) {
            var denied = new CourseAccessDeniedException();
            throw organizationAccess == null ? denied : organizationAccess.missingResource(denied);
        }
        org.springframework.data.domain.Pageable pageable = org.springframework.data.domain.PageRequest.of(page, size);
        org.springframework.data.domain.Page<PracticalChallengeEntity> pageResult =
                organizationAccess != null && organizationAccess.isMultiOrgMode()
                ? repository.findPoolBasesByCourseCohortIdAndOrganizationId(
                        courseCohortId, organizationAccess.currentPersonOrganization(), pageable)
                : repository.findPoolBasesByCourseCohortId(courseCohortId, pageable);
        return toPagedResponse(pageResult);
    }

    private PracticalChallengePagedResponse toPagedResponse(
            org.springframework.data.domain.Page<PracticalChallengeEntity> pageResult) {
        List<PracticalChallengeEntity> challenges = pageResult.getContent();
        Map<String, Integer> poolSizes = poolSizes(challenges);
        Map<String, StubEngineChallengeEntity> engineDataById = engineStubResolver.resolveBatch(
                challenges.stream().map(PracticalChallengeEntity::motorChallengeId).toList());
        List<PracticalChallengeSummaryResponse> summaries = challenges.stream()
                .map(challenge -> toSummary(challenge, engineDataById,
                        poolSizes.getOrDefault(challenge.motorChallengeId(), 1)))
                .toList();
        return PracticalChallengePagedResponse.builder()
                .content(summaries)
                .page(pageResult.getNumber())
                .size(pageResult.getSize())
                .totalElements(pageResult.getTotalElements())
                .totalPages(pageResult.getTotalPages())
                .last(pageResult.isLast())
                .build();
    }

    private List<PracticalChallengeSummaryResponse> summaries(List<PracticalChallengeEntity> rows) {
        List<PracticalChallengeEntity> challenges = rows.stream()
                .filter(PracticalChallengeEntity::isPoolBase)
                .toList();
        Map<String, Integer> poolSizes = poolSizes(challenges);
        Map<String, StubEngineChallengeEntity> engineDataById = engineStubResolver.resolveBatch(
                challenges.stream().map(PracticalChallengeEntity::motorChallengeId).toList());
        return challenges.stream()
                .map(challenge -> toSummary(challenge, engineDataById,
                        poolSizes.getOrDefault(challenge.motorChallengeId(), 1)))
                .toList();
    }

    /**
     * Counts every row of each pool of the given Motor challenge ids, whoever created each row, in one
     * grouped query. Without ids there is nothing to count, so the query is not run.
     * Pools are counted inside the organization of their base, never across organizations.
     * @param bases the pool bases listed
     * @return the row count of each pool, keyed by its Motor challenge id
     */
    private Map<String, Integer> poolSizes(List<PracticalChallengeEntity> bases) {
        Map<String, Integer> sizes = new HashMap<>();
        for (UUID organizationId : bases.stream().map(PracticalChallengeEntity::getOrganizationId).distinct()
                .toList()) {
            List<String> motorIds = bases.stream()
                    .filter(base -> Objects.equals(base.getOrganizationId(), organizationId))
                    .map(PracticalChallengeEntity::motorChallengeId).toList();
            repository.countPoolRows(motorIds, organizationId)
                    .forEach(row -> sizes.put((String) row[0], ((Long) row[1]).intValue()));
        }
        return sizes;
    }

    /**
     * Lists the rows of the pool of a challenge the caller may see: the pool base first, then its variants
     * in creation order. The pool is the one of the Motor id of the row named, so the list is the same
     * whichever row of the pool is named.
     * @param id the id of a row of the pool
     * @param creatorId the id of the caller, who must be allowed to see the challenge
     * @return the rows of the pool
     * @throws PracticalChallengeNotFoundException when the challenge does not exist or the caller cannot see it
     */
    @Transactional(readOnly = true)
    public List<ChallengeVariantResponse> findVariants(String id, String creatorId) {
        PracticalChallengeEntity challenge = repository.findById(id)
                .orElseThrow(() -> missingChallenge(id));
        accessPolicy.requireView(challenge, creatorId);
        return repository.findPoolRows(challenge.motorChallengeId(), challenge.getOrganizationId()).stream()
                .sorted(Comparator.comparing((PracticalChallengeEntity row) -> !row.isPoolBase()))
                .map(PracticalChallengeService::toVariant)
                .toList();
    }

    /**
     * Removes a failed variant from the pool without deleting its row: the content, the attempts and the audit
     * stay, and the pool stops listing it. Only a FAILED variant of this base can be removed.
     * @param baseId the id of the pool base
     * @param variantId the id of the variant
     * @param callerId the caller, who must be allowed to edit the base
     * @throws PracticalChallengeNotFoundException if the base or the variant is not visible to the caller
     * @throws ChallengeVariantNotAllowedException if the base is not a pool base or the variant is not FAILED
     */
    public void removeVariant(String baseId, String variantId, String callerId) {
        PracticalChallengeEntity base = repository.findByIdWithCatalog(baseId)
                .orElseThrow(() -> missingChallenge(baseId));
        accessPolicy.requireEdit(base, callerId);
        if (!base.isPoolBase()) {
            throw new ChallengeVariantNotAllowedException(
                    "A variant cannot be the base of its own pool; remove it from its pool base");
        }
        PracticalChallengeEntity variant = repository.findByIdWithCatalog(variantId)
                .filter(row -> !row.isPoolBase()
                        && row.getOrganizationId().equals(base.getOrganizationId())
                        && base.motorChallengeId().equals(row.motorChallengeId()))
                .orElseThrow(() -> missingChallenge(variantId));
        if (variant.getProvisioningStatus() != ProvisioningStatus.FAILED) {
            throw new ChallengeVariantNotAllowedException("Only a failed variant can be removed");
        }
        variant.markRemoved(callerId, Instant.now());
        repository.save(variant);
    }

    /**
     * Finds a challenge by id. A caller who may edit it sees all of it, a caller who may only see it (a
     * read-only teacher of its cohort) sees it without the content repository reference, a student sees it
     * the same way, and anyone else gets a 404.
     * @param id the challenge id
     * @param callerId the id of the caller
     * @param callerIsStudent whether the caller has the student role
     * @return the detail the caller is allowed to see
     */
    @Transactional(readOnly = true)
    public PracticalChallengeResponse findById(String id, String callerId, boolean callerIsStudent) {
        PracticalChallengeEntity challenge = readableChallenge(id, callerId, callerIsStudent);
        return toResponse(challenge, hidesContentReference(challenge, callerId, callerIsStudent));
    }

    /**
     * Tells whether the detail hides the content reference from the caller. A student never sees the reference
     * of a challenge that belongs to a cohort, so the course source is not asked for that answer; anyone else
     * sees it only when it may edit the challenge.
     * @param challenge the challenge
     * @param callerId the id of the caller
     * @param callerIsStudent whether the caller has the student role
     * @return whether the content reference is hidden
     */
    private boolean hidesContentReference(PracticalChallengeEntity challenge, String callerId,
            boolean callerIsStudent) {
        String cohortId = challenge.getCourseCohortId();
        boolean studentOfCohort = callerIsStudent && cohortId != null && !cohortId.isBlank();
        return studentOfCohort || !accessPolicy.canEdit(challenge, callerId);
    }

    /**
     * Checks the same visibility as the challenge detail without loading Motor data or building a detail response.
     * @param id the challenge id
     * @param callerId authenticated caller
     * @param callerIsStudent whether the caller has student-only visibility
     */
    @Transactional(readOnly = true)
    public void authorizeRead(String id, String callerId, boolean callerIsStudent) {
        readableChallenge(id, callerId, callerIsStudent);
    }

    private PracticalChallengeEntity readableChallenge(String id, String callerId, boolean callerIsStudent) {
        PracticalChallengeEntity challenge = repository.findById(id)
                .orElseThrow(() -> missingChallenge(id));
        requireOrganization(challenge);
        if (callerIsStudent) {
            return challenge;
        }
        accessPolicy.requireView(challenge, callerId);
        return challenge;
    }

    private void requireOrganization(PracticalChallengeEntity challenge) {
        if (organizationAccess != null) {
            organizationAccess.requireChallenge(challenge);
        }
    }

    private RuntimeException missingChallenge(String challengeId) {
        return organizationAccess != null && organizationAccess.isMultiOrgMode()
                ? new ResourceNotFoundException() : new PracticalChallengeNotFoundException(challengeId);
    }

    /**
     * Language of a catalog row, read from the name it stores.
     * @param storedName the name stored in the row
     * @return the language it names
     * @throws IllegalStateException if no supported language carries it
     */
    private static ProgrammingLanguage languageOf(String storedName) {
        return ProgrammingLanguage.fromStoredName(storedName)
                .orElseThrow(() -> new IllegalStateException("The stored language is not supported: " + storedName));
    }

    private PracticalChallengeResponse toResponse(PracticalChallengeEntity challenge, boolean hideContentReference) {
        StubEngineChallengeEntity engineData = engineStubResolver.resolveOrThrow(challenge.motorChallengeId());
        ChallengeTypeEntity challengeType = challenge.getChallengeType();
        return response(challenge, engineData, hideContentReference, catalog.typeOf(challengeType),
                languageOf(challengeType.getProfile().getLanguage().getName()), frontendKindOf(challengeType));
    }

    /**
     * Maps a challenge to its response. The content reference (repository and
     * version commit) is hidden from students and while the repository does not
     * exist yet; the provisioning state is reported to the creator.
     * @param challenge the challenge
     * @param engineData the Engine data of the challenge
     * @param hideContentReference whether the caller must not see the content reference
     * @param type the challenge type
     * @param language the programming language
     * @param frontendKind the selected frontend
     * @return the response payload
     */
    private PracticalChallengeResponse response(PracticalChallengeEntity challenge,
            StubEngineChallengeEntity engineData, boolean hideContentReference, ChallengeType type,
            ProgrammingLanguage language, FrontendKind frontendKind) {
        boolean contentAvailable = !hideContentReference && challenge.isReady();
        boolean reportState = !hideContentReference;
        ProvisioningStatus status = reportState ? challenge.getProvisioningStatus() : null;
        String errorCode = status == ProvisioningStatus.FAILED ? challenge.getProvisioningErrorCode() : null;
        return new PracticalChallengeResponse(
                challenge.getId(),
                engineData.getTitle(),
                challenge.getStatement(),
                engineData.getDifficulty(),
                type,
                language,
                frontendKind,
                contentAvailable ? challenge.getRepositoryUrl() : null,
                contentAvailable ? challenge.getVersionCommitSha() : null,
                challenge.getCourseCohortId(),
                status,
                errorCode,
                challenge.getCompositionVersion(),
                challenge.getExecutionFunction(),
                challenge.getPersistenceKind(),
                challenge.getStackId(),
                challenge.isComponentsLayout() ? Boolean.TRUE : null
        );
    }

    private static boolean hasTemplateRepository(PracticalChallengeEntity challenge) {
        return challenge.getRepositoryUrl() != null && !challenge.getRepositoryUrl().isBlank();
    }

    private static FrontendKind frontendKindOf(PracticalChallengeRequest request) {
        return request.getFrontendKind() == null ? FrontendKind.NONE : request.getFrontendKind();
    }

    private static FrontendKind frontendKindOf(ChallengeTypeEntity challengeType) {
        return challengeType.getFrontendKind() == null ? FrontendKind.NONE : challengeType.getFrontendKind();
    }

    /**
     * Maps a row of a pool to its variant summary.
     * @param row the row
     * @return the summary, carrying the Motor id the row belongs to
     */
    private static ChallengeVariantResponse toVariant(PracticalChallengeEntity row) {
        return ChallengeVariantResponse.builder()
                .id(row.getId())
                .challengeId(row.motorChallengeId())
                .name(row.getVariantName())
                .provisioningStatus(row.getProvisioningStatus())
                .creationDatetime(row.getCreationDatetime())
                .build();
    }

    /**
     * Tells whether a catalogue row is the Sokoban type, which has no variants.
     * @param challengeType the catalogue row
     * @return {@code true} for the Sokoban code gates type
     */
    private static boolean isSokoban(ChallengeTypeEntity challengeType) {
        return PracticalChallengeCatalog.typeOfId(challengeType.getId())
                .filter(ChallengeType.SOKOBAN_CODE_GATES::equals)
                .isPresent();
    }

    /**
     * The repository name reserved for a row, and the URL the repository has.
     * @param slug the reserved readable name
     * @param url the repository URL, prefixed with the organization when there is one
     */
    private record ReservedRepository(String slug, String url) {
    }

    private PracticalChallengeSummaryResponse toSummary(
            PracticalChallengeEntity challenge, Map<String, StubEngineChallengeEntity> engineDataById,
            int variantCount) {
        StubEngineChallengeEntity engineData = engineStubResolver.resolveFromBatchOrFallback(
                engineDataById, challenge.motorChallengeId());
        return new PracticalChallengeSummaryResponse(
                challenge.getId(),
                engineData.getTitle(),
                engineData.getDifficulty(),
                challenge.getCreationDatetime(),
                null,
                variantCount
        );
    }
}
