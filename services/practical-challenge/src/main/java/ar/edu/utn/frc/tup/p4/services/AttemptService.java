package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixBaselineService;
import ar.edu.utn.frc.tup.p4.refactoring.application.RefactoringBaselineService;
import ar.edu.utn.frc.tup.p4.dtos.AttemptCreateRequest;
import ar.edu.utn.frc.tup.p4.dtos.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.dtos.MandatoryConditionView;
import ar.edu.utn.frc.tup.p4.dtos.AttemptFinalizedResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptProvisioningStatusResponse;
import ar.edu.utn.frc.tup.p4.dtos.AttemptResponse;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.enums.ResolutionMode;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidAttemptCohortException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.inline.application.InlineAttemptService;
import ar.edu.utn.frc.tup.p4.inline.application.InlineGradingVersionService;
import ar.edu.utn.frc.tup.p4.sql.application.SqlFeature;
import ar.edu.utn.frc.tup.p4.sql.git.SqlGitAttemptPlanner;
import ar.edu.utn.frc.tup.p4.sql.git.SqlGitBinding;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.port.BaseTemplateResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ResolvedBaseTemplate;
import ar.edu.utn.frc.tup.p4.workspace.application.port.StudentIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.StudentIdentity;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AiPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.AttemptMode;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.StudentKeyMode;
import ar.edu.utn.frc.tup.p4.assistant.domain.StudentKeyModeSource;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptActivationService;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptConnectionState;
import ar.edu.utn.frc.tup.p4.assessment.session.application.AttemptIdentityFenceService;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptTechnicallyAbortedException;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptAbortFenceEntity;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptProvisioningPendingException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningDispatcher;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningProperties;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningWaiter;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.StartFailures;
import ar.edu.utn.frc.tup.p4.publication.application.PublicationStore;
import ar.edu.utn.frc.tup.p4.vpcr.services.ReviewChallengeService;

import lombok.RequiredArgsConstructor;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Use case for creating and querying attempts. When an attempt opens it queues
 * the provisioning of the dedicated student repository from the exercise
 * template the professor authored for that challenge, which is the template
 * stored on the challenge row, and the background job records its real URL; the
 * code itself never reaches this database.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class AttemptService {

    /**
     * Status of an attempt that has not been submitted yet.
     */
    private static final String STATUS_STARTED = "STARTED";

    /**
     * Status of an attempt that has already been submitted.
     */
    private static final String STATUS_SUBMITTED = "SUBMITTED";

    /**
     * Attempt repository.
     */
    private final AttemptJpaRepository attemptRepository;

    /**
     * Practical challenge repository.
     */
    private final PracticalChallengeJpaRepository challengeRepository;

    /**
     * Engine data resolution per challenge.
     */
    private final EngineStubDataResolver engineStubResolver;

    /**
     * Per-course Git configuration.
     */
    private final CourseGitConfigPort courseGitConfigPort;

    /**
     * Resolves the base template a student workspace is generated from.
     */
    private final BaseTemplateResolver baseTemplateResolver;

    /**
     * Module properties that carry the global base template.
     */
    private final WorkspaceGitProperties gitProperties;

    /** Atomic persistence of verified template and private reference facts. */
    private final AttemptTemplateBindingService templateBindings;
    /** Reserves the readable attempt repository name and its ordinal. */
    private final RepositoryNamingService namingService;
    /** Resolves the attempt author identity once from the Users service. */
    private final StudentIdentityProvider studentIdentityProvider;

    /** Read policy shared with the correction read and the frozen submission reader. */
    private final AttemptReadAccessPolicy accessPolicy;

    /** Loads the attempt of the detail in its own transaction, before authorizing. */
    private final TransactionTemplate transactionTemplate;

    /** Starts the background job of an attempt queued by the start. */
    private final AttemptProvisioningDispatcher provisioningDispatcher;

    /** Waits, off any transaction, for the outcome of the background job. */
    private final AttemptProvisioningWaiter provisioningWaiter;

    /** Settings of the provisioning, source of the {@code Retry-After} hint. */
    private final AttemptProvisioningProperties provisioningProperties;

    /** Captures repository grading configuration in the transaction that inserts the attempt. */
    private final LlmGradingVersionService llmGradingVersions;

    /** Draws the variant row a new attempt is bound to, when the challenge has a pool. */
    private final ChallengePoolDrawService pools;

    /** Who may edit the challenge; the content references are shown only to those who may. */
    private final ChallengeAccessPolicy challengeAccess;

    /** Grading versions of inline attempts; null when the module is absent. */
    private InlineGradingVersionService inlineVersions;

    /** Resolves immutable VPCR content versions for inline review attempts. */
    private ReviewChallengeService vpcrContent;

    /** Switch of the SQL challenges; null when the module is absent. */
    private SqlFeature sqlFeature;

    /** Decides whether an SQL attempt keeps its answer in Git; null when the module is absent. */
    private SqlGitAttemptPlanner sqlGitAttempts;

    /** Consulta el modo de clave propia del curso; null cuando el modulo del asistente no esta. */
    private StudentKeyModeSource studentKeyModes;

    /**
     * Timing of the provisioning phases. Log-only until Spring wires the
     * metrics-aware instance.
     */
    private ProvisioningTimings timings = ProvisioningTimings.logOnly();

    /** Organization guard, optional only in isolated unit tests. */
    private OrganizationAccess organizationAccess;

    /** Durable create/abort identity fence, optional only in isolated unit tests. */
    private AttemptIdentityFenceService identityFence;

    /** Runs against the original code of bug-fixing challenges; null when the module is absent. */
    private BugFixBaselineService bugFixBaselines;

    /** Runs against the starter of refactoring challenges; null when the module is absent. */
    private RefactoringBaselineService refactoringBaselines;

    /** Optional publication store; absent in legacy deployments and isolated tests. */
    private PublicationStore publications;

    /** Lifecycle projections and connection truth; absent only in isolated unit tests. */
    private AttemptActivationService activationService;

    /**
     * Wires the timings that also feed the meter registry.
     * @param provisioningTimings the timings of the provisioning flows
     */
    @Autowired(required = false)
    public void setProvisioningTimings(ProvisioningTimings provisioningTimings) {
        this.timings = provisioningTimings;
    }

    /**
     * Wires organization checks for HTTP-backed service calls.
     * @param access the organization access adapter
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Wires the durable create/abort identity fence without changing isolated unit tests.
     * @param fence service shared with the technical abort
     */
    @Autowired(required = false)
    public void setIdentityFence(AttemptIdentityFenceService fence) {
        this.identityFence = fence;
    }

    /**
     * Wires the runs against the original code, which gate the attempts of a
     * bug-fixing challenge.
     * @param baselines the runs against the original code
     */
    @Autowired(required = false)
    public void setBugFixBaselines(BugFixBaselineService baselines) {
        this.bugFixBaselines = baselines;
    }

    /** Wires VPCR version pinning without changing other inline modalities.
     * @param content VPCR content service
     */
    @Autowired(required = false)
    public void setVpcrContent(ReviewChallengeService content) {
        this.vpcrContent = content;
    }

    /**
     * Wires the starter runs, which gate the attempts of a refactoring
     * challenge.
     * @param baselines the runs against the starter
     */
    @Autowired(required = false)
    public void setRefactoringBaselines(RefactoringBaselineService baselines) {
        this.refactoringBaselines = baselines;
    }

    /**
     * Wires the activation lifecycle projections without changing isolated unit tests.
     * @param activation the activation service
     */
    @Autowired(required = false)
    public void setActivationService(AttemptActivationService activation) {
        this.activationService = activation;
    }

    /**
     * Wires publication identity checks without making the legacy attempt module
     * depend on publication storage at construction time.
     * @param store immutable publication store
     */
    @Autowired(required = false)
    public void setPublications(PublicationStore store) {
        this.publications = store;
    }

    /**
     * Starts an attempt on behalf of a caller that waits for the workspace: the
     * default answer of {@code POST /attempts}.
     * @param request the data of the attempt to start
     * @param userId the caller id, kept for the controller contract
     * @return the attempt started, with its workspace ready
     * @see #start(AttemptCreateRequest, String, boolean)
     */
    public AttemptResponse start(AttemptCreateRequest request, String userId) {
        return start(request, userId, false);
    }

    /**
     * Starts an attempt. It inserts the row in PROVISIONING and queues the
     * background job that generates the student repository; everything that can
     * reject the request (cohort, challenge, identity, Git configuration,
     * certified template) runs on the request thread first. A caller that did not
     * ask to respond asynchronously then waits, without holding any transaction,
     * up to {@code app.attempts.provisioning.sync-wait} for the row to become
     * READY (answered with the real data) or FAILED (answered with the failure
     * the synchronous generation always produced for that cause); when the wait
     * runs out the answer is a retryable 503 and a later replay resumes the same
     * row. A caller that asked to respond asynchronously is answered at once with
     * the row as it is. A replay of an attempt that exists is idempotent: it is
     * answered like the first call, never provisions a second repository, and a
     * FAILED row is queued again. The owner is the student id of the request
     * payload, never the caller id.
     * @param request the data of the attempt to start
     * @param userId the caller id, kept for the controller contract
     * @param respondAsync whether the caller asked to be answered without waiting for the workspace
     * @return the attempt started
     */
    public AttemptResponse start(AttemptCreateRequest request, String userId, boolean respondAsync) {
        AttemptEntity existing = attemptRepository.findByIdWithChallenge(request.getAttemptId()).orElse(null);
        if (existing != null) {
            return replay(existing, request, respondAsync);
        }
        UUID fenceOrganization = fenceOrganization();
        rejectFencedIdentity(fenceOrganization, request.getAttemptId());
        String attemptCohortId = request.effectiveCohortId();
        if (attemptCohortId == null) {
            throw new InvalidAttemptCohortException();
        }
        PracticalChallengeEntity requested = challengeRepository.findByIdWithType(request.getPracticalChallengeId())
                .orElseThrow(() -> new PracticalChallengeNotFoundException(request.getPracticalChallengeId()));
        // The draw runs before any validation, so every check below applies to the variant it picks.
        ChallengePoolDrawService.Draw draw = pools.draw(requested, request.getStudentId());
        requirePublicationReference(draw.variant(), request);
        AttemptEntity created;
        try {
            created = createNewAttempt(request, attemptCohortId, draw, fenceOrganization);
        } catch (DataIntegrityViolationException duplicate) {
            // Two truly concurrent starts with the same id can both pass the
            // lookup and race the INSERT; the loser re-reads the winner and
            // answers it, so Motor sees success (spec B6) instead of a 500.
            AttemptEntity winner = attemptRepository.findByIdWithChallenge(request.getAttemptId()).orElse(null);
            if (winner == null) {
                throw duplicate;
            }
            return replay(winner, request, respondAsync);
        }
        return answer(created, respondAsync);
    }

    private UUID fenceOrganization() {
        return identityFence == null ? null : identityFence.callerOrganization().orElse(null);
    }

    private void rejectFencedIdentity(UUID organizationId, String attemptId) {
        if (identityFence == null || organizationId == null) {
            return;
        }
        identityFence.find(organizationId, attemptId)
                .filter(AttemptAbortFenceEntity::isAborted)
                .ifPresent(fence -> {
                    throw fencedAbort(attemptId, fence);
                });
    }

    private static AttemptTechnicallyAbortedException fencedAbort(String attemptId, AttemptAbortFenceEntity fence) {
        return new AttemptTechnicallyAbortedException(attemptId, fence.getReason(), fence.getAbortedAt(),
                AttemptEntity.CLEANUP_NOT_REQUIRED, null);
    }

    /**
     * Persists a new attempt under the shared identity fence. The fence row is
     * reserved in its own already-committed transaction, then locked together with
     * the attempt insert: an absent abort that won the fence makes this creation
     * fail before any row or job exists, and an abort that arrives later waits for
     * this insert and then aborts the authoritative row.
     * @param organizationId authenticated service organization, null for legacy callers
     * @param attemptId the attempt identity
     * @param persist the atomic attempt insert
     * @return the inserted attempt
     */
    private AttemptEntity persistWithFence(UUID organizationId, String attemptId, Supplier<AttemptEntity> persist) {
        if (identityFence == null || organizationId == null) {
            return persist.get();
        }
        identityFence.ensureFence(organizationId, attemptId, AttemptAbortFenceEntity.CREATING);
        return identityFence.inTransaction(() -> {
            AttemptAbortFenceEntity fence = identityFence.lock(organizationId, attemptId);
            if (fence != null && fence.isAborted()) {
                throw fencedAbort(attemptId, fence);
            }
            return persist.get();
        });
    }

    /**
     * A published challenge has immutable revisions. Require callers to echo the one they open the attempt on, so
     * an attempt cannot silently bind a different or moving publication. Any revision of the challenge is
     * accepted: the Motor may still hold the previous one while a newer revision is being frozen, and the attempt
     * is then built from the revision it named. Never-published and legacy challenges keep their old optional
     * contract.
     * @param challenge challenge selected by the request
     * @param request attempt request
     */
    private void requirePublicationReference(PracticalChallengeEntity challenge, AttemptCreateRequest request) {
        if (publications == null) {
            return;
        }
        boolean published = publications.findLatest(challenge.getId()).isPresent();
        UUID requested = request.effectivePublicationId();
        if (!published) {
            if (requested != null) {
                throw new RepositoryConflictException("The challenge has no published snapshot");
            }
            return;
        }
        if (publications.findByPublicationId(challenge.getId(), requested).isEmpty()) {
            throw new RepositoryConflictException("The publication_id does not match the challenge snapshot");
        }
    }

    /**
     * Creates the attempt when it does not exist yet: the inline row, or the
     * PROVISIONING row of a workspace attempt. The attempt is bound to the variant
     * the draw picked.
     * @param request the data of the attempt to start
     * @param attemptCohortId the resolved cohort of the attempt
     * @param draw the draw that picked the challenge being attempted
     * @param fenceOrganization authenticated service organization, null for legacy callers
     * @return the attempt inserted
     */
    private AttemptEntity createNewAttempt(AttemptCreateRequest request, String attemptCohortId,
            ChallengePoolDrawService.Draw draw, UUID fenceOrganization) {
        PracticalChallengeEntity challenge = draw.variant();
        // Once the challenge is resolved, its organization is authoritative: a legacy
        // create without an organization header must still see an existing fence.
        UUID authoritativeFenceOrganization = challenge.getOrganizationId() != null
                ? challenge.getOrganizationId() : fenceOrganization;
        rejectFencedIdentity(authoritativeFenceOrganization, request.getAttemptId());
        ChallengeType inlineType = InlineAttemptService.inlineTypeOf(challenge);
        SqlGitBinding gitAnswer = sqlGitBinding(challenge, inlineType);
        if (inlineType != null && gitAnswer == null) {
            return startInline(request, challenge, attemptCohortId, inlineType, draw,
                    authoritativeFenceOrganization);
        }
        // A published challenge is built from the revision the Motor named, so a professor editing it neither
        // reaches nor blocks the student; the current template only matters when it is that revision.
        AttemptTemplateBindingService.AttemptTemplateSource source =
                templateBindings.sourceFor(challenge, request.effectivePublicationId());
        boolean fromRevision = source.fromRevision(challenge);
        String templateSha = fromRevision ? source.mainSha() : challenge.getVersionCommitSha();
        String testsSha = fromRevision ? source.testsSha() : challenge.getTestsVersionCommitSha();
        if (bugFixBaselines != null) {
            bugFixBaselines.requireReadyFor(challenge, templateSha, testsSha);
        }
        if (refactoringBaselines != null) {
            refactoringBaselines.requireReadyFor(challenge, templateSha, testsSha);
        }
        // The course decides which provider the student must have a Git account
        // for, so its configuration is resolved before the identity is checked.
        GitCourseConfig courseConfig = resolveCourseConfig(attemptCohortId, challenge.getOrganizationId());
        StudentIdentity studentIdentity = studentIdentityProvider.studentIdentityFor(request.getStudentId(),
                        challenge.getOrganizationId())
                .requireConfiguredFor(courseConfig.providerType());
        if (!fromRevision) {
            // A save answers before its certification finishes: certify now instead of refusing the first attempt.
            templateBindings.ensureCertified(challenge);
        }
        ResolvedBaseTemplate baseTemplate = resolveBaseTemplate(challenge,
                fromRevision ? source.mainSha() : challenge.getSanitizedTemplateCommitSha());
        // The same fail-fast preflight the synchronous generation always had: an
        // uncertified template is rejected here, not left for the background job.
        templateBindings.prepare(challenge, baseTemplate, source);
        return startProvisioning(request, challenge, attemptCohortId, studentIdentity, draw, gitAnswer,
                authoritativeFenceOrganization);
    }

    /**
     * Tells whether a replayed challenge id names the challenge of an existing attempt:
     * either its variant row id or the Motor id that row shares with its pool.
     * @param existing the row of the attempt
     * @param requested the challenge id of the replayed request
     * @return {@code true} if the id names the attempt's variant row or its Motor challenge
     */
    private static boolean isSameChallenge(AttemptEntity existing, String requested) {
        return Objects.equals(existing.getPracticalChallenge().getId(), requested)
                || Objects.equals(existing.motorChallengeId(), requested);
    }

    // An SQL attempt whose answer lives in Git follows the workspace path, but with the key already pinned.
    private SqlGitBinding sqlGitBinding(PracticalChallengeEntity challenge, ChallengeType inlineType) {
        if (inlineType == null || sqlGitAttempts == null) {
            return null;
        }
        if (inlineType == ChallengeType.SQL_QUERY && sqlFeature != null) {
            sqlFeature.requireEnabled();
        }
        return sqlGitAttempts.bindingFor(challenge, inlineType).orElse(null);
    }

    /**
     * Answers a replay of an attempt that already exists. The replay must carry
     * the same student and challenge as the row, otherwise the id is taken and
     * the answer is the conflict of always. A FAILED row is queued again with a
     * fresh attempt budget, so a retry from the caller resumes the work.
     * @param existing the row of the attempt
     * @param request the replayed request
     * @param respondAsync whether the caller asked not to wait
     * @return the answer for the existing attempt
     * @throws RepositoryConflictException when the id belongs to another student or challenge
     */
    private AttemptResponse replay(AttemptEntity existing, AttemptCreateRequest request, boolean respondAsync) {
        if (!Objects.equals(existing.getStudentId(), request.getStudentId())
                || !isSameChallenge(existing, request.getPracticalChallengeId())) {
            throw new RepositoryConflictException("The attempt already exists");
        }
        if (existing.isTechnicallyAborted()) {
            throw new AttemptTechnicallyAbortedException(existing.getId(), existing.getTechnicalAbortReason(),
                    existing.getTechnicalAbortedAt(), existing.getCleanupState(), existing.getCleanupReason());
        }
        if (existing.getProvisioningStatus() == ProvisioningStatus.FAILED
                && attemptRepository.requeueFailed(existing.getId(), ProvisioningStatus.FAILED,
                        ProvisioningStatus.PROVISIONING, Instant.now()) == 1) {
            provisioningDispatcher.submit(existing.getId());
            return answer(attemptRepository.findByIdWithChallenge(existing.getId()).orElse(existing), respondAsync);
        }
        return answer(existing, respondAsync);
    }

    /**
     * Builds the answer of a start: at once for a READY row or a caller that
     * asked not to wait, otherwise after the bounded wait for the background job.
     * @param attempt the attempt row as it is now
     * @param respondAsync whether the caller asked not to wait
     * @return the attempt, with its workspace data once READY
     */
    private AttemptResponse answer(AttemptEntity attempt, boolean respondAsync) {
        if (respondAsync || attempt.isWorkspaceReady()) {
            return toResponse(attempt);
        }
        AttemptProvisioningWaiter.Outcome outcome = provisioningWaiter.await(attempt.getId());
        if (outcome.status() == ProvisioningStatus.READY) {
            // The row is not reloaded: with an open persistence context a reload could hand back the
            // instance read before the wait, so the READY outcome of the waiter is the source of truth.
            return toResponse(attempt, true);
        }
        if (outcome.status() == ProvisioningStatus.FAILED) {
            AttemptEntity latest = attemptRepository.findById(attempt.getId()).orElse(attempt);
            if (latest.isTechnicallyAborted()) {
                throw new AttemptTechnicallyAbortedException(latest.getId(), latest.getTechnicalAbortReason(),
                        latest.getTechnicalAbortedAt(), latest.getCleanupState(), latest.getCleanupReason());
            }
            throw StartFailures.of(outcome.errorCode(), outcome.fields());
        }
        throw new AttemptProvisioningPendingException(attempt.getId(), provisioningProperties.getRetryAfterSeconds());
    }

    /**
     * Inserts the row in PROVISIONING without a repository and hands the id to the
     * background job once the insert committed. The identity snapshot is captured
     * here because the background run must not call the Users service again.
     * @param request the data of the attempt to start
     * @param challenge the challenge being attempted
     * @param attemptCohortId the resolved cohort of the attempt
     * @param studentIdentity the identity captured for the attempt
     * @param draw the draw that picked the challenge, recorded on the attempt
     * @param gitAnswer the answer key to pin when the attempt is an SQL one answered in Git, otherwise null
     * @param fenceOrganization authenticated service organization, null for legacy callers
     * @return the attempt inserted, still PROVISIONING
     */
    private AttemptEntity startProvisioning(AttemptCreateRequest request, PracticalChallengeEntity challenge,
            String attemptCohortId, StudentIdentity studentIdentity, ChallengePoolDrawService.Draw draw,
            SqlGitBinding gitAnswer, UUID fenceOrganization) {
        Instant now = Instant.now();
        AttemptRepositoryName repositoryName = namingService.reserveAttemptName(request.getAttemptId(),
                challenge.getId(), request.getStudentId(), studentIdentity.recordNumber());
        AttemptEntity attempt = AttemptEntity.builder()
                .id(request.getAttemptId())
                .organizationId(challenge.getOrganizationId())
                .practicalChallenge(challenge)
                .socraticTutorMaxTokens(challenge.getSocraticTutorMaxTokens())
                .assistedMaxTokens(challenge.getAssistedMaxTokens())
                .agentMaxTokens(challenge.getAgentMaxTokens())
                .assistantMaxTurns(challenge.getAssistantMaxTurns())
                .statementAtStart(challenge.getStatement())
                .challengeShaAtStart(challenge.getVersionCommitSha())
                .answerSource(AttemptAnswerSource.GIT)
                .inlineGradingVersionId(gitAnswer == null ? null : gitAnswer.gradingVersionId())
                .authorLogin(studentIdentity.githubLogin())
                .authorEmail(studentIdentity.githubEmail())
                .studentLegajo(studentIdentity.recordNumber())
                .creationDatetime(now)
                .studentId(request.getStudentId())
                .courseCohortId(attemptCohortId)
                .requestedPublicationId(request.effectivePublicationId())
                .courseSectionId(request.getCourseSectionId())
                .requestedCourseId(request.getCourseId())
                .requestedTemplateCommitSha(request.getTemplateCommitSha())
                .deadline(request.getDeadline())
                .absoluteDeadline(request.getAbsoluteDeadline())
                .activationRequired(Boolean.TRUE.equals(request.getActivationRequired()))
                .llmAllowed(request.effectiveLlmAllowed())
                .aiPolicy(request.effectiveAiPolicy())
                .studentKeyMode(studentKeyModeOf(request, challenge.getOrganizationId(), attemptCohortId))
                .attemptMode(request.effectiveAttemptMode())
                .gradingMode(request.effectiveGradingMode())
                .provisioningStatus(ProvisioningStatus.PROVISIONING)
                .provisioningUpdatedAt(now)
                .drawnFromChallengeId(drawnFrom(draw))
                .drawnAt(draw.poolRevision() == null ? null : now)
                .poolRevision(draw.poolRevision())
                .build();
        attempt.recordRepositoryName(repositoryName.name(), repositoryName.ordinal());
        return timings.phase(ProvisioningTimings.FLOW_ATTEMPT_START, "save_provisioning", request.getAttemptId(),
                () -> persistWithFence(fenceOrganization, request.getAttemptId(), () -> {
                    AttemptEntity saved = persistAttempt(attempt, request);
                    provisioningDispatcher.submitAfterCommit(request.getAttemptId());
                    return saved;
                }));
    }

    /**
     * Wires the grading versions of inline attempts. Optional so isolated
     * unit tests can build this service without the inline module.
     * @param versionService the grading version service
     */
    @Autowired(required = false)
    public void setInlineGradingVersions(InlineGradingVersionService versionService) {
        this.inlineVersions = versionService;
    }

    /**
     * Wires the query of the course student-key mode. Optional so isolated unit tests and deployments without the
     * assistant client leave applicable attempts unresolved.
     * @param source the query
     */
    @Autowired(required = false)
    public void setStudentKeyModes(StudentKeyModeSource source) {
        this.studentKeyModes = source;
    }

    /**
     * Captures the course key mode for eligible practice attempts; lookup failures remain unresolved.
     * @param request attempt request
     * @param organizationId attempt organization
     * @param cohortId attempt cohort
     * @return the mode to capture
     */
    private String studentKeyModeOf(AttemptCreateRequest request, UUID organizationId, String cohortId) {
        if (request.getAttemptMode() == null || request.getAttemptMode().isBlank()) {
            return StudentKeyMode.SYSTEM_ONLY.name();
        }
        AiPolicy policy = AiPolicy.parse(request.effectiveAiPolicy()).orElse(AiPolicy.NONE);
        if (!StudentKeyMode.applies(AttemptMode.of(request.effectiveAttemptMode()), policy)) {
            return StudentKeyMode.SYSTEM_ONLY.name();
        }
        if (studentKeyModes == null) {
            return StudentKeyMode.UNRESOLVED.name();
        }
        try {
            StudentKeyMode mode = studentKeyModes.practiceMode(organizationId, cohortId);
            return (mode == null ? StudentKeyMode.UNRESOLVED : mode).name();
        } catch (RuntimeException failure) {
            return StudentKeyMode.UNRESOLVED.name();
        }
    }

    /**
     * Wires the switch of the SQL challenges, which are not opened while it is off. Optional so
     * isolated unit tests can build this service without the SQL module.
     * @param feature the switch
     */
    @Autowired(required = false)
    public void setSqlFeature(SqlFeature feature) {
        this.sqlFeature = feature;
    }

    /**
     * Wires the decision of where an SQL answer lives. Optional so isolated unit tests can build this service
     * without the SQL module.
     * @param planner the planner
     */
    @Autowired(required = false)
    public void setSqlGitAttempts(SqlGitAttemptPlanner planner) {
        this.sqlGitAttempts = planner;
    }

    /**
     * Starts an inline attempt, solved in the browser. When the Motor opts into the
     * activation lifecycle (its asynchronous opening), the attempt keeps that choice and
     * the absolute deadline, like a workspace attempt: the Motor then activates it with the
     * academic start and deadline, without a desktop, and the attempt cannot be read or
     * changed before. Without the opt-in the attempt keeps the deadline of the request and
     * is open at once, as before.
     * @param request the data of the attempt to start
     * @param challenge the challenge being attempted
     * @param cohortId the cohort of the attempt
     * @param type the inline type of the challenge
     * @param draw the draw that picked the challenge, recorded on the attempt
     * @param fenceOrganization authenticated service organization, null for legacy callers
     * @return the attempt started
     */
    private AttemptEntity startInline(AttemptCreateRequest request, PracticalChallengeEntity challenge,
            String cohortId, ChallengeType type, ChallengePoolDrawService.Draw draw, UUID fenceOrganization) {
        if (type == ChallengeType.VIRTUAL_PEER_CODE_REVIEW) {
            if (vpcrContent == null) {
                throw new IllegalStateException("VPCR content is not available");
            }
            UUID versionId = vpcrContent.resolveReadyVersionForAttempt(challenge.getId());
            Instant now = Instant.now();
            AttemptEntity attempt = AttemptEntity.builder()
                    .id(request.getAttemptId())
                    .practicalChallenge(challenge)
                    .socraticTutorMaxTokens(challenge.getSocraticTutorMaxTokens())
                    .assistedMaxTokens(challenge.getAssistedMaxTokens())
                    .agentMaxTokens(challenge.getAgentMaxTokens())
                    .assistantMaxTurns(challenge.getAssistantMaxTurns())
                    .organizationId(challenge.getOrganizationId())
                    .vpcrContentVersionId(versionId)
                    .creationDatetime(now)
                    .studentId(request.getStudentId())
                    .courseCohortId(cohortId)
                    .courseSectionId(request.getCourseSectionId())
                    .requestedCourseId(request.getCourseId())
                    .requestedTemplateCommitSha(request.getTemplateCommitSha())
                    .deadline(request.getDeadline())
                    .absoluteDeadline(request.getAbsoluteDeadline())
                    .activationRequired(Boolean.TRUE.equals(request.getActivationRequired()))
                    .llmAllowed(request.effectiveLlmAllowed())
                .aiPolicy(request.effectiveAiPolicy())
                .studentKeyMode(studentKeyModeOf(request, challenge.getOrganizationId(), cohortId))
                .attemptMode(request.effectiveAttemptMode())
                    .gradingMode(request.effectiveGradingMode())
                    .drawnFromChallengeId(drawnFrom(draw))
                    .drawnAt(draw.poolRevision() == null ? null : now)
                    .poolRevision(draw.poolRevision())
                    .build();
            if (request.getAiRoles() == null) {
                return persistWithFence(fenceOrganization, request.getAttemptId(),
                        () -> attemptRepository.saveAndFlush(attempt));
            }
            return persistWithFence(fenceOrganization, request.getAttemptId(),
                    () -> llmGradingVersions.persistNewInlineAttempt(attempt, request.getAiRoles()));
        }
        // No student repository is provisioned: the grading version of the
        // challenge is pinned and the answer is stored in the attempt row.
        if (inlineVersions == null) {
            throw new IllegalStateException("Inline attempts are not available");
        }
        if (sqlFeature != null && (type == ChallengeType.SQL_QUERY
                || ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage.ofChallenge(challenge)
                        == ProgrammingLanguage.SQL)) {
            sqlFeature.requireEnabled();
        }
        InlineGradingVersionEntity version = inlineVersions.resolve(challenge, type);
        Instant now = Instant.now();
        AttemptEntity attempt = AttemptEntity.builder()
                .id(request.getAttemptId())
                .organizationId(challenge.getOrganizationId())
                .practicalChallenge(challenge)
                .socraticTutorMaxTokens(challenge.getSocraticTutorMaxTokens())
                .assistedMaxTokens(challenge.getAssistedMaxTokens())
                .agentMaxTokens(challenge.getAgentMaxTokens())
                .assistantMaxTurns(challenge.getAssistantMaxTurns())
                .statementAtStart(challenge.getStatement())
                .challengeShaAtStart(challenge.getVersionCommitSha())
                .inlineGradingVersionId(version.getId())
                .creationDatetime(now)
                .answerSource(AttemptAnswerSource.INLINE)
                .studentId(request.getStudentId())
                .courseCohortId(cohortId)
                .courseSectionId(request.getCourseSectionId())
                .requestedCourseId(request.getCourseId())
                .requestedTemplateCommitSha(request.getTemplateCommitSha())
                .deadline(request.getDeadline())
                .absoluteDeadline(request.getAbsoluteDeadline())
                .activationRequired(Boolean.TRUE.equals(request.getActivationRequired()))
                .llmAllowed(request.effectiveLlmAllowed())
                .aiPolicy(request.effectiveAiPolicy())
                .studentKeyMode(studentKeyModeOf(request, challenge.getOrganizationId(), cohortId))
                .attemptMode(request.effectiveAttemptMode())
                .gradingMode(request.effectiveGradingMode())
                .drawnFromChallengeId(drawnFrom(draw))
                .drawnAt(draw.poolRevision() == null ? null : now)
                .poolRevision(draw.poolRevision())
                .build();
        if (request.getAiRoles() == null) {
            return persistWithFence(fenceOrganization, request.getAttemptId(),
                    () -> attemptRepository.saveAndFlush(attempt));
        }
        return persistWithFence(fenceOrganization, request.getAttemptId(),
                () -> llmGradingVersions.persistNewInlineAttempt(attempt, request.getAiRoles()));
    }

    /**
     * Persists a repository attempt while preserving the legacy service call for requests without an override.
     * @param attempt new repository attempt
     * @param request attempt request whose optional roles are applied
     * @return persisted attempt with its immutable evaluator
     */
    private AttemptEntity persistAttempt(AttemptEntity attempt, AttemptCreateRequest request) {
        if (request.getAiRoles() == null) {
            return llmGradingVersions.persistNewAttempt(attempt);
        }
        return llmGradingVersions.persistNewAttempt(attempt, request.getAiRoles());
    }

    /**
     * Returns the Motor challenge id an attempt was drawn from, when a draw was recorded.
     * @param draw the draw of the attempt
     * @return the requested Motor id, or null when no draw was recorded
     */
    private static String drawnFrom(ChallengePoolDrawService.Draw draw) {
        return draw.poolRevision() == null ? null : draw.motorChallengeId();
    }

    /**
     * Lists the attempts, degrading rows without Engine data with a
     * fallback value instead of discarding them.
     * @param userId if not {@code null}, filters by this student
     * @return the attempts, from the most recent to the oldest
     */
    public List<AttemptResponse> findAll(String userId) {
        return findAll(userId, userId != null, false);
    }

    /**
     * Lists attempts in the caller's organization and teaching scope when enforcement is active.
     * Membership is checked once per candidate cohort, outside the attempt-read transaction.
     * @param userId the caller identifier
     * @param student whether the caller is student-only
     * @param serviceCaller whether the caller is a trusted service
     * @return attempts visible to the caller
     */
    public List<AttemptResponse> findAll(String userId, boolean student, boolean serviceCaller) {
        var organizationId = organizationAccess != null && organizationAccess.isMultiOrgMode() && !serviceCaller
                ? organizationAccess.currentPersonOrganization() : null;
        List<String> cohorts = organizationId != null && !student
                ? attemptRepository.findDistinctCohortsByOrganizationId(organizationId).stream()
                        .filter(cohort -> accessPolicy.isAssignedTeacher(userId, cohort)).toList()
                : null;
        TransactionTemplate reads = new TransactionTemplate(transactionTemplate.getTransactionManager(), transactionTemplate);
        reads.setReadOnly(true);
        return reads.execute(status -> {
            List<AttemptEntity> attempts = listedAttempts(userId, student, organizationId, cohorts);
            Map<String, StubEngineChallengeEntity> engineDataById = engineStubResolver.resolveBatch(
                    attempts.stream().map(AttemptEntity::motorChallengeId).toList());
            return attempts.stream().map(attempt -> toResponse(attempt, engineDataById)).toList();
        });
    }

    private List<AttemptEntity> listedAttempts(String userId, boolean student, UUID organizationId, List<String> cohorts) {
        if (organizationId == null) {
            return student ? attemptRepository.findAllByStudentIdOrderByCreationDatetimeDesc(userId)
                    : attemptRepository.findAllByOrderByCreationDatetimeDesc();
        }
        if (student) {
            return attemptRepository.findAllByStudentIdAndOrganizationIdOrderByCreationDatetimeDesc(userId, organizationId);
        }
        return cohorts.isEmpty() ? List.of() : attemptRepository.findTeacherAttempts(organizationId, cohorts);
    }

    /**
     * Finds the detail of an attempt, once the caller is authorized to read it.
     * The policy is the one the rest of the module applies, kept in
     * {@link AttemptReadAccessPolicy}: a student reads only their own attempt, a
     * professor only an attempt of a course they teach, and a service caller any.
     * A student who asks for a foreign attempt is told access denied, the answer
     * the issue asks for on this endpoint.
     *
     * <p>The load runs in its own transaction and the authorization happens after
     * it closes. Confirming a professor's teaching assignment calls the course
     * source over HTTP, and holding a database connection across that call would
     * pin a pooled connection for the length of a network round trip. The attempt
     * is loaded with its challenge joined, so mapping it needs no open session.
     * @param attemptId the attempt id
     * @param callerId the caller id; only a caller who may edit the challenge gets the content references
     * @param student whether the caller is limited to their own attempts
     * @param serviceCaller whether the caller is another microservice, never ownership-restricted
     * @return the detail of the attempt
     * @throws AttemptNotFoundException if no attempt exists with that id
     * @throws ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException
     *         if the attempt is not the student's, or if a professor is not an assigned teacher of
     *         the attempt's course
     */
    public AttemptDetailResponse findById(String attemptId, String callerId, boolean student, boolean serviceCaller) {
        AttemptEntity attempt = transactionTemplate.execute(status -> attemptRepository
                .findByIdWithChallenge(attemptId)
                .orElseThrow(() -> organizationAccess != null && organizationAccess.isMultiOrgMode()
                        ? new ResourceNotFoundException() : new AttemptNotFoundException(attemptId)));
        accessPolicy.authorize(attempt, callerId, student, serviceCaller,
                AttemptReadAccessPolicy.NonOwnerAnswer.ACCESS_DENIED);
        return toDetailResponse(attempt, callerId, student);
    }

    /**
     * Backup existence check for Motor: whether an attempt has been
     * finalized (submitted), mirroring {@link WorkspaceService#contentExists}
     * for the {@code AttemptFinalized} event. A pure database read: the
     * frozen submission marker already recorded on the attempt row is the
     * only source of truth, so no external Git or sandbox call is needed.
     * @param attemptId the attempt id
     * @return the attempt id, whether it is finalized and its submission instant
     * @throws AttemptNotFoundException if no attempt exists with that id
     */
    @Transactional(readOnly = true)
    public AttemptFinalizedResponse finalized(String attemptId) {
        AttemptEntity attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        // A CLOSE attempt frozen without a delivery is not a delivery: Motor's own expiration sweep closes it.
        if (attempt.isClosedWithoutDeliveryByPolicy()) {
            return new AttemptFinalizedResponse(attempt.getId(), false, null);
        }
        return new AttemptFinalizedResponse(attempt.getId(),
                attempt.getStatus() != AttemptStatus.IN_PROGRESS,
                attempt.getSubmissionDatetime());
    }

    private GitCourseConfig resolveCourseConfig(String attemptCohortId, UUID organizationId) {
        if (attemptCohortId == null || attemptCohortId.isBlank()) {
            throw new WorkspaceNotConfiguredException(
                    "The attempt has no authorized course cohort for its Git workspace");
        }
        return courseGitConfigPort.findByCohortId(attemptCohortId, organizationId)
                .orElseThrow(() -> new WorkspaceNotConfiguredException(
                        "The Git workspace of attempt cohort " + attemptCohortId + " is not configured"));
    }

    /**
     * Resolves the template the student repository is generated from. The
     * student must receive what the professor authored and the provider
     * certified, so the source is the template stored on the challenge row (its
     * repository URL and certified sanitized commit), never the challenge type
     * nor an uncertified version. The template columns of the challenge type
     * are the seam that decides only which base scaffolding the challenge
     * template of that (type, language) pair is generated from when the
     * challenge is created.
     * @param challenge the challenge being attempted
     * @param templateSha the certified commit the student repository is generated from
     * @return the resolved template to generate the student repository from
     */
    private ResolvedBaseTemplate resolveBaseTemplate(PracticalChallengeEntity challenge, String templateSha) {
        return baseTemplateResolver.resolve(
                challenge.getRepositoryUrl(),
                templateSha,
                gitProperties.getGithub().getBaseTemplateRepository(),
                gitProperties.getGithub().getBaseTemplateCommitSha(),
                ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage.ofChallenge(challenge));
    }

    private AttemptDetailResponse toDetailResponse(AttemptEntity attempt, String callerId, boolean student) {
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        boolean showReferences = !student && challengeAccess.canEdit(challenge, callerId);
        String challengeId = attempt.motorChallengeId();
        String title = engineStubResolver.resolveOrThrow(challengeId).getTitle();

        // A reviewer reads what the student was given; the student keeps the live text they work from.
        String statement = !student && attempt.getStatementAtStart() != null
                ? attempt.getStatementAtStart() : challenge.getStatement();
        return new AttemptDetailResponse(
                attempt.getId(),
                challengeId,
                title,
                statement,
                showReferences ? templateBindings.templateRepository(attempt) : null,
                showReferences ? templateBindings.templateVersion(attempt) : null,
                attempt.getSubmissionDatetime() == null ? STATUS_STARTED : STATUS_SUBMITTED,
                attempt.getCreationDatetime(),
                challenge.getId(),
                attempt.getStatementAtStart() != null,
                attempt.getChallengeShaAtStart(),
                MandatoryConditionView.of(challenge, templateBindings.typeRuleVersion(attempt)),
                resolutionModeOf(attempt),
                challenge.getChallengeType() != null
                        ? PracticalChallengeCatalog.typeOfId(challenge.getChallengeType().getId()).orElse(null)
                        : null
        );
    }

    /**
     * How the attempt is solved: only an attempt whose answer lives in its own row is edited in the browser; a
     * workspace attempt and an SQL one whose answer is a repository file open the desktop app. The answer source
     * decides, because an SQL challenge keeps its inline type even when its answer travels as a file.
     * @param attempt the attempt row
     * @return the mode the client opens
     */
    private static ResolutionMode resolutionModeOf(AttemptEntity attempt) {
        if (attempt.getPracticalChallenge() != null
                && attempt.getPracticalChallenge().getChallengeType() != null
                && attempt.getPracticalChallenge().getChallengeType().getId() != null
                && PracticalChallengeCatalog.typeOfId(
                        attempt.getPracticalChallenge().getChallengeType().getId())
                        .filter(type -> type == ChallengeType.VIRTUAL_PEER_CODE_REVIEW)
                        .isPresent()) {
            return ResolutionMode.INLINE;
        }
        return attempt.answersInDatabase() ? ResolutionMode.INLINE : ResolutionMode.WORKSPACE;
    }

    private AttemptResponse toResponse(AttemptEntity attempt) {
        return toResponse(attempt, attempt.isWorkspaceReady());
    }

    private AttemptResponse toResponse(AttemptEntity attempt, boolean workspaceReady) {
        String challengeId = attempt.motorChallengeId();
        String title = engineStubResolver.resolveOrThrow(challengeId).getTitle();
        return toResponse(attempt, challengeId, title, workspaceReady);
    }

    private AttemptResponse toResponse(AttemptEntity attempt, Map<String, StubEngineChallengeEntity> engineDataById) {
        String challengeId = attempt.motorChallengeId();
        String title = engineStubResolver.resolveFromBatchOrFallback(engineDataById, challengeId).getTitle();
        return toResponse(attempt, challengeId, title, attempt.isWorkspaceReady());
    }

    private AttemptResponse toResponse(AttemptEntity attempt, String challengeId, String title,
            boolean workspaceReady) {
        return new AttemptResponse(
                attempt.getId(),
                challengeId,
                title,
                attempt.getCreationDatetime(),
                attempt.getSubmissionDatetime() == null ? STATUS_STARTED : STATUS_SUBMITTED,
                workspaceReady ? templateBindings.templateVersion(attempt) : null,
                attempt.getRequestedCourseId(),
                attempt.getRequestedTemplateCommitSha(),
                attempt.getPracticalChallenge().getId()
        );
    }

    /**
     * Backup existence/idempotency check for Motor: confirms an attempt and
     * carries the references needed to detect drift between what Motor requested
     * and what this service actually resolved. The row reports its real
     * provisioning phase: {@code workspace_ready} is exactly {@code status == READY}
     * (a row that predates the phase is READY) and {@code repository_url} is null
     * until READY.
     * A pure database read.
     * @param attemptId the attempt id
     * @return the provisioning status of the attempt
     * @throws AttemptNotFoundException if no attempt exists with that id
     */
    @Transactional(readOnly = true)
    public AttemptProvisioningStatusResponse provisioningStatus(String attemptId) {
        AttemptEntity attempt = attemptRepository.findById(attemptId)
                .orElseThrow(() -> new AttemptNotFoundException(attemptId));
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        boolean ready = attempt.isWorkspaceReady();
        ProvisioningStatus status = attempt.getProvisioningStatus() == null
                ? ProvisioningStatus.READY : attempt.getProvisioningStatus();
        AttemptProvisioningStatusResponse.AttemptProvisioningStatusResponseBuilder response =
                AttemptProvisioningStatusResponse.builder()
                        .attemptId(attempt.getId())
                        .studentId(attempt.getStudentId())
                        .courseId(challenge.getCourseId() == null ? attempt.getRequestedCourseId()
                                : challenge.getCourseId())
                        .repositoryUrl(ready ? attempt.getRepositoryUrl() : null)
                        .versionCommitSha(ready ? templateBindings.templateVersion(attempt) : null)
                        .requestedCourseId(attempt.getRequestedCourseId())
                        .requestedTemplateCommitSha(attempt.getRequestedTemplateCommitSha())
                        .workspaceReady(ready)
                        .status(status)
                        .failureCode(status == ProvisioningStatus.FAILED ? attempt.getProvisioningErrorCode() : null)
                        .activationRequired(attempt.requiresActivation())
                        .activationState(activationService == null
                                ? (attempt.isActivated() ? "ACTIVE" : "NOT_REQUIRED")
                                : activationService.activationState(attempt))
                        .activatedAt(attempt.getActivatedAt())
                        .activationKey(attempt.getActivationKey())
                        .activationStartedAt(attempt.getActivationStartedAt())
                        .activationDeadline(attempt.getActivationDeadline())
                        .absoluteDeadlineAt(attempt.getAbsoluteDeadline())
                        .technicalAbortedAt(attempt.getTechnicalAbortedAt())
                        .technicalAbortReason(attempt.getTechnicalAbortReason())
                        .cleanupState(attempt.getCleanupState())
                        .cleanupReason(attempt.getCleanupReason());
        if (activationService != null) {
            AttemptConnectionState connection = activationService.connectionOf(attempt.getId());
            response.activationSupported(true)
                    .desktopRequired(activationService.desktopRequired(attempt))
                    // The Motor activates on this flag: with the readiness signal required it waits for a
                    // desktop that is connected and finished preparing. Liveness is still desktop_last_signal_at.
                    .desktopConnected(activationService.desktopActivatable(connection))
                    .desktopSessionId(connection.sessionId())
                    .desktopLastSignalAt(connection.lastSignalAt())
                    .heartbeatIntervalSec(connection.heartbeatIntervalSec())
                    .workspaceReadyAt(activationService.workspaceReadyAt(attempt))
                    .preparationDeadlineAt(activationService.preparationDeadlineAt(attempt))
                    .technicalDeadlineAt(activationService.technicalDeadlineAt(attempt))
                    .dataPlaneAllowed(activationService.dataPlaneAllowed(attempt,
                            attempt.getSubmissionDatetime() != null));
        } else {
            response.desktopRequired(false).desktopConnected(false);
        }
        return response.build();
    }
}
