package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentVisibleTests;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.GradingSuiteMappingException;
import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixPreviewSaveGuard;
import ar.edu.utn.frc.tup.p4.bugfix.application.BugFixGrading;
import ar.edu.utn.frc.tup.p4.refactoring.domain.RefactoringSourceSet;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher;
import ar.edu.utn.frc.tup.p4.events.kafka.PracticalContentPersistedPayload;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.AttemptOwnership;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigResolver;
import ar.edu.utn.frc.tup.p4.workspace.application.port.ProfessorIdentityProvider;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRef;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefChange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefChangeKind;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefReader;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateVersionSource;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateOperationResult;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCompletion;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteIntent;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteLease;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.AttemptRepositoryName;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitSummary;
import ar.edu.utn.frc.tup.p4.workspace.domain.ChallengeContentStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateWorkspaceCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.PreparedCommit;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.domain.ProfessorIdentity;
import ar.edu.utn.frc.tup.p4.workspace.domain.ResolvedGitRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceGitStatus;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.VerifiedTemplateSnapshot;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.CourseAccessDeniedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.IncompleteChallengeContentException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidCommitMessageException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.MisplacedTestSourceException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.TemplateCommitIncompleteException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProblem;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;
import ar.edu.utn.frc.tup.p4.workspace.observability.ProvisioningTimings;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.AttemptProvisioningGuard;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.ChallengeProvisioningGuard;
import ar.edu.utn.frc.tup.p4.workspace.provisioning.GeneratedRepositoryGitignore;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ar.edu.utn.frc.tup.p4.inline.application.InlineKeyReadiness;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKeyParser;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Use cases of the Git workspace: provisioning the student repository,
 * committing manual saves, freezing a submission and hydrating the editor.
 * Student code travels through this service and is never persisted here: the
 * only thing written to the database is the commit reference of the attempt.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class WorkspaceService {

    /**
     * Service logger. It records the provider-reaching use cases only: the
     * resource id, the provider type, the outcome and the duration. It never
     * records the student code, a token, a JWT or a private key.
     */
    private static final Logger LOG = LoggerFactory.getLogger(WorkspaceService.class);

    /**
     * Shape of the commit sha an attempt is frozen with: a full 40-digit hex id.
     */
    private static final Pattern FROZEN_SHA = Pattern.compile("[0-9a-fA-F]{40}");

    /**
     * Nanoseconds in one millisecond, used by the duration measurements.
     */
    private static final int NANOS_PER_MILLISECOND = 1_000_000;

    /**
     * Commit message prefix of a manual save. The attempt id is appended so
     * the message identifies the attempt it belongs to.
     */
    private static final String SAVE_MESSAGE_PREFIX = "Save attempt ";

    /** Missing piece reported to the platform while the template repository is still being created. */
    private static final String TEMPLATE_REPOSITORY_NOT_READY = "template-repository";

    /**
     * Commit message prefix of a submission. The attempt id is appended so
     * the message identifies the attempt it belongs to.
     */
    private static final String SUBMIT_MESSAGE_PREFIX = "Submit attempt ";

    /**
     * Prefix of every attempt-conflict message this service throws. The
     * attempt id and the specific reason are appended by each call site.
     */
    private static final String ATTEMPT_PREFIX = "The attempt ";

    /**
     * Branch that receives the professor template commits. The challenge row
     * does not persist the default branch of its template repository yet.
     */
    public static final String MAIN_BRANCH = "main";

    /** Canonical branch containing private challenge tests; never a student source. */
    public static final String TESTS_BRANCH = "tests";

    /** Prefix of the trusted ownership marker that names the attempt. */
    private static final String ATTEMPT_MARKER_PREFIX = "practical-attempt:";

    /** Default branch used for public template content. */
    private static final String TEMPLATE_BRANCH = MAIN_BRANCH;

    /** Branch containing only the challenge's hidden evaluation test sources. */
    private static final String HIDDEN_TESTS_BRANCH = TESTS_BRANCH;

    /** Provider operation name for template file reads. */
    private static final String TEMPLATE_FILES_OPERATION = "getTemplateFiles";

    /** Provider operation and timing phase name of a repository provisioning. */
    private static final String PROVISION_OPERATION = "provision";

    /** Prefix of full branch reference names. */
    private static final String HEADS_PREFIX = "refs/heads/";

    /** Full ref name of the public template branch. */
    private static final String MAIN_REF = HEADS_PREFIX + MAIN_BRANCH;

    /** Full ref name of the hidden tests branch. */
    private static final String TESTS_REF = HEADS_PREFIX + TESTS_BRANCH;

    /** Former singular branch name read only to migrate existing templates. */
    private static final String LEGACY_HIDDEN_TESTS_BRANCH = "test";

    /** Root wrapper containing hidden tests on their branch. */
    private static final String TESTS_BRANCH_WRAPPER = "tests/";

    /** Former editor subtree used by existing template repositories. */
    private static final String LEGACY_EDITOR_ROOT = "template";

    /** Path marker for legacy private test files. */
    private static final String LEGACY_PRIVATE_TESTS_SEGMENT = "/private/";

    /** Full ref name of the historical singular private tests branch. */
    private static final String LEGACY_HIDDEN_TESTS_REF = HEADS_PREFIX + LEGACY_HIDDEN_TESTS_BRANCH;

    /**
     * Grading configuration file name, protected at the repository root and
     * carried by the tests branch wrapper and the legacy tests tree.
     */
    private static final String GRADING_FILE_NAME = "grading.yml";

    /**
     * Commit message prefix of a statement edit. The challenge id is appended
     * so the message identifies the challenge it belongs to.
     */
    private static final String STATEMENT_MESSAGE_PREFIX = "Update statement of challenge ";

    /**
     * Commit history size returned when the caller does not ask for one.
     */
    private static final int DEFAULT_VERSIONS_LIMIT = 20;

    /**
     * Largest commit history size a caller may ask for.
     */
    private static final int MAX_VERSIONS_LIMIT = 100;

    /** GitHub repository name limit. */
    private static final int REPOSITORY_NAME_MAX_LENGTH = 100;

    /**
     * Resolves the provider adapter for the course provider type.
     */
    private final GitProviderFactory providerFactory;

    /**
     * Resolves the per-course Git configuration.
     */
    private final CourseGitConfigPort courseGitConfigPort;

    /**
     * Resolves the institutional template Git configuration owned by Backoffice.
     * It is wired optionally so unit-built instances keep compiling; the
     * template flows fail closed when it is missing.
     */
    private OrganizationGitRepositoryConfigPort organizationGitRepositoryConfigPort;

    /**
     * Serializes the writes of one attempt.
     */
    private final WorkspaceAttemptGuard attemptGuard;

    /**
     * Module properties that carry the editor root and the author domain.
     */
    private final WorkspaceGitProperties properties;

    /**
     * Retry policy applied to the provider calls.
     */
    private final WorkspaceRetryPolicy retryPolicy;

    /**
     * Attempt repository, used to read and persist the commit references.
     */
    private final AttemptJpaRepository attemptRepository;

    /**
     * Practical challenge repository, used by the professor authoring use cases.
     */
    private final PracticalChallengeJpaRepository challengeRepository;

    /**
     * Publishes the {@code PracticalContentPersisted} event the first time a
     * challenge's authoring content becomes complete.
     */
    private final EventPublisher eventPublisher;

    /**
     * Runs a short, isolated transaction from within a method that is not
     * itself {@code @Transactional}. {@link #recordNewHeadOrConflict} calls
     * it instead of being annotated directly: it is a private method invoked
     * through {@code this} from {@link #sync}, and Spring's transactional
     * proxy never intercepts a self-invocation, so {@code @Transactional} on
     * a private method silently does nothing (see the design rationale on
     * that method for why a separate collaborator bean is not used instead).
     */
    private final TransactionTemplate transactionTemplate;

    /**
     * Course access of the professor-facing pre-flight read: the course (which
     * is the cohort) is confirmed with the caller's teaching assignment.
     */
    private final TeachingCourseAccessPolicy teachingAccess;

    /** Organization ownership for user-facing workspace operations. */
    private OrganizationAccess organizationAccess;

    /**
     * The single access rule of a practical challenge: a challenge with a cohort
     * is seen and edited by its teachers, one without a cohort by its creator.
     */
    private final ChallengeAccessPolicy challengeAccess;

    /**
     * Toolchains of the supported languages, which declare the slots an
     * authored project of each language must fill.
     */
    private final ToolchainRegistry toolchains;

    /** Exclusive template write guard shared with the teacher Git proxy. */
    private final TemplateWriteCoordinator writeCoordinator;

    /** Authoritative full branch map of a challenge template. */
    private final TemplateRefReader refReader;

    /** Requires a valid preview before saving or publishing bug-fixing content. */
    private final BugFixPreviewSaveGuard bugFixPreviewSaveGuard;

    /** Resolves the fresh professor Git author identity of an authoring save. */
    private final ProfessorIdentityProvider professorIdentityProvider;

    /**
     * Checks of an answer key that need more than reading it, such as running the reference of an
     * SQL exercise. Empty when no module adds one.
     */
    @Autowired(required = false)
    private List<InlineKeyReadiness> keyReadiness = List.of();

    /** Static validation that may veto a certification; absent when the module is not wired. */
    private ObjectProvider<TemplateCertificationGate> certificationGate;

    /**
     * Timing of the provisioning phases. Log-only until Spring wires the
     * metrics-aware instance.
     */
    private ProvisioningTimings timings = ProvisioningTimings.logOnly();

    /**
     * Refuses the operations that need the template repository of a challenge
     * that does not have one yet. The default instance refuses with the default
     * {@code Retry-After} hint until Spring wires the configured one.
     */
    private ChallengeProvisioningGuard provisioningGuard = ChallengeProvisioningGuard.withDefaultHint();

    /**
     * Refuses the operations that need the student workspace of an attempt that
     * does not have one yet (its background provisioning is running or failed).
     */
    private AttemptProvisioningGuard attemptProvisioningGuard = new AttemptProvisioningGuard();

    /** Publishes template updates after their version has been recorded. */
    private ApplicationEventPublisher applicationEvents;

    /**
     * The grading contract the Sandbox enforces, checked on every save and on the publication readiness. Spring
     * always wires it; only a unit-built instance runs without it.
     */
    private GradingContractService gradingContract;

    /**
     * Wires the grading contract checks.
     * @param contract the grading contract service
     */
    @Autowired(required = false)
    public void setGradingContract(GradingContractService contract) {
        this.gradingContract = contract;
    }

    /**
     * Wires the static validation that may veto a template certification. The reference is lazy because the
     * validation module reads through this service.
     * @param gate the lazy reference to the validation gate
     */
    @Autowired(required = false)
    public void setCertificationGate(ObjectProvider<TemplateCertificationGate> gate) {
        this.certificationGate = gate;
    }

    /**
     * Wires organization checks for user-facing workspace operations.
     * @param access organization ownership policy
     */
    @Autowired(required = false)
    public void setOrganizationAccess(OrganizationAccess access) {
        this.organizationAccess = access;
    }

    /**
     * Wires the timings that also feed the meter registry.
     * @param provisioningTimings the timings of the provisioning flows
     */
    @Autowired(required = false)
    public void setProvisioningTimings(ProvisioningTimings provisioningTimings) {
        this.timings = provisioningTimings;
    }

    /**
     * Wires the guard configured by Spring, whose {@code Retry-After} hint is
     * configurable; unit-built instances keep the permissive default.
     * @param guard the guard of the challenge provisioning state
     */
    @Autowired(required = false)
    public void setProvisioningGuard(ChallengeProvisioningGuard guard) {
        this.provisioningGuard = guard;
    }

    /**
     * Wires the attempt workspace guard configured by Spring; unit-built
     * instances keep the default one, which behaves identically.
     * @param guard the guard of the attempt provisioning state
     */
    @Autowired(required = false)
    public void setAttemptProvisioningGuard(AttemptProvisioningGuard guard) {
        this.attemptProvisioningGuard = guard;
    }

    /**
     * Wires the publisher of template changes.
     * @param publisher Spring application event publisher
     */
    @Autowired(required = false)
    public void setApplicationEvents(ApplicationEventPublisher publisher) {
        this.applicationEvents = publisher;
    }

    /**
     * Wires the Backoffice institutional template configuration source.
     * @param port the institutional template Git configuration port
     */
    @Autowired(required = false)
    public void setOrganizationGitRepositoryConfigPort(OrganizationGitRepositoryConfigPort port) {
        this.organizationGitRepositoryConfigPort = port;
    }

    /**
     * Resolves the institutional organization that owns the challenge templates.
     * It never falls back to a cohort configuration, to properties or to another
     * organization.
     * @param organizationId persisted organization of the challenge or attempt
     * @return the resolved institutional template configuration
     * @throws OrganizationGitRepositoryNotConfiguredException when no source is available
     */
    public OrganizationGitRepositoryConfig resolveTemplateSource(UUID organizationId) {
        OrganizationGitRepositoryConfigPort port = organizationGitRepositoryConfigPort;
        if (port == null || organizationId == null) {
            throw new OrganizationGitRepositoryNotConfiguredException(
                    "The institutional template Git repository configuration is not available");
        }
        return port.resolve(organizationId);
    }

    /**
     * Generic configuration of the institutional template repositories,
     * preserving the installation resolved by Backoffice.
     * @param organizationId persisted organization of the challenge
     * @return the organization configuration projected to the authoring contract
     */
    private GitCourseConfig templateConfig(UUID organizationId) {
        return resolveTemplateSource(organizationId).asCourseConfig();
    }

    /**
     * Gets or creates the student repository through the provider, generating
     * it from the exercise template when missing. It runs outside any
     * database transaction because it is an HTTP call to an external provider.
     * @param courseConfig the course Git configuration without credentials
     * @param command the provisioning command, built from the attempt owner
     * @return the existing or newly created repository
     */
    public WorkspaceRepository provision(GitCourseConfig courseConfig, CreateWorkspaceCommand command) {
        if (!isPresent(command.studentId())) {
            throw new WorkspaceNotConfiguredException("The attempt has no complete identity snapshot");
        }
        if (!"main".equals(command.branch()) || !isIsolatedName(command.repositoryName())) {
            throw new WorkspaceNotConfiguredException("Attempt repositories must be isolated and use main");
        }
        requireReservedAttemptRepository(command);
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        return timings.phase(ProvisioningTimings.FLOW_ATTEMPT_START, PROVISION_OPERATION, command.repositoryName(),
                () -> reachingProvider(PROVISION_OPERATION, command.repositoryName(), courseConfig.providerType(),
                        () -> retryPolicy.execute(() -> provider.getOrCreateStudentRepository(courseConfig, command))));
    }

    /**
     * Reads provider facts after provisioning, without a database transaction.
     * Consumers must persist the observed snapshot before allowing student writes.
     * @param courseConfig the course configuration without credentials
     * @param command the original provisioning command
     * @param repository the provisioned repository reference
     * @param templateCommitSha the server-resolved template commit
     * @return the verified snapshot for subsequent immutable binding
     */
    public VerifiedTemplateSnapshot verifyTemplateSnapshot(GitCourseConfig courseConfig,
            CreateWorkspaceCommand command, WorkspaceRepository repository, String templateCommitSha) {
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        return timings.phase(ProvisioningTimings.FLOW_ATTEMPT_START, "verify_template", command.repositoryName(),
                () -> reachingProvider("verify-template", command.repositoryName(), courseConfig.providerType(),
                        () -> retryPolicy.execute(() -> provider.verifyTemplateSnapshot(
                                courseConfig, command, repository, templateCommitSha))));
    }

    /**
     * Gets or creates the student repository from the institutional template snapshot
     * at the certified immutable commit. The destination organization comes from
     * the attempt cohort; the source is read with the institutional installation.
     * @param destinationConfig cohort destination configuration without credentials
     * @param templateSourceConfig institutional template source configuration
     * @param templateCommitSha certified immutable template commit
     * @param command the provisioning command, built from the attempt owner
     * @return the existing or newly created repository
     */
    public WorkspaceRepository provision(GitCourseConfig destinationConfig,
            OrganizationGitRepositoryConfig templateSourceConfig, String templateCommitSha,
            CreateWorkspaceCommand command) {
        if (!isPresent(command.studentId())) {
            throw new WorkspaceNotConfiguredException("The attempt has no complete identity snapshot");
        }
        if (!"main".equals(command.branch()) || !isIsolatedName(command.repositoryName())) {
            throw new WorkspaceNotConfiguredException("Attempt repositories must be isolated and use main");
        }
        requireReservedAttemptRepository(command);
        GitProviderPort provider = providerFactory.getProvider(destinationConfig.providerType());
        return timings.phase(ProvisioningTimings.FLOW_ATTEMPT_START, PROVISION_OPERATION, command.repositoryName(),
                () -> reachingProvider(PROVISION_OPERATION, command.repositoryName(), destinationConfig.providerType(),
                        () -> retryPolicy.execute(() -> provider.getOrCreateStudentRepository(destinationConfig,
                                templateSourceConfig, templateCommitSha, command))));
    }

    /**
     * Verifies the complete attempt tree against the certified institutional template
     * snapshot, reading the source with the institutional installation and the
     * destination with the attempt cohort.
     * @param destinationConfig cohort destination configuration without credentials
     * @param templateSourceConfig institutional template source configuration
     * @param command the original provisioning command
     * @param repository the provisioned repository reference
     * @param templateCommitSha the certified immutable template commit
     * @return the verified snapshot for subsequent immutable binding
     */
    public VerifiedTemplateSnapshot verifyTemplateSnapshot(GitCourseConfig destinationConfig,
            OrganizationGitRepositoryConfig templateSourceConfig, CreateWorkspaceCommand command,
            WorkspaceRepository repository, String templateCommitSha) {
        GitProviderPort provider = providerFactory.getProvider(destinationConfig.providerType());
        return timings.phase(ProvisioningTimings.FLOW_ATTEMPT_START, "verify_template", command.repositoryName(),
                () -> reachingProvider("verify-template", command.repositoryName(), destinationConfig.providerType(),
                        () -> retryPolicy.execute(() -> provider.verifyTemplateSnapshot(destinationConfig,
                                templateSourceConfig, command, repository, templateCommitSha))));
    }

    /**
     * Commits the files of a manual save on the attempt branch and persists
     * the new head sha. Deliberately mirrors the shape of {@link #commitForSubmission}:
     * the pre-flight read below is unlocked and only rejects fast when the
     * attempt is already frozen; the external Git commit runs with no
     * database transaction or lock held around it; and only the short,
     * final write-back — {@link #recordNewHeadOrConflict} — takes a
     * pessimistic write lock, on just the attempt row, and re-checks the
     * attempt is still {@code IN_PROGRESS} before recording the new head.
     * That re-check is what actually closes the lost-update race: time
     * passes during the external call, so another actor (see
     * {@code AttemptFreezeService#freeze}) may have frozen the attempt
     * while it was in flight, and this method must not let a stale,
     * in-memory copy silently overwrite that freeze (Hibernate issues a
     * full-row {@code UPDATE} by default).
     *
     * <p>The commit and the write-back both run inside one
     * {@link WorkspaceAttemptGuard#runWithLock} call, not two: the commit
     * alone (inside {@link #commitOnAttemptBranch}) is not enough, because
     * the in-process lock it takes is released as soon as the commit
     * returns, before {@link #recordNewHeadOrConflict} runs. Two concurrent
     * saves could then commit in one order but write back in the other,
     * persisting a {@code headSha} older than the branch's actual head —
     * silently significant, since a concurrent {@code SubmitService} call
     * freezes whatever commit its own {@link #commitForSubmission} produced,
     * regardless of this row's head. Wrapping both steps in the
     * same lock call is safe to nest: {@link WorkspaceAttemptGuard} is
     * backed by a {@link java.util.concurrent.locks.ReentrantLock}, so the
     * inner acquisition inside {@link #commitOnAttemptBranch}, for the same
     * attempt id and thread, simply re-enters it.
     *
     * <p>An earlier version of this fix locked the attempt row for the
     * whole method, joined to its challenge, which over-locks: on the
     * production database a {@code SELECT ... FOR UPDATE} generated from a
     * {@code JOIN FETCH} locks every table in the query, so it would have
     * serialized unrelated students' {@code sync()}/{@code commitForSubmission()} calls
     * on different attempts of the same challenge, and even blocked a
     * professor's concurrent {@link #syncTemplate}. It also pinned a
     * pooled database connection for the whole external call. This shape
     * avoids both: the only locked query, {@link AttemptJpaRepository#findByIdForUpdate},
     * has no join, and the lock is held only for the short write-back.
     * @param attemptId the attempt id
     * @param callerStudentId the id of the student calling the save
     * @param files the files sent by the editor
     * @return the resulting commit
     */
    public CommitResult sync(String attemptId, String callerStudentId, List<WorkspaceFile> files) {
        AttemptEntity attempt = loadOwnedAttempt(attemptId, callerStudentId);
        attemptProvisioningGuard.requireReady(attempt);
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new RepositoryConflictException(
                    ATTEMPT_PREFIX + attemptId + " is already frozen for execution");
        }
        requireCurrentAttempt(attempt);
        EditorRootPath.validateFilesInsideEditorRoot(properties, files);
        validateStudentFiles(files);
        GitCourseConfig courseConfig = resolveCourseConfig(attempt);
        return reachingProvider("sync", attemptId, courseConfig.providerType(),
                () -> attemptGuard.runWithLock(attemptId, () -> {
                    CommitResult result = commitOnAttemptBranch(attempt, courseConfig, files,
                            SAVE_MESSAGE_PREFIX + attemptId);
                    recordNewHeadOrConflict(attemptId, result.commitSha());
                    return result;
                }));
    }

    /**
     * Commits the delivered files onto the attempt branch, for a submission.
     * Does not freeze the attempt: the caller (an orchestrator that also
     * dispatches the attempt for execution) owns that transition, so it can
     * position the freeze between this commit and the dispatch.
     * @param attemptId the attempt id
     * @param callerStudentId the id of the student submitting
     * @param files the files sent by the editor
     * @return the resulting commit
     */
    public CommitResult commitForSubmission(String attemptId, String callerStudentId, List<WorkspaceFile> files) {
        AttemptEntity attempt = loadOwnedAttempt(attemptId, callerStudentId);
        attemptProvisioningGuard.requireReady(attempt);
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
            throw new RepositoryConflictException(ATTEMPT_PREFIX + attemptId + " was already submitted");
        }
        requireCurrentAttempt(attempt);
        EditorRootPath.validateFilesInsideEditorRoot(properties, files);
        validateStudentFiles(files);
        GitCourseConfig courseConfig = resolveCourseConfig(attempt);
        return reachingProvider("submit", attemptId, courseConfig.providerType(),
                () -> commitOnAttemptBranch(attempt, courseConfig, files, SUBMIT_MESSAGE_PREFIX + attemptId));
    }

    /**
     * Records the new head of an attempt after a successful commit, in its
     * own short transaction opened through {@link #transactionTemplate}
     * rather than {@code @Transactional}: this method is private and
     * {@link #sync} calls it via {@code this}, a self-invocation Spring's
     * transactional proxy does not intercept, so the annotation alone would
     * silently apply no transaction and no lock. {@code AttemptFreezeService}
     * is not reused for this instead, unlike {@code SubmitService}'s use
     * of it in the submit flow: freezing and recording a new head are different transitions,
     * and this one is specific to {@code WorkspaceService}, not something
     * {@code AttemptFreezeService} should own.
     *
     * <p>Takes a pessimistic write lock on just the attempt row
     * ({@link AttemptJpaRepository#findByIdForUpdate}, no join) and
     * re-verifies the attempt is still {@link AttemptStatus#IN_PROGRESS}
     * before writing: another actor may have frozen it while the external
     * Git call that produced {@code commitSha} was in flight, outside any
     * lock. That re-check, not the lock by itself, is what closes the
     * lost-update race described on {@link #sync}.
     *
     * <p><b>Known, accepted limitation</b>: {@code sync()} now calls this
     * method while still holding {@link #attemptGuard}'s in-process lock for
     * this attempt, and {@link AttemptJpaRepository#findByIdForUpdate} has no
     * timeout of its own. If a concurrent {@code AttemptFreezeService.freeze}
     * call (from a {@code SubmitService} submission) for the
     * <em>same</em> attempt is mid-transaction and already holds the
     * database row lock, this call waits on the database, not on
     * {@code app.git.lock-timeout-ms}, while still holding the striped
     * in-process lock — so an unrelated attempt hashed to the same one of
     * the guard's 64 fixed lock stripes can, in that narrow window, fail
     * its own {@code sync()}/{@code commitForSubmission()} with a
     * spurious conflict once its own bounded wait expires. Accepted rather
     * than fixed here: it needs two concurrent writes on the very same
     * attempt, the database lock is normally held only briefly, and closing
     * it fully would mean giving up the ordering guarantee this method
     * exists for. Revisit if it is ever observed in practice.
     * @param attemptId the attempt id
     * @param commitSha the sha of the commit just written to the provider
     * @throws RepositoryConflictException when the attempt was frozen while the commit was in flight
     */
    private void recordNewHeadOrConflict(String attemptId, String commitSha) {
        transactionTemplate.executeWithoutResult(status -> {
            AttemptEntity attempt = attemptRepository.findByIdForUpdate(attemptId)
                    .orElseThrow(() -> missingAttempt(attemptId));
            if (attempt.getStatus() != AttemptStatus.IN_PROGRESS) {
                throw new RepositoryConflictException(
                        ATTEMPT_PREFIX + attemptId + " is already frozen for execution");
            }
            attempt.recordNewHead(commitSha);
            attemptRepository.save(attempt);
        });
    }

    /**
     * Reads the files of the attempt branch and projects only the subtree of
     * the editor root, so the editor never receives the test artifacts.
     * @param attemptId the attempt id
     * @param callerStudentId the id of the student resuming
     * @param ref the branch or commit to read from
     * @return the files under the editor root
     */
    public List<WorkspaceFile> getFiles(String attemptId, String callerStudentId, String ref) {
        AttemptEntity attempt = loadOwnedAttempt(attemptId, callerStudentId);
        attemptProvisioningGuard.requireReady(attempt);
        requireCurrentAttempt(attempt);
        return readAttemptFiles(attempt, ref, "getFiles");
    }

    /**
     * Reads the files of an attempt branch, like {@link #getFiles}, but with
     * no ownership check: for internal use by another, already-authenticated
     * service of this module (never exposed directly to a student endpoint).
     * {@link ar.edu.utn.frc.tup.p4.services.SubmitService} uses it to read
     * the complete, just-frozen commit instead of trusting the body of the
     * request that triggered the submission, and the correction sweeper's
     * {@code SolutionSnapshotProvider} adapter uses it to re-read a delivered
     * solution.
     * @param attemptId the attempt id
     * @param ref the branch or commit to read from
     * @return the files under the editor root
     */
    public List<WorkspaceFile> getFilesForAttempt(String attemptId, String ref) {
        AttemptEntity attempt = attemptRepository.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> missingAttempt(attemptId));
        requireAttemptOrganization(attempt);
        attemptProvisioningGuard.requireReady(attempt);
        requireCurrentAttempt(attempt);
        return readAttemptFiles(attempt, ref, "getFilesForAttempt");
    }

    /**
     * Lists the entries of the tree of an exact commit of an attempt branch, with the same projection as
     * {@link #getFilesForAttempt}: only the editor subtree, no hidden test, and paths relative to the editor root. It
     * keeps the mode of every entry, which the decoded files do not, so a symlink or a submodule can be told from a
     * regular file.
     *
     * <p>Internal entry point: it checks no ownership, so the caller must authorise the attempt first.
     * @param attemptId the attempt id
     * @param commitSha the exact commit to list
     * @return the entries under the editor root
     */
    public List<GitTreeEntry> listAttemptTree(String attemptId, String commitSha) {
        AttemptEntity attempt = attemptRepository.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> missingAttempt(attemptId));
        requireAttemptOrganization(attempt);
        attemptProvisioningGuard.requireReady(attempt);
        requireCurrentAttempt(attempt);
        String editorRoot = EditorRootPath.resolve(properties);
        GitCourseConfig courseConfig = resolveCourseConfig(attempt);
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        String resolvedRef = GitRefValidator.validate(commitSha);
        List<GitTreeEntry> entries = reachingProvider("listAttemptTree", attempt.getId(), courseConfig.providerType(),
                () -> retryPolicy.execute(
                        () -> provider.listTree(courseConfig, attempt.getRepositoryUrl(), resolvedRef)));
        return entries.stream().filter(entry -> EditorRootPath.isInside(editorRoot, entry.path()))
                .filter(entry -> !isHiddenTestPath(entry.path(), editorRoot))
                .map(entry -> new GitTreeEntry(EditorRootPath.removeRoot(editorRoot, entry.path()), entry.mode(),
                        entry.type(), entry.sizeBytes(), entry.blobSha()))
                .toList();
    }

    private List<WorkspaceFile> readAttemptFiles(AttemptEntity attempt, String ref, String operation) {
        String editorRoot = EditorRootPath.resolve(properties);
        GitCourseConfig courseConfig = resolveCourseConfig(attempt);
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        String resolvedRef = GitRefValidator.validate(isPresent(ref) ? ref : TEMPLATE_BRANCH);
        List<WorkspaceFile> files = reachingProvider(operation, attempt.getId(), courseConfig.providerType(),
                () -> retryPolicy.execute(
                        () -> provider.getFiles(courseConfig, attempt.getRepositoryUrl(), resolvedRef, false)));
        return files.stream().filter(file -> EditorRootPath.isInside(editorRoot, file.path()))
                .filter(file -> !isHiddenTestPath(file.path(), editorRoot))
                .map(file -> new WorkspaceFile(EditorRootPath.removeRoot(editorRoot, file.path()), file.content()))
                .toList();
    }

    /**
     * Reads the files of the commit an attempt was delivered with, the same way the
     * student's editor lists them: only the editor subtree, with no hidden test, and
     * with the paths relative to the editor root. The commit is the frozen one, so what
     * is read cannot change after the delivery and no client content takes part.
     *
     * <p>Internal entry point: it checks no ownership and no course membership, so the caller
     * must authorise the attempt first. It is not meant to back a route by itself.
     * @param attempt the attempt, already authorised by the caller
     * @return the delivered files, possibly empty
     * @throws RepositoryConflictException when the attempt has no frozen submission
     */
    public List<WorkspaceFile> getFrozenSubmissionFiles(AttemptEntity attempt) {
        String sha = attempt.getSubmittedSha();
        if (sha == null || !FROZEN_SHA.matcher(sha).matches()) {
            throw new RepositoryConflictException("The attempt has no frozen submission");
        }
        String editorRoot = EditorRootPath.resolve(properties);
        GitCourseConfig courseConfig = resolveCourseConfig(attempt);
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        List<WorkspaceFile> files = reachingProvider("getFrozenSubmissionFiles", attempt.getId(),
                courseConfig.providerType(), () -> retryPolicy.execute(
                        () -> provider.getSubmissionFiles(courseConfig, attempt.getRepositoryUrl(), sha)));
        return files.stream().filter(file -> file.content() != null)
                .filter(file -> EditorRootPath.isInside(editorRoot, file.path()))
                .filter(file -> !isHiddenTestPath(file.path(), editorRoot))
                .map(file -> new WorkspaceFile(EditorRootPath.removeRoot(editorRoot, file.path()), file.content()))
                .toList();
    }

    /**
     * Reads the starter an attempt began from at the challenge's current certified commit. See
     * {@link #getStarterFilesForAttempt(AttemptEntity, String)}.
     * @param attempt the attempt, already authorised by the caller, loaded with its challenge
     * @return the starter files, empty when the challenge has no certified commit yet
     */
    public List<WorkspaceFile> getStarterFilesForAttempt(AttemptEntity attempt) {
        return getStarterFilesForAttempt(attempt, null);
    }

    /**
     * Reads the starter an attempt began from: the public files of its challenge template, laid out like the
     * student's editor (editor subtree, no hidden test, paths relative to the editor root). The similarity
     * comparison removes this text from every submission, because the whole class received it. The sanitized commit
     * certified for the attempt wins, so a template edited later does not leave the old starter counted as the
     * student's code; without one it falls back to the challenge's sanitized commit, then to its version. A commit of
     * main that was never certified as sanitized is never used on purpose: it may still hold the solution.
     *
     * <p>Internal entry point: it checks no ownership, so the caller must authorise the attempt first.
     * @param attempt the attempt, already authorised by the caller, loaded with its challenge
     * @param certifiedSha the sanitized template commit pinned for the attempt, or null when it has none
     * @return the starter files, empty when the challenge has no certified commit yet
     */
    public List<WorkspaceFile> getStarterFilesForAttempt(AttemptEntity attempt, String certifiedSha) {
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        String sha;
        if (certifiedSha != null && FROZEN_SHA.matcher(certifiedSha).matches()) {
            sha = certifiedSha;
        } else {
            sha = challenge.getSanitizedTemplateCommitSha() != null ? challenge.getSanitizedTemplateCommitSha()
                    : challenge.getVersionCommitSha();
        }
        if (sha == null || !FROZEN_SHA.matcher(sha).matches()) {
            return List.of();
        }
        String editorRoot = EditorRootPath.resolve(properties);
        GitCourseConfig courseConfig = templateConfig(challenge.getOrganizationId());
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        List<WorkspaceFile> files = reachingProvider(TEMPLATE_FILES_OPERATION, challenge.getId(),
                courseConfig.providerType(), () -> retryPolicy.execute(
                        () -> provider.getFiles(courseConfig, challenge.getRepositoryUrl(), sha, true)));
        return files.stream().filter(file -> file.content() != null)
                .filter(file -> EditorRootPath.isInside(editorRoot, file.path()))
                .filter(file -> !isHiddenTestPath(file.path(), editorRoot))
                .map(file -> new WorkspaceFile(EditorRootPath.removeRoot(editorRoot, file.path()), file.content()))
                .toList();
    }

    /**
     * Reads the commit history of the attempt branch. It accepts the owner of
     * the attempt and an active teacher of its cohort; any other caller is
     * rejected. It is a read-only use case: it takes no lock and writes
     * nothing, so a closed attempt can still be read without changing it.
     * @param attemptId the attempt id
     * @param callerId the id of the caller, either the owner or an active teacher of the cohort
     * @param limit the optional maximum number of commits; null means the default
     * @return the commit summaries of the attempt branch, newest first
     */
    public List<CommitSummary> getVersions(String attemptId, String callerId, Integer limit) {
        AttemptEntity attempt = attemptRepository.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> missingAttempt(attemptId));
        requireAttemptOrganization(attempt);
        if (!canReadHistory(attempt, callerId)) {
            throw new AttemptOwnerMismatchException(
                    "The caller is not the owner of attempt " + attemptId + " nor a teacher of its cohort");
        }
        attemptProvisioningGuard.requireReady(attempt);
        requireCurrentAttempt(attempt);
        GitCourseConfig courseConfig = resolveCourseConfig(attempt);
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        int effectiveLimit = resolveEffectiveLimit(limit);
        return reachingProvider("getVersions", attemptId, courseConfig.providerType(),
                () -> retryPolicy.execute(
                        () -> provider.getCommitHistory(courseConfig, attempt.getRepositoryUrl(), TEMPLATE_BRANCH,
                                effectiveLimit)));
    }

    /**
     * Resolves the current head of the delivery branch ({@code main}) of an attempt
     * from the provider, never from a cached value of the attempt row. For internal
     * use by an already-authenticated service of the platform (the assessment submit
     * route): it applies no ownership check and never exposes the sha to a caller
     * that could choose it. It is read-only: it takes no lock and writes nothing.
     * @param attemptId the attempt id
     * @return the head sha, or empty when the provider reports no commit on the branch
     */
    public Optional<String> resolveDeliveryHeadSha(String attemptId) {
        AttemptEntity attempt = attemptRepository.findByIdWithChallenge(attemptId)
                .orElseThrow(() -> missingAttempt(attemptId));
        requireAttemptOrganization(attempt);
        attemptProvisioningGuard.requireReady(attempt);
        requireCurrentAttempt(attempt);
        GitCourseConfig courseConfig = resolveCourseConfig(attempt);
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        List<CommitSummary> newest = reachingProvider("resolveDeliveryHead", attemptId,
                courseConfig.providerType(), () -> retryPolicy.execute(
                        () -> provider.getCommitHistory(courseConfig, attempt.getRepositoryUrl(), TEMPLATE_BRANCH, 1)));
        return newest.stream().map(CommitSummary::sha).filter(WorkspaceService::isPresent).findFirst();
    }

    /**
     * Tells whether the caller may read the commit history of an attempt. The
     * history is student data, so it follows the student-data rule: the owner,
     * or an active teacher of the attempt's cohort. A challenge without a cohort
     * keeps the creator rule.
     * @param attempt the attempt
     * @param callerId the id of the caller
     * @return {@code true} when the caller may read the history
     */
    private boolean canReadHistory(AttemptEntity attempt, String callerId) {
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        return AttemptOwnership.isOwner(attempt, callerId)
                || teachingAccess.isActiveTeacherOf(callerId, attempt.getCourseCohortId())
                || (!isPresent(challenge.getCourseCohortId())
                        && Objects.equals(challenge.getUserCreatorId(), callerId));
    }

    private static void requireCurrentAttempt(AttemptEntity attempt) {
        if (!isPresent(attempt.getStudentId()) || !isPresent(attempt.getStudentLegajo())
                || !isPresent(attempt.getAuthorLogin()) || !isPresent(attempt.getAuthorEmail())) {
            throw new WorkspaceNotConfiguredException("The legacy attempt is available for evidence only");
        }
    }

    /**
     * Proves that the repository name of the command is the immutable one
     * reserved on the attempt row, recomputed from the trusted challenge slug,
     * student legajo and ordinal. The ownership marker is the trusted link to
     * the attempt, never a heuristic over the repository name.
     * @param command the provisioning command
     * @throws WorkspaceNotConfiguredException when the marker or association is missing, stale or inconsistent
     */
    private void requireReservedAttemptRepository(CreateWorkspaceCommand command) {
        String marker = command.ownershipMarker();
        if (!isPresent(marker) || !marker.startsWith(ATTEMPT_MARKER_PREFIX)) {
            throw new WorkspaceNotConfiguredException(
                    "The attempt repository has no trusted ownership marker");
        }
        AttemptEntity attempt = attemptRepository.findByIdWithChallenge(marker.substring(ATTEMPT_MARKER_PREFIX.length()))
                .orElseThrow(() -> new WorkspaceNotConfiguredException(
                        "The attempt repository has no persisted reservation"));
        PracticalChallengeEntity challenge = attempt.getPracticalChallenge();
        if (challenge == null || attempt.getRepositoryName() == null || attempt.getAttemptOrdinal() == null
                || !attempt.getRepositoryName().equalsIgnoreCase(command.repositoryName())) {
            throw new WorkspaceNotConfiguredException(
                    "The attempt repository name does not match its reservation");
        }
        if (!Objects.equals(command.studentId(), attempt.getStudentId())
                || !Objects.equals(command.courseId(), challenge.getCourseId())
                || !Objects.equals(command.templateRepository(), challenge.getRepositoryUrl())) {
            throw new WorkspaceNotConfiguredException(
                    "The attempt repository command does not match its trusted owner or template");
        }
        AttemptRepositoryName expected;
        try {
            expected = AttemptRepositoryName.of(challenge.getRepositorySlug(), attempt.getStudentLegajo(),
                    attempt.getAttemptOrdinal());
        } catch (RuntimeException invalid) {
            throw new WorkspaceNotConfiguredException(
                    "The attempt repository name does not match its reservation", invalid);
        }
        if (!expected.name().equalsIgnoreCase(attempt.getRepositoryName())
                || !expected.name().equalsIgnoreCase(command.repositoryName())) {
            throw new WorkspaceNotConfiguredException(
                    "The attempt repository name does not match its reservation");
        }
    }

    private static boolean isIsolatedName(String repositoryName) {
        // The exact reservation is verified from trusted state before provisioning;
        // this only rejects a name that cannot be a readable attempt repository.
        return repositoryName != null && repositoryName.length() <= REPOSITORY_NAME_MAX_LENGTH
                && repositoryName.matches("[a-z0-9][a-z0-9-]*-[A-Za-z0-9][A-Za-z0-9._-]{0,19}"
                        + "-(?:[1-9]|[1-9][0-9]|[1-9][0-9]{2})");
    }

    private static int resolveEffectiveLimit(Integer limit) {
        if (limit == null || limit < 1) {
            return DEFAULT_VERSIONS_LIMIT;
        }
        return Math.min(limit, MAX_VERSIONS_LIMIT);
    }

    /**
     * Reads the template files of a challenge for a caller who may see it,
     * without the editor projection applied to the student view.
     * @param challengeId the challenge id
     * @param callerProfessorId the id of the calling professor
     * @param ref the branch or commit to read from
     * @return the template files
     */
    public List<WorkspaceFile> getTemplateFiles(String challengeId, String callerProfessorId, String ref) {
        return getTemplateFiles(challengeId, callerProfessorId, ref, true);
    }

    /**
     * Certifies the main branch of a finalized web or Git-authored version
     * after an immutable provider readback proves its content excludes
     * protected paths. It never forces a web save: a valid Git push or a
     * repository-backed statement edit becomes attempt-provisionable as soon
     * as this readback passes.
     * @param challengeId the challenge id
     * @param mainSha the main commit of the finalized version
     */
    public void certifyFinalizedMainVersion(String challengeId, String mainSha) {
        if (!isPresent(mainSha)) {
            return;
        }
        PracticalChallengeEntity challenge = challengeRepository.findById(challengeId).orElse(null);
        if (challenge == null || !challenge.isReady()
                || !Objects.equals(challenge.getVersionCommitSha(), mainSha)
                || Objects.equals(challenge.getSanitizedTemplateCommitSha(), mainSha)) {
            return;
        }
        if (!certificationAllowed(challengeId, mainSha, challenge.getTestsVersionCommitSha())) {
            return;
        }
        try {
            GitCourseConfig courseConfig = templateConfig(challenge.getOrganizationId());
            verifySanitizedTemplateMain(courseConfig, challenge.getRepositoryUrl(), mainSha);
            challengeRepository.certifySanitizedTemplateCommitSha(challengeId, mainSha);
        } catch (RuntimeException failure) {
            LOG.warn("The finalized main commit {} of challenge {} could not be certified: {}",
                    mainSha, challengeId, failure.getMessage());
        }
    }

    /**
     * Certifies the current main of a challenge right now when the asynchronous post-save certification has not
     * (or could not) run yet, so an attempt that starts in that window is not refused as "not certified".
     * It runs the same readback as {@link #certifyFinalizedMainVersion}; a failure leaves the challenge
     * uncertified and the caller refuses as before.
     * @param challengeId the challenge about to be attempted
     * @return whether the current version is certified afterwards
     */
    public boolean certifyCurrentVersionOnDemand(String challengeId) {
        PracticalChallengeEntity challenge = challengeRepository.findById(challengeId).orElse(null);
        if (challenge == null || !isPresent(challenge.getVersionCommitSha())) {
            return false;
        }
        if (Objects.equals(challenge.getSanitizedTemplateCommitSha(), challenge.getVersionCommitSha())) {
            return true;
        }
        certifyFinalizedMainVersion(challengeId, challenge.getVersionCommitSha());
        return challengeRepository.findById(challengeId)
                .map(current -> Objects.equals(current.getSanitizedTemplateCommitSha(), current.getVersionCommitSha()))
                .orElse(false);
    }

    /**
     * Validates a finalized version that was already certified, only to record and expose the verdict: a web save
     * certifies inline while the validation is not enforced, so nothing else would validate it. The result never
     * changes the certification that already happened.
     * @param challengeId the challenge id
     * @param mainSha the main commit of the finalized version
     */
    public void observeFinalizedMainVersion(String challengeId, String mainSha) {
        if (!isPresent(mainSha)) {
            return;
        }
        PracticalChallengeEntity challenge = challengeRepository.findById(challengeId).orElse(null);
        if (challenge != null && challenge.isReady() && Objects.equals(challenge.getVersionCommitSha(), mainSha)) {
            certificationAllowed(challengeId, mainSha, challenge.getTestsVersionCommitSha());
        }
    }

    private boolean certificationAllowed(String challengeId, String mainSha, String testsSha) {
        TemplateCertificationGate gate = certificationGate == null ? null : certificationGate.getIfAvailable();
        return gate == null || gate.allowsCertification(challengeId, mainSha, testsSha);
    }

    private boolean certificationDeferred() {
        TemplateCertificationGate gate = certificationGate == null ? null : certificationGate.getIfAvailable();
        return gate != null && gate.defersCertification();
    }

    /**
     * Verifies an immutable main commit before it may be certified. Unlike the
     * post-finalization hook, provisioning must propagate failures so its fenced
     * retry policy can retry a failed read without declaring an unsafe template READY.
     * @param courseConfig trusted provider configuration
     * @param repositoryUrl template repository
     * @param mainSha immutable commit to verify
     */
    public void verifySanitizedTemplateMain(GitCourseConfig courseConfig, String repositoryUrl, String mainSha) {
        if (!isPresent(mainSha)) {
            throw new WorkspaceNotConfiguredException("An immutable template commit is required for certification");
        }
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        List<WorkspaceFile> files = provider.getRepositoryFiles(courseConfig, repositoryUrl, mainSha);
        if (files == null || files.isEmpty()) {
            throw new WorkspaceNotConfiguredException("The template readback contains no files to certify");
        }
        validateTemplateReadback(files, EditorRootPath.resolve(properties));
    }

    /**
     * Reads the template files bound to the exact commits the editor observed.
     * Public files come from the main commit and hidden tests from the tests
     * commit, so a concurrent push cannot serve files from one commit with refs
     * headers from another.
     * @param challengeId the challenge id
     * @param callerProfessorId the id of the calling professor
     * @param mainSha the observed main commit, or null when main is absent
     * @param testsSha the observed tests commit, or null when tests is absent
     * @return the template files at those immutable commits
     */
    public List<WorkspaceFile> getTemplateFilesAtCommits(String challengeId, String callerProfessorId,
            String mainSha, String testsSha) {
        PracticalChallengeEntity challenge = loadVisibleChallenge(challengeId, callerProfessorId);
        provisioningGuard.requireReady(challenge);
        GitCourseConfig courseConfig = templateConfig(challenge.getOrganizationId());
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        return reachingProvider(TEMPLATE_FILES_OPERATION, challengeId, courseConfig.providerType(),
                () -> templateFilesAtCommits(challenge, courseConfig, provider, mainSha, testsSha));
    }

    /**
     * Reads the template files of a READY challenge from the branch map the
     * editor observed. The default read ({@code null}, blank, or the literal
     * {@code main}) merges the observed main commit with the private tests of
     * the observed canonical tests commit, or of the observed historical
     * {@code test} commit only when the canonical branch is absent. An explicit
     * branch or commit is resolved once, from the observed SHA when the branch
     * was in the map and otherwise through the provider, and only that
     * immutable tree is read: an explicit read never merges the current private
     * tests. An invalid reference is never replaced by a fallback.
     * @param challengeId the challenge id
     * @param callerProfessorId the id of the calling professor
     * @param ref the optional branch or commit to read from
     * @param observedRefs the branch map the editor observed
     * @return the template files at the immutable commits
     */
    public List<WorkspaceFile> getTemplateFilesAtObservedRefs(String challengeId, String callerProfessorId,
            String ref, TemplateRefMap observedRefs) {
        PracticalChallengeEntity challenge = loadVisibleChallenge(challengeId, callerProfessorId);
        provisioningGuard.requireReady(challenge);
        GitCourseConfig courseConfig = templateConfig(challenge.getOrganizationId());
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        if (!isPresent(ref) || MAIN_BRANCH.equals(ref)) {
            String mainSha = observedRefs.sha(MAIN_REF).orElse(null);
            String testsSha = observedRefs.sha(TESTS_REF)
                    .orElse(observedRefs.sha(LEGACY_HIDDEN_TESTS_REF).orElse(null));
            return reachingProvider(TEMPLATE_FILES_OPERATION, challengeId, courseConfig.providerType(),
                    () -> templateFilesAtCommits(challenge, courseConfig, provider, mainSha, testsSha));
        }
        String validatedRef = GitRefValidator.validate(ref);
        return reachingProvider(TEMPLATE_FILES_OPERATION, challengeId, courseConfig.providerType(),
                () -> explicitTemplateFilesAt(provider, courseConfig, challenge, validatedRef,
                        observedRefs.sha(HEADS_PREFIX + validatedRef).orElse(null)));
    }

    private List<WorkspaceFile> explicitTemplateFilesAt(GitProviderPort provider, GitCourseConfig courseConfig,
            PracticalChallengeEntity challenge, String validatedRef, String observedSha) {
        String pinnedSha = observedSha == null
                ? retryPolicy.execute(() -> provider.resolveRef(courseConfig, challenge.getRepositoryUrl(),
                        validatedRef)).commitSha()
                : observedSha;
        return retryPolicy.execute(() -> provider.getFiles(courseConfig, challenge.getRepositoryUrl(),
                GitRefValidator.validate(pinnedSha), true));
    }

    private List<WorkspaceFile> templateFilesAtCommits(PracticalChallengeEntity challenge,
            GitCourseConfig courseConfig, GitProviderPort provider, String mainSha, String testsSha) {
        String editorRoot = EditorRootPath.resolve(properties);
        String repositoryUrl = challenge.getRepositoryUrl();
        List<WorkspaceFile> publicFiles = mainSha == null ? List.of()
                : retryPolicy.execute(() -> provider.getFiles(courseConfig, repositoryUrl,
                        GitRefValidator.validate(mainSha), true));
        List<WorkspaceFile> hiddenFiles = testsSha == null ? List.of()
                : retryPolicy.execute(() -> privateTestFilesAt(provider, courseConfig, repositoryUrl, testsSha));
        if (isLegacyTemplate(publicFiles, editorRoot)) {
            hiddenFiles = remapLegacyHiddenFiles(hiddenFiles, publicFiles, editorRoot);
        }
        return mergeTemplateFiles(publicFiles, hiddenFiles, editorRoot);
    }

    private List<WorkspaceFile> privateTestFilesAt(GitProviderPort provider, GitCourseConfig courseConfig,
            String repositoryUrl, String ref) {
        String editorRoot = EditorRootPath.resolve(properties);
        return provider.getRepositoryFiles(courseConfig, repositoryUrl, ref).stream()
                .filter(file -> isSandboxTestsPath(file.path(), editorRoot)
                        || GRADING_FILE_NAME.equals(file.path()))
                .map(file -> GRADING_FILE_NAME.equals(file.path())
                        ? new WorkspaceFile(ChallengeTemplateContent.GRADING_FILE, file.content()) : file)
                .toList();
    }

    /**
     * Reads the public student projection after checking the persisted challenge organization.
     *
     * @param challengeId the challenge id
     * @param callerStudentId the id of the calling student
     * @param ref the branch or commit to read from
     * @return the public template files
     */
    public List<WorkspaceFile> getStudentTemplateFiles(String challengeId, String callerStudentId, String ref) {
        PracticalChallengeEntity challenge = loadChallenge(challengeId);
        requireChallengeOrganization(challenge);
        String editorRoot = EditorRootPath.resolve(properties);
        return getTemplateFiles(challenge, ref, false).stream()
                .filter(file -> !isHiddenTestPath(file.path(), editorRoot))
                .toList();
    }

    private List<WorkspaceFile> getTemplateFiles(String challengeId, String callerId, String ref,
            boolean includeTests) {
        PracticalChallengeEntity challenge = loadVisibleChallenge(challengeId, callerId);
        return getTemplateFiles(challenge, ref, includeTests);
    }

    private List<WorkspaceFile> getTemplateFiles(PracticalChallengeEntity challenge, String ref,
            boolean includeTests) {
        provisioningGuard.requireReady(challenge);
        String challengeId = challenge.getId();
        GitCourseConfig courseConfig = templateConfig(challenge.getOrganizationId());
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        String resolvedRef = GitRefValidator.validate(isPresent(ref) ? ref : TEMPLATE_BRANCH);
        return timings.phase(ProvisioningTimings.FLOW_TEMPLATE_READ, "template_files", challengeId,
                () -> reachingProvider(TEMPLATE_FILES_OPERATION, challengeId, courseConfig.providerType(),
                        () -> retryPolicy.execute(() -> templateFilesAtRef(
                                provider, courseConfig, challenge, resolvedRef, includeTests))));
    }

    private List<WorkspaceFile> templateFilesAtRef(GitProviderPort provider, GitCourseConfig courseConfig,
            PracticalChallengeEntity challenge, String resolvedRef, boolean includeTests) {
        List<WorkspaceFile> publicFiles = provider.getFiles(
                courseConfig, challenge.getRepositoryUrl(), resolvedRef, true);
        if (!includeTests || !TEMPLATE_BRANCH.equals(resolvedRef)) {
            return publicFiles;
        }
        return withHiddenTestFiles(provider, courseConfig, challenge.getRepositoryUrl(), publicFiles);
    }

    private List<WorkspaceFile> withHiddenTestFiles(GitProviderPort provider, GitCourseConfig courseConfig,
            String repositoryUrl, List<WorkspaceFile> publicFiles) {
        List<WorkspaceFile> hiddenFiles = privateTestFiles(provider, courseConfig, repositoryUrl).files();
        String editorRoot = EditorRootPath.resolve(properties);
        if (isLegacyTemplate(publicFiles, editorRoot)) {
            hiddenFiles = remapLegacyHiddenFiles(hiddenFiles, publicFiles, editorRoot);
        }
        return mergeTemplateFiles(publicFiles, hiddenFiles, editorRoot);
    }

    /**
     * Resolves a branch or commit of a base template repository to its commit and
     * tree, read-only and through the provider retry policy.
     * @param courseConfig the course Git configuration without credentials
     * @param baseRepository the base template repository
     * @param ref the branch or commit sha
     * @return the commit sha and the root tree sha
     */
    public ResolvedGitRef resolveBaseTemplateRef(GitCourseConfig courseConfig, String baseRepository, String ref) {
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        String resolvedRef = GitRefValidator.validate(ref);
        return reachingProvider("resolveBaseTemplateRef", baseRepository, courseConfig.providerType(),
                () -> retryPolicy.execute(() -> provider.resolveRef(courseConfig, baseRepository, resolvedRef)));
    }

    /**
     * Reads the template files of a base template repository exactly as
     * {@link #getTemplateFiles(String, String, String)} reads {@code main} of a
     * repository generated from it: the public files at the given commit merged
     * with the hidden files of the tests branch, with the same paths, editor
     * root handling and ordering. It reads from the provider only and applies no
     * ownership check, so the caller decides who may see the result.
     * @param courseConfig the course Git configuration without credentials
     * @param baseRepository the base template repository
     * @param commitSha the commit of the base template to read the public files at
     * @return the template files
     */
    public List<WorkspaceFile> getBaseTemplateFiles(GitCourseConfig courseConfig, String baseRepository,
            String commitSha) {
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        String resolvedRef = GitRefValidator.validate(commitSha);
        return reachingProvider("getBaseTemplateFiles", baseRepository, courseConfig.providerType(),
                () -> retryPolicy.execute(() -> withHiddenTestFiles(provider, courseConfig, baseRepository,
                        provider.getFiles(courseConfig, baseRepository, resolvedRef, true))));
    }

    private static List<WorkspaceFile> remapLegacyHiddenFiles(List<WorkspaceFile> hiddenFiles,
            List<WorkspaceFile> publicFiles, String editorRoot) {
        String legacyRoot = ChallengeTemplateContent.legacyEditorRoot(editorRoot, publicFiles);
        return hiddenFiles.stream().map(file -> {
            String path = file.path();
            if (path.startsWith(ChallengeTemplateContent.HIDDEN_JAVA_TESTS_DIRECTORY + "/")) {
                return new WorkspaceFile(ChallengeTemplateContent.path(legacyRoot,
                        ChallengeTemplateContent.TESTS_DIRECTORY + LEGACY_PRIVATE_TESTS_SEGMENT
                                + path.substring(ChallengeTemplateContent.HIDDEN_JAVA_TESTS_DIRECTORY
                                        .length() + 1)), file.content());
            }
            if (GRADING_FILE_NAME.equals(path)) {
                return new WorkspaceFile(ChallengeTemplateContent.path(legacyRoot, GRADING_FILE_NAME),
                        file.content());
            }
            return file;
        }).toList();
    }

    private static List<WorkspaceFile> mergeTemplateFiles(List<WorkspaceFile> publicFiles,
            List<WorkspaceFile> hiddenFiles, String editorRoot) {
        Map<String, WorkspaceFile> merged = new LinkedHashMap<>();
        publicFiles.forEach(file -> merged.put(file.path(), file));
        boolean legacy = isLegacyTemplate(publicFiles, editorRoot);
        hiddenFiles.forEach(file -> {
            String path = file.path();
            if (legacy && path.startsWith(TESTS_BRANCH_WRAPPER)) {
                path = "template/" + path;
            }
            merged.put(path, new WorkspaceFile(path, file.content()));
        });
        return List.copyOf(merged.values());
    }

    /**
     * Commits the professor code on the template repository of a challenge
     * through the shared template write guard. The observed ref map is read
     * after acquiring the guard and every file read is bound to those immutable
     * commits; the intention is journaled before any upstream write, and the
     * compatibility read model moves only when the version finalizes. No
     * database transaction spans the provider calls. The expected refs are
     * mandatory and every touched ref must be present, explicitly with the zero
     * sha when the editor observed it absent.
     * @param challengeId the challenge id
     * @param callerProfessorId the id of the calling professor
     * @param files the files sent by the editor
     * @param deletedPaths the repository relative paths the editor wants removed
     * @param message the professor's commit message, required
     * @param operationId optional idempotency key of the save
     * @param expectedRefs the refs the editor observed, zero sha for an absent branch
     * @return the resulting commit
     */
    public CommitResult syncTemplate(String challengeId, String callerProfessorId, List<WorkspaceFile> files,
            List<String> deletedPaths, String message, String operationId, Map<String, String> expectedRefs) {
        if (!isPresent(message)) {
            throw new InvalidCommitMessageException();
        }
        PracticalChallengeEntity challenge = loadEditableChallenge(challengeId, callerProfessorId);
        String payloadHash = templatePayloadHash(files, deletedPaths, message, expectedRefs);
        Optional<CommitResult> replayed = replayedSave(challengeId, operationId, payloadHash);
        if (replayed.isPresent()) {
            return replayed.get();
        }
        // After the replay: a save that already finished still answers while the repository is provisioning.
        provisioningGuard.requireReady(challenge);
        ProfessorIdentity identity = professorIdentityProvider.professorIdentityFor(callerProfessorId,
                challenge.getOrganizationId());
        GitCourseConfig courseConfig = templateConfig(challenge.getOrganizationId());
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        List<WorkspaceFile> committed = isLegacyTemplate(files, EditorRootPath.resolve(properties))
                ? withDerivedStatement(challenge, files) : files;
        List<String> requestedDeletions = Objects.requireNonNullElse(deletedPaths, List.of());
        requireSavableRequest(challenge, committed, requestedDeletions);
        String editorRoot = EditorRootPath.resolve(properties);
        List<WorkspaceFile> publicFiles = committed.stream()
                .filter(file -> !isHiddenTestPath(file.path(), editorRoot)).toList();
        List<WorkspaceFile> requestedHiddenFiles = committed.stream()
                .filter(file -> isHiddenTestPath(file.path(), editorRoot)).toList();
        List<String> requestedHiddenDeletions = requestedDeletions.stream()
                .filter(path -> isHiddenTestPath(path, editorRoot)).toList();
        List<String> validatedHiddenDeletions = validatedDeletions(requestedHiddenDeletions, requestedHiddenFiles);
        List<WorkspaceFile> hiddenFiles = requestedHiddenFiles.stream()
                .map(file -> new WorkspaceFile(hiddenTestBranchPath(file.path(), editorRoot), file.content()))
                .toList();
        List<String> publicDeletions = requestedDeletions.stream()
                .filter(path -> !isHiddenTestPath(path, editorRoot)).toList();
        List<String> hiddenDeletions = validatedHiddenDeletions.stream()
                .map(path -> hiddenTestBranchPath(path, editorRoot)).toList();
        List<String> validatedPublicDeletions = validatedDeletions(publicDeletions, publicFiles);
        String idempotencyKey = isPresent(operationId) ? operationId : "web:" + UUID.randomUUID();
        if (BugFixGrading.isBugFixing(challenge)) {
            CommitCommand draft = new CommitCommand(TEMPLATE_BRANCH, message,
                    identity.githubUsername(), identity.authorEmail(), publicFiles, validatedPublicDeletions);
            validateBugFixSave(challenge, callerProfessorId, new TemplateCommitInput(draft, hiddenFiles,
                    hiddenDeletions, identity.githubUsername(), getTemplateFiles(challenge, TEMPLATE_BRANCH, false),
                    privateTestFiles(provider, courseConfig, challenge.getRepositoryUrl()), idempotencyKey),
                    requestedDeletions, expectedRefs);
        }
        TemplateWriteLease lease = writeCoordinator.acquire(challengeId, idempotencyKey,
                TemplateVersionSource.WEB);
        boolean upstreamStarted = false;
        try {
            TemplateRefMap observed = provider.supportsPreparedRefUpdate()
                    ? refReader.readBranchRefs(challengeId) : TemplateRefMap.empty();
            List<WorkspaceFile> currentMainFiles = observedMainFiles(provider, courseConfig,
                    challenge.getRepositoryUrl(), observed);
            PrivateTestFiles privateSnapshot = provider.supportsPreparedRefUpdate()
                    ? observedPrivateTestFiles(provider, courseConfig, challenge.getRepositoryUrl(), observed)
                    : privateTestFiles(provider, courseConfig, challenge.getRepositoryUrl());
            List<String> validatedMainDeletions = mergeDeletions(validatedPublicDeletions.stream()
                    .filter(path -> !isHiddenTestPath(path, editorRoot))
                    .filter(path -> containsPath(currentMainFiles, path)).toList(),
                    legacyPrivatePathsOnMain(currentMainFiles, editorRoot));
            CommitCommand command = new CommitCommand(TEMPLATE_BRANCH, message,
                    identity.githubUsername(), identity.authorEmail(), publicFiles, validatedMainDeletions);
            // The ignore rule is completed after the plan: the bug-fix preview guard digests the tree the professor
            // sent and validated, so a completed .gitignore must not enter the tree it compares against.
            TemplateCommitPlan plan = withNodeModulesIgnored(prepareTemplateCommit(challenge,
                    new TemplateCommitInput(command, hiddenFiles, hiddenDeletions, identity.githubUsername(),
                            currentMainFiles, privateSnapshot, idempotencyKey)), currentMainFiles);
            Map<String, String> required = requiredRefsOf(plan, expectedRefs, observed);
            List<TemplateRefChange> journal = new ArrayList<>();
            journal.add(new TemplateRefChange(MAIN_REF, required.get(MAIN_REF), null,
                    TemplateRefChangeKind.CONTENT));
            if (plan.writeHiddenBranch()) {
                journal.add(new TemplateRefChange(TESTS_REF, required.get(TESTS_REF), null,
                        TemplateRefChangeKind.CONTENT));
            }
            TemplateWriteIntent intent = new TemplateWriteIntent(observed, required, journal);
            writeCoordinator.plan(lease, intent);
            upstreamStarted = true;
            TemplateCommitOutcome outcome = reachingProvider("syncTemplate", challengeId,
                    courseConfig.providerType(), () -> commitCompleteTemplate(provider, courseConfig, challenge,
                            writtenPlan(provider, plan, currentMainFiles, privateSnapshot),
                            observed, lease, identity));
            TemplateRefMap actual = refReader.readBranchRefs(challengeId);
            boolean certified = outcome.mainResult() != null && Objects.equals(
                    actual.sha(MAIN_REF).orElse(null), outcome.mainResult().commitSha());
            boolean refactoringSourceChanged = refactoringSourceChanged(challenge, currentMainFiles,
                    resultingTemplate(currentMainFiles, publicFiles, validatedMainDeletions));
            // Con la validación activa el guardado no certifica solo: lo hace el listener tras validar.
            writeCoordinator.complete(lease, new TemplateWriteCompletion(actual,
                    certified && !certificationDeferred(), refactoringSourceChanged,
                    resultOf(payloadHash, outcome.mainResult())));
            recordLegacyTemplateOutcome(provider, challenge, outcome);
            deriveStatementFromReadme(challenge, committed, currentMainFiles, outcome, certified);
            publishTemplateCompletion(plan, challenge, outcome);
            publishTemplateCommitted(challengeId);
            return outcome.mainResult();
        } catch (RuntimeException failure) {
            if (!upstreamStarted) {
                failPrepared(lease, failure);
            } else {
                reconcileFailedWebWrite(lease, failure, payloadHash);
            }
            throw failure;
        }
    }

    // A finished save answers again with its stored result: no identity, no provider call, no commit.
    private Optional<CommitResult> replayedSave(String challengeId, String operationId, String payloadHash) {
        if (!isPresent(operationId)) {
            return Optional.empty();
        }
        return writeCoordinator.replay(challengeId, operationId, payloadHash)
                .filter(stored -> stored.commitSha() != null)
                .map(stored -> new CommitResult(stored.commitSha(), TEMPLATE_BRANCH, stored.committedAt()));
    }

    /**
     * Digest of the save request, recorded with its version so a repeated operation id can tell the same request
     * from a different one. Files, deletions and refs are sorted so the order the editor sent them in is irrelevant.
     * @param files the files the editor sent
     * @param deletedPaths the paths the editor wants removed
     * @param message the commit message
     * @param expectedRefs the refs the editor observed
     * @return the hex SHA-256 of the request
     */
    static String templatePayloadHash(List<WorkspaceFile> files, List<String> deletedPaths, String message,
            Map<String, String> expectedRefs) {
        java.security.MessageDigest digest = sha256();
        update(digest, message);
        Objects.requireNonNullElse(files, List.<WorkspaceFile>of()).stream()
                .sorted(java.util.Comparator.comparing(WorkspaceFile::path))
                .forEach(file -> {
                    update(digest, "file");
                    update(digest, file.path());
                    update(digest, file.content());
                });
        Objects.requireNonNullElse(deletedPaths, List.<String>of()).stream().sorted().forEach(path -> {
            update(digest, "delete");
            update(digest, path);
        });
        new java.util.TreeMap<>(Objects.requireNonNullElse(expectedRefs, Map.<String, String>of()))
                .forEach((ref, sha) -> {
                    update(digest, "ref");
                    update(digest, ref);
                    update(digest, sha);
                });
        return java.util.HexFormat.of().formatHex(digest.digest());
    }

    private static java.security.MessageDigest sha256() {
        try {
            return java.security.MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static void update(java.security.MessageDigest digest, String value) {
        byte[] bytes = (value == null ? "0000null" : value).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        digest.update(java.nio.ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
        digest.update(bytes);
    }

    /**
     * Refuses what the save would refuse on the request alone, before any write: a deletion outside the editor root
     * and a test source outside the visible folders. {@link #syncTemplate} and {@link #saveRefusalsOf} both run it,
     * so a rule lives in one place and the answer cannot differ.
     * @param challenge the challenge being saved
     * @param committed the files the save writes
     * @param requestedDeletions the repository paths the save removes
     */
    private void requireSavableRequest(PracticalChallengeEntity challenge, List<WorkspaceFile> committed,
            List<String> requestedDeletions) {
        EditorRootPath.validateFilesInsideEditorRoot(properties, requestedDeletions.stream()
                .map(path -> new WorkspaceFile(path, "")).toList());
        requireTemplateTestLocations(challenge, committed, requestedDeletions);
        String editorRoot = EditorRootPath.resolve(properties);
        requireDeletionInsideRoot(editorRoot, requestedDeletions.stream()
                .filter(path -> !isHiddenTestPath(path, editorRoot)).toList());
    }

    /**
     * Runs the save-time checks on a draft without saving it and reports what the save would refuse, so the editor
     * can show the error when a component is added instead of when the professor presses Save. It judges the
     * files given, never writes and never throws a refusal. Its only provider read is the one the save itself does:
     * the stored composition, read when the files carry no composition and hold a suspicious test source.
     * @param challenge the challenge being edited
     * @param files the files of the draft
     * @param deletedPaths the repository paths the draft removes, null for none
     * @return the refusals in the order the save would raise them, empty when the save would accept the draft
     */
    public List<SaveRefusal> saveRefusalsOf(PracticalChallengeEntity challenge, List<WorkspaceFile> files,
            List<String> deletedPaths) {
        try {
            requireSavableRequest(challenge, files, Objects.requireNonNullElse(deletedPaths, List.of()));
            return List.of();
        } catch (MisplacedTestSourceException exception) {
            return List.of(new SaveRefusal(PracticalErrorCode.PRACTICAL_TEST_SOURCE_MISPLACED, exception.getMessage()));
        } catch (InvalidWorkspacePathException exception) {
            return List.of(new SaveRefusal(PracticalErrorCode.PRACTICAL_WORKSPACE_PATH_INVALID,
                    exception.getMessage()));
        }
    }

    private void requireDeletionInsideRoot(String editorRoot, List<String> publicDeletions) {
        if (editorRoot.isEmpty() && publicDeletions.stream().anyMatch(path -> path.startsWith("other/"))) {
            throw new InvalidWorkspacePathException("The deletion path is outside the editor root");
        }
    }

    private void validateBugFixSave(PracticalChallengeEntity challenge, String callerId, TemplateCommitInput input,
            List<String> deletedPaths, Map<String, String> expectedRefs) {
        String editorRoot = EditorRootPath.resolve(properties);
        List<WorkspaceFile> snapshot = resultingPreviewSnapshot(input, editorRoot);
        List<String> missing = ChallengeTemplateContent.missing(editorRoot, backendRootOf(challenge, snapshot),
                snapshot, snapshot, typeOf(challenge), layoutOf(challenge), frontendKindOf(challenge));
        if (!missing.isEmpty()) {
            throw new IncompleteChallengeContentException(missing);
        }
        bugFixPreviewSaveGuard.validateForSave(challenge, callerId,
                new BugFixPreviewSaveGuard.SaveRequest(snapshot, input.command().message(),
                        deletedPaths, expectedRefs, input.operationId()));
    }

    /**
     * Refuses a test source outside the visible folders of the challenge and of every component of the composition
     * the saved tree will have: the one in the request when it carries one, otherwise the one on the stored main
     * tree, which is read only when the request holds a suspicious test source.
     * @param challenge the challenge being saved
     * @param files the files the save writes
     * @param deletedPaths the repository paths the save removes
     */
    private void requireTemplateTestLocations(PracticalChallengeEntity challenge, List<WorkspaceFile> files,
            List<String> deletedPaths) {
        String editorRoot = EditorRootPath.resolve(properties);
        CompositionDocument composition = compositionOf(files);
        List<String> misplaced = misplacedTestSources(challenge, files, composition);
        if (!misplaced.isEmpty() && composition == null) {
            composition = storedCompositionUnless(challenge, deletedPaths);
            misplaced = composition == null ? misplaced : misplacedTestSources(challenge, files, composition);
        }
        if (!misplaced.isEmpty()) {
            List<String> accepted = new ArrayList<>(ChallengeTemplateContent.visibleTestDirectories(editorRoot,
                    layoutOf(challenge), frontendKindOf(challenge)));
            ComponentVisibleTests.directories(composition, editorRoot).stream()
                    .filter(directory -> !accepted.contains(directory)).forEach(accepted::add);
            throw new MisplacedTestSourceException(misplaced, accepted);
        }
    }

    private List<String> misplacedTestSources(PracticalChallengeEntity challenge, List<WorkspaceFile> files,
            CompositionDocument composition) {
        String editorRoot = EditorRootPath.resolve(properties);
        return ChallengeTemplateContent.misplacedTestSources(editorRoot,
                backendRootOf(challenge, files, composition), files,
                layoutOf(challenge), frontendKindOf(challenge), undeclaredComponentRootsOf(editorRoot, files,
                        composition), composition);
    }

    /**
     * The {@code components/<id>} folders of the files whose component the composition of the resulting tree does
     * not declare, where the editor scaffolds a component whose composition the save does not repeat. A declared
     * component is judged by its own technology instead.
     * @param editorRoot the editor root of the repository
     * @param files the files the save writes
     * @param composition the composition of the resulting tree, null when it has none
     * @return the component folders, without duplicates
     */
    private static List<String> undeclaredComponentRootsOf(String editorRoot, List<WorkspaceFile> files,
            CompositionDocument composition) {
        Set<String> declared = new java.util.HashSet<>();
        if (composition != null && composition.components() != null) {
            composition.components().stream().filter(Objects::nonNull).map(CompositionDocument.Component::root)
                    .filter(root -> root != null && !root.isBlank() && !".".equals(root))
                    .forEach(root -> declared.add(editorRoot == null || editorRoot.isBlank() ? root
                            : editorRoot + "/" + root));
        }
        Set<String> roots = new java.util.LinkedHashSet<>();
        String prefix = editorRoot == null || editorRoot.isBlank() ? "components/" : editorRoot + "/components/";
        files.stream().map(WorkspaceFile::path).filter(path -> path != null && path.startsWith(prefix))
                .map(path -> path.substring(prefix.length())).filter(rest -> rest.indexOf('/') > 0)
                .map(rest -> prefix + rest.substring(0, rest.indexOf('/')))
                .filter(root -> !declared.contains(root)).forEach(roots::add);
        return List.copyOf(roots);
    }

    /**
     * Finds the folder the backend project of a challenge lives in. Provisioning moves the public tree of a web
     * stack under its component root, so the slots of the language hang from there. The tree decides and not the
     * column alone: a stack challenge provisioned before that move still keeps its project at the editor root.
     * @param challenge the challenge being authored
     * @param files the template files at hand
     * @return the backend project folder
     */
    private String backendRootOf(PracticalChallengeEntity challenge, List<WorkspaceFile> files) {
        return backendRootOf(challenge, files, compositionOf(files));
    }

    /**
     * Finds the folder of the backend project knowing the composition of the resulting tree: a challenge without a
     * stack keeps its project where that composition puts the component of the challenge language, which is no
     * longer the editor root once the project was moved to its own folder.
     * @param challenge the challenge being authored
     * @param files the template files at hand
     * @param composition the composition of the resulting tree, null when it has none
     * @return the backend project folder
     */
    private String backendRootOf(PracticalChallengeEntity challenge, List<WorkspaceFile> files,
            CompositionDocument composition) {
        return BackendProjectRoot.resolve(challenge.getStackId(), challenge.isComponentsLayout(), files,
                EditorRootPath.resolve(properties), composition, technologyOf(challenge));
    }

    private static String technologyOf(PracticalChallengeEntity challenge) {
        try {
            return AttemptStackLanguage.ofChallenge(challenge).name().toLowerCase(java.util.Locale.ROOT);
        } catch (RuntimeException unknown) {
            return null;
        }
    }

    /**
     * The composition on the stored main tree, which a save that does not carry its own composition leaves in place.
     * @param challenge the challenge being saved
     * @param deletedPaths the repository paths the save removes
     * @return the stored composition, null when the save deletes it, the tree has none or it cannot be read
     */
    private CompositionDocument storedCompositionUnless(PracticalChallengeEntity challenge,
            List<String> deletedPaths) {
        return deletedPaths.contains(CompositionDocument.PATH) ? null
                : compositionOf(getTemplateFiles(challenge, TEMPLATE_BRANCH, false));
    }

    private List<WorkspaceFile> observedMainFiles(GitProviderPort provider, GitCourseConfig courseConfig,
            String repositoryUrl, TemplateRefMap observed) {
        if (!provider.supportsPreparedRefUpdate()) {
            return provider.getFiles(courseConfig, repositoryUrl, TEMPLATE_BRANCH, true);
        }
        return observed.sha(MAIN_REF)
                .map(sha -> provider.getFiles(courseConfig, repositoryUrl, sha, true)).orElseGet(List::of);
    }

    private void recordLegacyTemplateOutcome(GitProviderPort provider, PracticalChallengeEntity challenge,
            TemplateCommitOutcome outcome) {
        if (provider.supportsPreparedRefUpdate()) {
            return;
        }
        challenge.recordVersionCommitSha(outcome.mainResult().commitSha());
        challenge.certifySanitizedTemplateCommitSha(outcome.mainResult().commitSha());
        if (outcome.hiddenResult() != null) {
            challenge.recordTestsVersionCommitSha(outcome.hiddenResult().commitSha());
        }
        challengeRepository.save(challenge);
    }

    /**
     * STOPGAP until the editor has an explicit statement field: a template that does not keep a
     * statement file takes its statement from the README it just committed, so the LLM grader
     * (which needs a non-blank statement frozen at attempt start) has something to evaluate
     * against. Sections about planted bugs are dropped (see {@link ReadmeStatement}). The README is the one
     * of the project: at the editor root, or under the backend component of a web stack.
     *
     * <p>It only runs for a certified save of a non-legacy template (judged on the repository
     * tree, not only on the request), and it never replaces a non-blank statement unless the
     * README itself changed in this save. The write is bound to the accepted main commit, like the
     * statement edit endpoint, so an older save cannot overwrite a newer one; when the guard does
     * not match the write is skipped. The commit is already accepted, so a failure here is logged
     * and never fails the save. The statement edit endpoint can still change it later and the last
     * accepted write wins; legacy templates keep their file-based flow.
     * @param challenge the challenge being authored
     * @param committed the files the accepted commit carried
     * @param previousMain the files of main before this save
     * @param outcome the accepted commit
     * @param certified whether main is the commit this save produced
     */
    private void deriveStatementFromReadme(PracticalChallengeEntity challenge, List<WorkspaceFile> committed,
            List<WorkspaceFile> previousMain, TemplateCommitOutcome outcome, boolean certified) {
        String editorRoot = EditorRootPath.resolve(properties);
        if (outcome.mainResult() == null || !certified || isLegacyTemplate(committed, editorRoot)
                || isLegacyTemplate(previousMain, editorRoot)) {
            return;
        }
        // A web stack keeps its project, and so its README, under its backend component; the same root decides
        // which README the completeness rule asks for, so both read the same file.
        String readmePath = ChallengeTemplateContent.path(backendRootOf(challenge, committed),
                ChallengeTemplateContent.README_FILE);
        String readme = contentAt(committed, readmePath);
        String derived = readme == null ? "" : ReadmeStatement.derive(readme);
        if (derived.isBlank()) {
            return;
        }
        try {
            String stored = challengeRepository.findStatementById(challenge.getId()).orElse("").trim();
            boolean readmeChanged = !normalizedText(readme).equals(normalizedText(contentAt(previousMain, readmePath)));
            if (derived.equals(stored) || !readmeChanged && !stored.isBlank()) {
                return;
            }
            if (challengeRepository.publishStatementAtVersion(
                    challenge.getId(), outcome.mainResult().commitSha(), derived) == 0) {
                LOG.info("The statement of challenge {} was not derived from its README: main moved on",
                        challenge.getId());
            }
        } catch (RuntimeException failure) {
            LOG.warn("The statement of challenge {} could not be derived from its README: {}",
                    challenge.getId(), failure.getClass().getSimpleName());
        }
    }

    private static String contentAt(List<WorkspaceFile> files, String path) {
        return files.stream().filter(file -> path.equals(file.path())).findFirst()
                .map(WorkspaceFile::content).orElse(null);
    }

    private static String normalizedText(String text) {
        return text == null ? "" : text.replace("\r\n", "\n").strip();
    }

    private void publishTemplateCompletion(TemplateCommitPlan plan, PracticalChallengeEntity challenge,
            TemplateCommitOutcome outcome) {
        // Motor only knows the pool base row, so only that row's content is announced to it.
        // A save that completes the content sends the event. So does the first save of a challenge whose content
        // arrived complete and was never announced (the announcement at READY failed, or the challenge predates it):
        // Motor refuses to publish a challenge it never heard the content of.
        if (outcome.mainResult() != null && challenge.isPoolBase()
                && (plan.wasIncomplete() || !eventPublisher.practicalContentAnnounced(challenge.getId()))) {
            eventPublisher.publishPracticalContentPersisted(new PracticalContentPersistedPayload(
                    challenge.motorChallengeId(), outcome.mainResult().commitSha()));
        }
    }

    /**
     * Tells Motor that a freshly generated pool base already carries its content.
     *
     * <p>{@code PRACTICAL_CONTENT_PERSISTED} is otherwise sent by the template save that takes the content from
     * incomplete to complete. A template generated complete (a web stack, or any base that already brings its
     * starter and tests) never goes through that save, so Motor never records a content reference and refuses to
     * publish the challenge. This sends the event for that case, reading the tree with the same completeness rule
     * as the save. A tree that is still incomplete is left to the save that completes it: Motor accepts exactly one
     * first-content event per challenge and dead-letters a second one.
     * @param challengeId the READY pool base
     * @param mainSha the accepted main commit of the generated template
     */
    public void announceGeneratedContent(String challengeId, String mainSha) {
        // The catalog (type, profile, language) is read by the completeness rule below and this runs outside any
        // session (the provisioning job is not transactional), so it must come with the row.
        PracticalChallengeEntity challenge = challengeRepository.findByIdWithCatalog(challengeId).orElse(null);
        if (challenge == null || !challenge.isPoolBase() || !isPresent(mainSha)
                || eventPublisher.practicalContentAnnounced(challengeId)) {
            return;
        }
        String editorRoot = EditorRootPath.resolve(properties);
        GitCourseConfig courseConfig = templateConfig(challenge.getOrganizationId());
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        TemplateRefMap observed = provider.supportsPreparedRefUpdate()
                ? refReader.readBranchRefs(challengeId) : TemplateRefMap.empty();
        List<WorkspaceFile> main = observedMainFiles(provider, courseConfig, challenge.getRepositoryUrl(), observed);
        List<WorkspaceFile> hidden = (provider.supportsPreparedRefUpdate()
                ? observedPrivateTestFiles(provider, courseConfig, challenge.getRepositoryUrl(), observed)
                : privateTestFiles(provider, courseConfig, challenge.getRepositoryUrl())).files();
        if (hidden.isEmpty()) {
            hidden = legacyTestsOnMain(main, editorRoot);
        }
        if (contentWasIncomplete(main, hidden, editorRoot, backendRootOf(challenge, main), typeOf(challenge),
                layoutOf(challenge), frontendKindOf(challenge))) {
            return;
        }
        eventPublisher.publishPracticalContentPersisted(
                new PracticalContentPersistedPayload(challenge.motorChallengeId(), mainSha));
    }

    /**
     * Publishes that the challenge template changed after its accepted version was recorded.
     * @param challengeId the changed challenge
     */
    public void publishTemplateCommitted(String challengeId) {
        if (applicationEvents != null) {
            applicationEvents.publishEvent(new TemplateCommittedEvent(challengeId));
        }
    }

    static Map<String, String> requiredRefs(Map<String, String> expectedRefs, TemplateRefMap observed,
            List<String> touchedRefs) {
        Map<String, String> required = new LinkedHashMap<>();
        for (String ref : touchedRefs) {
            if (expectedRefs == null || !expectedRefs.containsKey(ref)) {
                throw new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefConflictException(
                        "The editor did not send the observed " + ref + "; reload the template and retry");
            }
            String expected = expectedRefs.get(ref);
            String expectedSha = TemplateRef.isZero(expected) ? TemplateRef.ZERO_SHA : expected;
            required.put(ref, expectedSha);
            if (!Objects.equals(expectedSha, observed.shaOrZero(ref))) {
                throw new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefConflictException(
                        "The editor did not read the current " + ref + "; reload the template and retry");
            }
        }
        return required;
    }

    // A save of public files never sends the tests ref, and the derived map comes from the observed tests.
    private static Map<String, String> requiredRefsOf(TemplateCommitPlan plan, Map<String, String> expectedRefs,
            TemplateRefMap observed) {
        Map<String, String> required = requiredRefs(expectedRefs, observed,
                plan.hiddenBranchRequested() ? List.of(MAIN_REF, TESTS_REF) : List.of(MAIN_REF));
        if (plan.writeHiddenBranch()) {
            required.putIfAbsent(TESTS_REF, observed.shaOrZero(TESTS_REF));
        }
        return required;
    }

    private void failPrepared(TemplateWriteLease lease, RuntimeException failure) {
        try {
            writeCoordinator.fail(lease, "WEB_PREPARE_FAILED");
        } catch (RuntimeException markingFailure) {
            failure.addSuppressed(markingFailure);
        }
    }

    private void reconcileFailedWebWrite(TemplateWriteLease lease, RuntimeException failure) {
        reconcileFailedWebWrite(lease, failure, null);
    }

    // The payload hash is recorded without a commit: this attempt answered an error, so a repeat of the same
    // operation id must not be answered with a success (see TemplateWriteCoordinatorService#replay).
    private void reconcileFailedWebWrite(TemplateWriteLease lease, RuntimeException failure, String payloadHash) {
        if (isUnknownOutcome(failure)) {
            return;
        }
        try {
            TemplateRefMap actual = refReader.readBranchRefs(lease.challengeId());
            TemplateOperationResult unanswered = payloadHash == null ? null
                    : new TemplateOperationResult(payloadHash, null, null);
            writeCoordinator.complete(lease, new TemplateWriteCompletion(actual, false, true, unanswered));
        } catch (RuntimeException reconciliationFailure) {
            failure.addSuppressed(reconciliationFailure);
        }
    }

    static boolean isUnknownOutcome(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof ProviderTransientException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private record TemplateCommitPlan(CommitCommand mainCommand, List<WorkspaceFile> hiddenFilesToCommit,
            List<String> hiddenDeletionsToCommit, boolean writeHiddenBranch, boolean hiddenBranchRequested,
            boolean wasIncomplete) {
    }

    /**
     * Completes the root ignore file of the tree the plan commits when it holds an npm package whose dependencies
     * no rule ignores, so a template never versions {@code node_modules} and a student's push stays small. The
     * check is the one the provisioning applies to a generated repository. A tree without a package, or one that
     * already ignores its dependencies, is returned as it is.
     * @param plan the plan of the save, already validated against the preview
     * @param before complete main tree at the observed commit
     * @return the plan, with the completed {@code .gitignore} in its main commit when one was needed
     */
    private static TemplateCommitPlan withNodeModulesIgnored(TemplateCommitPlan plan, List<WorkspaceFile> before) {
        CommitCommand main = plan.mainCommand();
        List<String> deleted = Objects.requireNonNullElse(main.deletedPaths(), List.of());
        List<WorkspaceFile> resulting = resultingTemplate(before, main.files(), deleted);
        Optional<WorkspaceFile> completed = GeneratedRepositoryGitignore.completeNodeModules(resulting);
        if (completed.isEmpty()) {
            return plan;
        }
        List<WorkspaceFile> files = new ArrayList<>(main.files().stream()
                .filter(file -> !GeneratedRepositoryGitignore.ROOT_PATH.equals(file.path())).toList());
        files.add(completed.get());
        // A save that removed the file and still needs it gets the completed one, not a removal of it.
        List<String> deletions = deleted.stream()
                .filter(path -> !GeneratedRepositoryGitignore.ROOT_PATH.equals(path)).toList();
        CommitCommand completedMain = new CommitCommand(main.branch(), main.message(), main.authorName(),
                main.authorEmail(), List.copyOf(files), deletions);
        return new TemplateCommitPlan(completedMain, plan.hiddenFilesToCommit(), plan.hiddenDeletionsToCommit(),
                plan.writeHiddenBranch(), plan.hiddenBranchRequested(), plan.wasIncomplete());
    }

    private static boolean unchangedAgainst(WorkspaceFile file, Map<String, String> before) {
        return file.content() != null && file.content().equals(before.get(file.path()));
    }

    private static List<WorkspaceFile> changedOnly(List<WorkspaceFile> files, List<WorkspaceFile> before,
            boolean otherChanges) {
        if (files == null || files.isEmpty()) {
            return files;
        }
        Map<String, String> observed = new HashMap<>();
        before.forEach(file -> observed.put(file.path(), file.content()));
        List<WorkspaceFile> changed = files.stream().filter(file -> !unchangedAgainst(file, observed)).toList();
        // A tree creation needs at least one entry, so a save that changes nothing keeps one file as is.
        return changed.isEmpty() && !otherChanges ? List.of(files.getFirst()) : changed;
    }

    private static TemplateOperationResult resultOf(String payloadHash, CommitResult main) {
        return new TemplateOperationResult(payloadHash, main == null ? null : main.commitSha(),
                main == null ? null : main.committedAt());
    }

    private static TemplateCommitPlan writtenPlan(GitProviderPort provider, TemplateCommitPlan plan,
            List<WorkspaceFile> mainBefore, PrivateTestFiles hiddenBefore) {
        return provider.supportsPreparedRefUpdate() ? withoutUnchangedFiles(plan, mainBefore, hiddenBefore) : plan;
    }

    /**
     * Drops from the files to write those whose content already is the observed one: the tree the provider builds
     * is the same, and each one saves a blob creation. The planning gates ran on the complete plan before this.
     * @param plan the complete plan
     * @param mainBefore the files of main at the observed commit
     * @param hiddenBefore the private files at the observed commit
     * @return the plan that writes only what changes
     */
    private static TemplateCommitPlan withoutUnchangedFiles(TemplateCommitPlan plan, List<WorkspaceFile> mainBefore,
            PrivateTestFiles hiddenBefore) {
        CommitCommand main = plan.mainCommand();
        List<WorkspaceFile> mainFiles = changedOnly(main.files(), mainBefore,
                main.deletedPaths() != null && !main.deletedPaths().isEmpty());
        CommitCommand leanMain = new CommitCommand(main.branch(), main.message(), main.authorName(),
                main.authorEmail(), mainFiles, main.deletedPaths());
        List<WorkspaceFile> hiddenFiles = plan.hiddenFilesToCommit();
        if (plan.writeHiddenBranch() && !hiddenBefore.fromLegacyBranch()) {
            hiddenFiles = changedOnly(hiddenFiles, hiddenBefore.files(),
                    !plan.hiddenDeletionsToCommit().isEmpty());
        }
        return new TemplateCommitPlan(leanMain, hiddenFiles, plan.hiddenDeletionsToCommit(),
                plan.writeHiddenBranch(), plan.hiddenBranchRequested(), plan.wasIncomplete());
    }

    /**
     * Inputs and immutable observed state of a web template commit.
     * @param command the main commit command
     * @param hiddenFiles hidden files to write
     * @param hiddenDeletions hidden paths to remove
     * @param author commit author
     * @param before complete main tree at the observed commit
     * @param privateSnapshot hidden tests at the observed commit
     * @param operationId save identifier
     */
    private record TemplateCommitInput(CommitCommand command, List<WorkspaceFile> hiddenFiles,
            List<String> hiddenDeletions, String author, List<WorkspaceFile> before,
            PrivateTestFiles privateSnapshot, String operationId) {
    }

    private record TemplateCommitOutcome(CommitResult mainResult, CommitResult hiddenResult) {
    }

    /**
     * Normalises the paths the editor asked to delete: drops the blanks, keeps
     * only the paths inside the editor root and removes any path the same commit
     * is also writing, so a file is never added and deleted at once.
     * @param deletedPaths the raw paths sent by the editor, may be null
     * @param committed the files the same commit writes
     * @return the paths to remove
     */
    private List<String> validatedDeletions(List<String> deletedPaths, List<WorkspaceFile> committed) {
        if (deletedPaths == null || deletedPaths.isEmpty()) {
            return List.of();
        }
        Set<String> written = committed.stream().map(WorkspaceFile::path).collect(Collectors.toSet());
        List<String> deletions = deletedPaths.stream()
                .filter(path -> path != null && !path.isBlank() && !written.contains(path)).toList();
        EditorRootPath.validateFilesInsideEditorRoot(properties,
                deletions.stream().map(path -> new WorkspaceFile(path, "")).toList());
        return deletions;
    }

    private static List<String> mergeDeletions(List<String> hidden, List<String> legacy) {
        return java.util.stream.Stream.concat(hidden.stream(), legacy.stream()).distinct().toList();
    }

    /**
     * Re-derives the statement file of a challenge in its template repository.
     * The statement is authored in the challenge form, not in the editor, so
     * editing it has to refresh the file the repository carries: the challenge
     * row and its content stay consistent without re-uploading the whole tree.
     * @param challenge the challenge whose statement changed
     * @param authorProfessorId the id of the editing professor
     * @param statement the new statement
     * @return the resulting commit
     */
    public CommitResult commitDerivedStatement(PracticalChallengeEntity challenge, String authorProfessorId,
            String statement) {
        return commitDerivedStatement(challenge, authorProfessorId, statement, null);
    }

    /**
     * Re-derives the statement file with an explicit client base.
     * @param challenge the challenge whose statement changed
     * @param authorProfessorId the id of the editing professor
     * @param statement the new statement
     * @param expectedMainSha the main commit the statement form loaded, required
     *        when the statement lives in the repository
     * @return the resulting commit
     */
    public CommitResult commitDerivedStatement(PracticalChallengeEntity challenge, String authorProfessorId,
            String statement, String expectedMainSha) {
        return commitDerivedStatement(challenge, authorProfessorId, statement, expectedMainSha,
                professorIdentityProvider.professorIdentityFor(authorProfessorId, challenge.getOrganizationId()));
    }

    /**
     * Re-derives the statement file with the fresh professor identity already
     * validated by the caller, so a PATCH does not resolve it twice.
     * @param challenge the challenge whose statement changed
     * @param authorProfessorId the id of the editing professor
     * @param statement the new statement
     * @param expectedMainSha the main commit the statement form loaded, required
     *        when the statement lives in the repository
     * @param identity the validated Git author identity of the edit
     * @return the resulting commit
     */
    public CommitResult commitDerivedStatement(PracticalChallengeEntity challenge, String authorProfessorId,
            String statement, String expectedMainSha, ProfessorIdentity identity) {
        provisioningGuard.requireReady(challenge);
        GitCourseConfig courseConfig = templateConfig(challenge.getOrganizationId());
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        String challengeId = challenge.getId();
        String configuredRoot = EditorRootPath.resolve(properties);
        String author = identity.githubUsername();
        if (!provider.supportsPreparedRefUpdate()) {
            List<WorkspaceFile> currentFiles = provider.getFiles(
                    courseConfig, challenge.getRepositoryUrl(), TEMPLATE_BRANCH, true);
            String legacyRoot = ChallengeTemplateContent.legacyEditorRoot(configuredRoot, currentFiles);
            boolean legacyTemplate = currentFiles.stream().anyMatch(file -> ChallengeTemplateContent.path(
                    legacyRoot, ChallengeTemplateContent.STATEMENT_FILE).equals(file.path()));
            if (!legacyTemplate) {
                return new CommitResult(challenge.getVersionCommitSha(), TEMPLATE_BRANCH,
                        java.time.Instant.now());
            }
            CommitCommand command = new CommitCommand(TEMPLATE_BRANCH, STATEMENT_MESSAGE_PREFIX + challengeId,
                    author, identity.authorEmail(), List.of(derivedStatementFile(statement, legacyRoot)), List.of());
            CommitResult committed = reachingProvider("commitDerivedStatement", challengeId,
                    courseConfig.providerType(), () -> attemptGuard.runWithLock(challengeId,
                            () -> retryPolicy.execute(() -> commitWithConflictRetry(provider, courseConfig,
                                    challenge.getRepositoryUrl(), command))));
            challengeRepository.recordStatementVersion(challengeId, committed.commitSha());
            certifyFinalizedMainVersion(challengeId, committed.commitSha());
            return committed;
        }
        TemplateWriteLease lease = writeCoordinator.acquire(challengeId,
                "statement:" + UUID.randomUUID(), TemplateVersionSource.WEB);
        boolean upstreamStarted = false;
        try {
            TemplateRefMap observed = refReader.readBranchRefs(challengeId);
            String mainSha = observed.sha(MAIN_REF).orElse(null);
            List<WorkspaceFile> currentFiles = mainSha == null ? List.of()
                    : provider.getFiles(courseConfig, challenge.getRepositoryUrl(), mainSha, true);
            String legacyRoot = ChallengeTemplateContent.legacyEditorRoot(configuredRoot, currentFiles);
            boolean legacyTemplate = currentFiles.stream().anyMatch(file -> ChallengeTemplateContent.path(
                    legacyRoot, ChallengeTemplateContent.STATEMENT_FILE).equals(file.path()));
            if (!legacyTemplate) {
                writeCoordinator.fail(lease, "STATEMENT_LAYOUT_NOT_REPOSITORY");
                return new CommitResult(mainSha, TEMPLATE_BRANCH, java.time.Instant.now());
            }
            if (!isPresent(expectedMainSha)) {
                throw new ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefConflictException(
                        "The statement form did not send the main commit it loaded; reload and retry");
            }
            String expectedOld = TemplateRef.isZero(expectedMainSha) ? TemplateRef.ZERO_SHA : expectedMainSha;
            CommitCommand command = new CommitCommand(TEMPLATE_BRANCH, STATEMENT_MESSAGE_PREFIX + challengeId,
                    author, identity.authorEmail(), List.of(derivedStatementFile(statement, legacyRoot)), List.of());
            writeCoordinator.plan(lease, new TemplateWriteIntent(observed, Map.of(MAIN_REF, expectedOld),
                    List.of(new TemplateRefChange(MAIN_REF, expectedOld, null, TemplateRefChangeKind.CONTENT))));
            PreparedCommit prepared = provider.prepareCommit(courseConfig, challenge.getRepositoryUrl(),
                    TEMPLATE_BRANCH, command);
            writeCoordinator.recordCandidate(lease, MAIN_REF, prepared.commitSha());
            writeCoordinator.renew(lease);
            upstreamStarted = true;
            CommitResult result = provider.updateRefCas(courseConfig, challenge.getRepositoryUrl(),
                    TEMPLATE_BRANCH, expectedOld, prepared.commitSha());
            TemplateRefMap actual = refReader.readBranchRefs(challengeId);
            writeCoordinator.complete(lease, new TemplateWriteCompletion(actual, false, false));
            return result;
        } catch (RuntimeException failure) {
            if (!upstreamStarted) {
                failPrepared(lease, failure);
            } else {
                reconcileFailedWebWrite(lease, failure);
            }
            throw failure;
        }
    }

    /**
     * Adds the statement file derived from the challenge row, replacing any
     * version the editor sent. The professor writes the statement once, in the
     * challenge form, and the repository carries it as a file so the content
     * travels together.
     * @param challenge the challenge being authored
     * @param files the files sent by the editor
     * @return the files the commit carries
     */
    private List<WorkspaceFile> withDerivedStatement(PracticalChallengeEntity challenge,
            List<WorkspaceFile> files) {
        String root = ChallengeTemplateContent.legacyEditorRoot(EditorRootPath.resolve(properties), files);
        return replacingPath(files, derivedStatementFile(challenge.getStatement(), root));
    }

    /**
     * Builds the statement file derived from the challenge row. It is the only
     * file the repository carries for the statement, so the template save and a
     * statement edit commit the same path.
     * @param statement the statement of the challenge
     * @param editorRoot the editor root that owns the statement path
     * @return the statement file, under the editor root
     */
    private WorkspaceFile derivedStatementFile(String statement, String editorRoot) {
        return new WorkspaceFile(ChallengeTemplateContent.path(editorRoot,
                ChallengeTemplateContent.STATEMENT_FILE), statement);
    }

    /**
     * Validates the content the commit would produce from the immutable observed
     * state. The whole tree is validated, not only the files of the request,
     * because a commit merges with the tree of the branch.
     * @param challenge the challenge being authored
     * @param input the command, hidden files and immutable observed state
     * @return the commit plan
     */
    private TemplateCommitPlan prepareTemplateCommit(PracticalChallengeEntity challenge, TemplateCommitInput input) {
        String editorRoot = EditorRootPath.resolve(properties);
        List<WorkspaceFile> before = input.before();
        List<WorkspaceFile> priorHidden = input.privateSnapshot().files();
        if (priorHidden.isEmpty()) {
            priorHidden = legacyTestsOnMain(before, editorRoot);
        }
        boolean wasIncomplete = contentWasIncomplete(before, priorHidden, editorRoot, backendRootOf(challenge, before),
                typeOf(challenge), layoutOf(challenge), frontendKindOf(challenge));
        List<WorkspaceFile> studentFiles = before.stream().filter(file -> !isHiddenTestPath(file.path(), editorRoot))
                .toList();
        List<WorkspaceFile> resulting = resultingTemplate(studentFiles, input.command().files(), input.command().deletedPaths());
        List<String> actualHiddenDeletions = resolveActualHiddenDeletions(input.hiddenDeletions(), priorHidden);
        List<WorkspaceFile> hiddenResulting = resultingTemplate(priorHidden, input.hiddenFiles(), actualHiddenDeletions);
        List<WorkspaceFile> contentTests = buildContentTests(hiddenResulting, resulting, editorRoot);
        List<String> missing = new ArrayList<>(ChallengeTemplateContent.missing(editorRoot,
                backendRootOf(challenge, resulting), resulting, contentTests, typeOf(challenge), layoutOf(challenge),
                frontendKindOf(challenge)));
        if (missing.isEmpty()) {
            missing.addAll(readinessProblems(editorRoot, resulting, contentTests, typeOf(challenge),
                    layoutOf(challenge), challenge.getOrganizationId()));
        }
        if (!missing.isEmpty()) {
            throw new IncompleteChallengeContentException(missing);
        }
        // The folders decide where each suite lives: only they read the classes, so they run first and the contract
        // validates and settles exactly the block the save would store. The starter tests, their declaration and
        // their suites come from the add-component preview through the draft: the save adds none of its own.
        Optional<WorkspaceFile> derivedGrading = SuiteToComponentDerivation.derive(hiddenResulting)
                .map(content -> new WorkspaceFile(SuiteToComponentDerivation.GRADING_PATH, content));
        List<WorkspaceFile> gradedHidden = derivedGrading.map(file -> replacingPath(hiddenResulting, file))
                .orElse(hiddenResulting);
        // The grading contract runs last, on content the other gates already accept.
        Optional<WorkspaceFile> settledGrading = settledGradingFile(challenge, gradedHidden, priorHidden,
                resulting, editorRoot);
        List<WorkspaceFile> hiddenToWrite = settledGrading.map(file -> replacingPath(gradedHidden, file))
                .orElse(gradedHidden);
        bugFixPreviewSaveGuard.requireReady(challenge, resultingPreviewSnapshot(input, editorRoot),
                input.operationId());
        boolean hiddenBranchRequested = writeHiddenBranch(input.privateSnapshot(), priorHidden, resulting,
                input.hiddenFiles(), actualHiddenDeletions, editorRoot);
        boolean shouldWriteHiddenBranch = hiddenBranchRequested || settledGrading.isPresent()
                || derivedGrading.isPresent();
        List<WorkspaceFile> hiddenCommitFiles = shouldWriteHiddenBranch
                ? hiddenFilesToCommit(input.privateSnapshot(), before, priorHidden, resulting, hiddenToWrite,
                        input.hiddenFiles(), editorRoot)
                : List.of();
        // A save that touches only public files carries no private file, so the grading block read above is added
        // to the commit here instead of relying on the editor sending it.
        List<WorkspaceFile> filesToCommit = settledGrading.map(file -> replacingPath(hiddenCommitFiles, file))
                .or(() -> derivedGrading.map(file -> replacingPath(hiddenCommitFiles, file)))
                .orElse(hiddenCommitFiles);
        List<String> deletionsToCommit = shouldWriteHiddenBranch
                && !(input.privateSnapshot().fromLegacyBranch() && !priorHidden.isEmpty())
                ? actualHiddenDeletions : List.of();
        return new TemplateCommitPlan(input.command(), filesToCommit, deletionsToCommit, shouldWriteHiddenBranch,
                hiddenBranchRequested, wasIncomplete);
    }

    /**
     * Reads the composition of a tree, the document that says which components it has.
     * @param files the files of a branch
     * @return the composition, or null when the tree has none or it cannot be read
     */
    private static CompositionDocument compositionOf(List<WorkspaceFile> files) {
        return files.stream().filter(file -> CompositionDocument.PATH.equals(file.path()))
                .map(WorkspaceFile::content).filter(Objects::nonNull).findFirst()
                .map(WorkspaceService::parseComposition).orElse(null);
    }

    private static CompositionDocument parseComposition(String text) {
        try {
            return CompositionParser.parsePublic(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)).document();
        } catch (InvalidCompositionException unreadable) {
            return null;
        }
    }


    private TemplateCommitOutcome commitCompleteTemplate(GitProviderPort provider, GitCourseConfig courseConfig,
            PracticalChallengeEntity challenge, TemplateCommitPlan plan, TemplateRefMap observed,
            TemplateWriteLease lease, ProfessorIdentity identity) {
        String repositoryUrl = challenge.getRepositoryUrl();
        if (!provider.supportsPreparedRefUpdate()) {
            return commitCompleteTemplateLegacy(provider, courseConfig, challenge, plan, identity);
        }
        CommitResult hiddenResult = null;
        if (plan.writeHiddenBranch()) {
            CommitCommand hiddenCommand = new CommitCommand(HIDDEN_TESTS_BRANCH,
                    plan.mainCommand().message(), identity.githubUsername(),
                    identity.authorEmail(), plan.hiddenFilesToCommit(), plan.hiddenDeletionsToCommit());
            String baseRef = observed.contains(TESTS_REF) ? HIDDEN_TESTS_BRANCH : TEMPLATE_BRANCH;
            PreparedCommit prepared = provider.prepareCommit(courseConfig, repositoryUrl, baseRef, hiddenCommand);
            writeCoordinator.recordCandidate(lease, TESTS_REF, prepared.commitSha());
            writeCoordinator.renew(lease);
            hiddenResult = provider.updateRefCas(courseConfig, repositoryUrl, HIDDEN_TESTS_BRANCH,
                    observed.shaOrZero(TESTS_REF), prepared.commitSha());
        }
        PreparedCommit mainPrepared;
        try {
            mainPrepared = provider.prepareCommit(courseConfig, repositoryUrl, TEMPLATE_BRANCH,
                    plan.mainCommand());
        } catch (RuntimeException failure) {
            throw withHiddenPartial(hiddenResult, failure);
        }
        writeCoordinator.recordCandidate(lease, MAIN_REF, mainPrepared.commitSha());
        writeCoordinator.renew(lease);
        CommitResult result;
        try {
            result = provider.updateRefCas(courseConfig, repositoryUrl, TEMPLATE_BRANCH,
                    observed.shaOrZero(MAIN_REF), mainPrepared.commitSha());
        } catch (RuntimeException failure) {
            throw withHiddenPartial(hiddenResult, failure);
        }
        List<WorkspaceFile> mainReadback = provider.getRepositoryFiles(courseConfig, repositoryUrl,
                result.commitSha());
        validateTemplateReadback(mainReadback, EditorRootPath.resolve(properties));
        return new TemplateCommitOutcome(result, hiddenResult);
    }

    private TemplateCommitOutcome commitCompleteTemplateLegacy(GitProviderPort provider,
            GitCourseConfig courseConfig, PracticalChallengeEntity challenge, TemplateCommitPlan plan,
            ProfessorIdentity identity) {
        CommitResult hiddenResult = null;
        if (plan.writeHiddenBranch()) {
            provider.ensureBranch(courseConfig, challenge.getRepositoryUrl(), HIDDEN_TESTS_BRANCH, TEMPLATE_BRANCH);
            CommitCommand hiddenCommand = new CommitCommand(HIDDEN_TESTS_BRANCH,
                    plan.mainCommand().message(), identity.githubUsername(),
                    identity.authorEmail(), plan.hiddenFilesToCommit(), plan.hiddenDeletionsToCommit());
            hiddenResult = provider.commitBranch(courseConfig, challenge.getRepositoryUrl(), hiddenCommand);
        }
        CommitResult result;
        try {
            result = provider.commitCode(courseConfig, challenge.getRepositoryUrl(), plan.mainCommand());
        } catch (RuntimeException failure) {
            throw withHiddenPartial(hiddenResult, failure);
        }
        validateTemplateReadback(provider.getRepositoryFiles(courseConfig, challenge.getRepositoryUrl(),
                result.commitSha()), EditorRootPath.resolve(properties));
        return new TemplateCommitOutcome(result, hiddenResult);
    }

    private static RuntimeException withHiddenPartial(CommitResult hiddenResult, RuntimeException failure) {
        if (hiddenResult != null) {
            return new TemplateCommitIncompleteException(
                    "The tests branch was committed at " + hiddenResult.commitSha()
                            + " but the main branch commit failed; save the challenge again", failure);
        }
        return failure;
    }

    /**
     * Whether the files written by a template save change the refactoring starter identity.
     * @param challenge the challenge being authored
     * @param before the files currently on the main branch
     * @param after the files written on the main branch
     * @return true when the identity content differs
     */
    private boolean refactoringSourceChanged(PracticalChallengeEntity challenge, List<WorkspaceFile> before,
            List<WorkspaceFile> after) {
        return typeOf(challenge) == ChallengeType.REFACTORING
                && RefactoringSourceSet.identityChanged(layoutOf(challenge), before, after);
    }

    /**
     * Slots an authored project of the challenge language must fill. A challenge
     * without a catalog row falls back to the Java layout, the same tolerance
     * {@link #typeOf} applies: a stored row always carries a language.
     * @param challenge the challenge being authored
     * @return the layout declared by the toolchain of its language
     * @throws IllegalStateException if a stored language has no toolchain
     */
    private ProjectLayout layoutOf(PracticalChallengeEntity challenge) {
        ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity catalog = challenge.getChallengeType();
        ar.edu.utn.frc.tup.p4.entities.LanguageEntity language = catalog == null || catalog.getProfile() == null
                ? null
                : catalog.getProfile().getLanguage();
        if (language == null || language.getName() == null || language.getName().isBlank()) {
            return JavaProjectLayout.INSTANCE;
        }
        return ProgrammingLanguage.fromStoredName(language.getName())
                .map(ProgrammingLanguage::templateLanguage)
                .map(toolchains::layoutOf)
                .orElseThrow(() -> new IllegalStateException(
                        "No toolchain serves the stored language: " + language.getName()));
    }

    private static boolean contentWasIncomplete(List<WorkspaceFile> before, List<WorkspaceFile> priorHidden,
            String editorRoot, String backendRoot, ChallengeType type, ProjectLayout layout,
            FrontendKind frontendKind) {
        List<WorkspaceFile> completeness = java.util.stream.Stream.concat(priorHidden.stream(),
                legacyPrivateTests(before, editorRoot).stream()).toList();
        return !ChallengeTemplateContent.missing(editorRoot, backendRoot, before, completeness, type, layout,
                frontendKind).isEmpty();
    }

    private static List<String> resolveActualHiddenDeletions(List<String> hiddenDeletions,
            List<WorkspaceFile> privateFiles) {
        if (privateFiles.isEmpty()) {
            return hiddenDeletions;
        }
        return hiddenDeletions.stream().filter(path -> privateFiles.stream()
                .anyMatch(file -> path.equals(file.path()))).toList();
    }

    private static List<WorkspaceFile> buildContentTests(List<WorkspaceFile> hiddenResulting,
            List<WorkspaceFile> resulting, String editorRoot) {
        List<WorkspaceFile> contentTests = new ArrayList<>(hiddenResulting);
        contentTests.addAll(hiddenResulting.stream().map(file -> new WorkspaceFile(
                ChallengeTemplateContent.toTestsBranchPath(editorRoot, file.path()), file.content())).toList());
        contentTests.addAll(legacyPublicTests(resulting, editorRoot));
        contentTests.addAll(legacyPrivateTests(resulting, editorRoot));
        return contentTests;
    }

    private static List<WorkspaceFile> resultingPreviewSnapshot(TemplateCommitInput input, String editorRoot) {
        List<WorkspaceFile> priorHidden = input.privateSnapshot().files().isEmpty()
                ? legacyTestsOnMain(input.before(), editorRoot) : input.privateSnapshot().files();
        List<WorkspaceFile> main = resultingTemplate(input.before().stream()
                .filter(file -> !isHiddenTestPath(file.path(), editorRoot)).toList(),
                input.command().files(), input.command().deletedPaths());
        List<WorkspaceFile> hidden = resultingTemplate(priorHidden, input.hiddenFiles(),
                resolveActualHiddenDeletions(input.hiddenDeletions(), priorHidden));
        return previewSnapshot(main, hidden, editorRoot);
    }

    private static List<WorkspaceFile> previewSnapshot(List<WorkspaceFile> mainFiles,
            List<WorkspaceFile> hiddenFiles, String editorRoot) {
        List<WorkspaceFile> snapshot = new ArrayList<>(mainFiles.stream()
                .filter(file -> !isHiddenTestPath(file.path(), editorRoot)).toList());
        snapshot.addAll(hiddenFiles.stream().map(file -> new WorkspaceFile(
                ChallengeTemplateContent.toEditorPath(editorRoot, file.path()), file.content())).toList());
        return snapshot;
    }

    private static boolean writeHiddenBranch(PrivateTestFiles privateSnapshot, List<WorkspaceFile> priorHidden,
            List<WorkspaceFile> resulting, List<WorkspaceFile> hiddenFiles, List<String> actualHiddenDeletions,
            String editorRoot) {
        return privateSnapshot.fromLegacyBranch()
                || (privateSnapshot.files().isEmpty() && !priorHidden.isEmpty())
                || !hiddenFiles.isEmpty()
                || !actualHiddenDeletions.isEmpty()
                || !legacyPublicTests(resulting, editorRoot).isEmpty();
    }

    private static List<WorkspaceFile> hiddenFilesToCommit(PrivateTestFiles privateSnapshot,
            List<WorkspaceFile> before, List<WorkspaceFile> priorHidden, List<WorkspaceFile> resulting,
            List<WorkspaceFile> hiddenResulting, List<WorkspaceFile> hiddenFiles, String editorRoot) {
        if (privateSnapshot.fromLegacyBranch() || privateSnapshot.files().isEmpty() || priorHidden.isEmpty()) {
            return hiddenResulting.stream().map(file -> new WorkspaceFile(
                    ensureTestsWrapper(ChallengeTemplateContent.toTestsBranchPath(editorRoot, file.path())),
                    file.content())).toList();
        }
        if (hiddenFiles.isEmpty() && (!legacyPublicTests(before, editorRoot).isEmpty()
                || !legacyPublicTests(resulting, editorRoot).isEmpty())) {
            return legacyPublicTests(resulting, editorRoot).stream().map(file -> new WorkspaceFile(
                    ensureTestsWrapper(file.path()), file.content())).toList();
        }
        return hiddenFiles;
    }

    /**
     * Reads private test files from the canonical branch and falls back only to
     * the historical singular branch. Missing both branches is an empty first
     * authoring state; all callers still write exclusively to {@code tests}.
     *
     * @param provider Git provider used to read template branches
     * @param courseConfig course-specific Git configuration
     * @param repositoryUrl challenge repository URL
     * @param observed complete branch map the editor observed
     * @return private test files and whether they came from the legacy branch
     */
    private PrivateTestFiles observedPrivateTestFiles(GitProviderPort provider, GitCourseConfig courseConfig,
            String repositoryUrl, TemplateRefMap observed) {
        String editorRoot = EditorRootPath.resolve(properties);
        String testsSha = observed.sha(TESTS_REF).orElse(null);
        if (testsSha != null) {
            return new PrivateTestFiles(filterPrivateTests(provider.getRepositoryFiles(courseConfig,
                    repositoryUrl, testsSha), editorRoot), false);
        }
        String legacySha = observed.sha("refs/heads/test").orElse(null);
        if (legacySha != null) {
            return new PrivateTestFiles(filterPrivateTests(provider.getRepositoryFiles(courseConfig,
                    repositoryUrl, legacySha), editorRoot), true);
        }
        return new PrivateTestFiles(List.of(), false);
    }

    private List<WorkspaceFile> filterPrivateTests(List<WorkspaceFile> files, String editorRoot) {
        return files.stream()
                .filter(file -> isSandboxTestsPath(file.path(), editorRoot)
                        || GRADING_FILE_NAME.equals(file.path()))
                .map(file -> GRADING_FILE_NAME.equals(file.path())
                        ? new WorkspaceFile(ChallengeTemplateContent.GRADING_FILE, file.content()) : file)
                .toList();
    }

    private PrivateTestFiles privateTestFiles(GitProviderPort provider, GitCourseConfig courseConfig,
            String repositoryUrl) {
        String editorRoot = EditorRootPath.resolve(properties);
        try {
            return new PrivateTestFiles(provider.getRepositoryFiles(courseConfig, repositoryUrl, HIDDEN_TESTS_BRANCH)
                    .stream().filter(file -> isSandboxTestsPath(file.path(), editorRoot)
                            || GRADING_FILE_NAME.equals(file.path()))
                    .map(file -> GRADING_FILE_NAME.equals(file.path())
                            ? new WorkspaceFile(ChallengeTemplateContent.GRADING_FILE, file.content()) : file)
                    .toList(), false);
        } catch (ProviderNotFoundException missingCanonical) {
            try {
                return new PrivateTestFiles(provider.getRepositoryFiles(courseConfig, repositoryUrl,
                        LEGACY_HIDDEN_TESTS_BRANCH).stream()
                        .filter(file -> isSandboxTestsPath(file.path(), editorRoot)
                                || GRADING_FILE_NAME.equals(file.path()))
                        .map(file -> GRADING_FILE_NAME.equals(file.path())
                                ? new WorkspaceFile(ChallengeTemplateContent.GRADING_FILE, file.content()) : file)
                        .toList(), true);
            } catch (ProviderNotFoundException missingLegacy) {
                return new PrivateTestFiles(List.of(), false);
            }
        }
    }

    private record PrivateTestFiles(List<WorkspaceFile> files, boolean fromLegacyBranch) {
    }

    static boolean isHiddenTestPath(String path, String editorRoot) {
        if (path == null) {
            return false;
        }
        String normalized = path.replace('\\', '/');
        String root = editorRoot == null || editorRoot.isBlank() && normalized.startsWith(LEGACY_EDITOR_ROOT + "/")
                ? (normalized.startsWith(LEGACY_EDITOR_ROOT + "/") ? LEGACY_EDITOR_ROOT : "") : editorRoot;
        String prefix = root == null || root.isBlank() ? "" : root + "/";
        String testsWrapper = prefix + ChallengeTemplateContent.TESTS_DIRECTORY + "/";
        boolean legacyPublic = !root.isBlank() && normalized.startsWith(testsWrapper + "public/");
        return normalized.startsWith(TESTS_BRANCH_WRAPPER)
                || normalized.startsWith(testsWrapper) && !legacyPublic
                || normalized.equals(prefix + GRADING_FILE_NAME)
                || normalized.startsWith(prefix + ChallengeTemplateContent.TESTS_DIRECTORY
                        + LEGACY_PRIVATE_TESTS_SEGMENT)
                || normalized.startsWith(prefix + "src/test/java/ar/edu/utn/hidden/");
    }

    private static boolean isSandboxTestsPath(String path, String editorRoot) {
        if (path == null) {
            return false;
        }
        String normalized = path.replace('\\', '/');
        if (normalized.startsWith(ChallengeTemplateContent.TESTS_DIRECTORY + "/")) {
            return true;
        }
        String root = editorRoot == null || editorRoot.isBlank() && normalized.startsWith(LEGACY_EDITOR_ROOT + "/")
                ? (normalized.startsWith(LEGACY_EDITOR_ROOT + "/") ? LEGACY_EDITOR_ROOT : "") : editorRoot;
        String prefix = root == null || root.isBlank() ? "" : root + "/";
        String wrapper = prefix + ChallengeTemplateContent.TESTS_DIRECTORY + "/";
        return normalized.startsWith(TESTS_BRANCH_WRAPPER)
                || normalized.startsWith(wrapper) && !normalized.startsWith(wrapper + "public/");
    }

    /**
     * Tells whether a path must never appear on the public main branch: hidden tests, the grading descriptor and
     * the reference material of the tests wrapper.
     * @param path the repository relative path
     * @param editorRoot the folder the editor works in, empty for the root
     * @return true for a protected path
     */
    public static boolean isPrivateTemplatePath(String path, String editorRoot) {
        return path != null && (isHiddenTestPath(path, editorRoot)
                || GRADING_FILE_NAME.equals(path) || "template/grading.yml".equals(path));
    }

    /**
     * Tells whether a file of a generated template is private content that must stay out of the student tree,
     * resolved against the editor root of this deployment. It is the same policy the template sanitizer applies,
     * exposed so the provisioning does not duplicate it.
     * @param path the repository relative path
     * @return true for a protected path
     */
    public boolean isProtectedTemplatePath(String path) {
        return isPrivateTemplatePath(path, EditorRootPath.resolve(properties));
    }

    private void validateTemplateReadback(List<WorkspaceFile> files, String editorRoot) {
        List<String> protectedPaths = files.stream().map(WorkspaceFile::path)
                .filter(path -> isPrivateTemplatePath(path, editorRoot))
                .toList();
        if (!protectedPaths.isEmpty()) {
            throw new WorkspaceNotConfiguredException(
                    "The main template branch contains protected paths: " + protectedPaths);
        }
    }

    static String hiddenTestBranchPath(String path, String editorRoot) {
        String normalized = path.replace('\\', '/');
        String root = editorRoot == null || editorRoot.isBlank() && normalized.startsWith(LEGACY_EDITOR_ROOT + "/")
                ? (normalized.startsWith(LEGACY_EDITOR_ROOT + "/") ? LEGACY_EDITOR_ROOT : "") : editorRoot;
        String prefix = root == null || root.isBlank() ? "" : root + "/";
        String legacyPrivate = prefix + ChallengeTemplateContent.TESTS_DIRECTORY + LEGACY_PRIVATE_TESTS_SEGMENT;
        if (normalized.startsWith(legacyPrivate)) {
            return ChallengeTemplateContent.HIDDEN_JAVA_TESTS_DIRECTORY + "/"
                    + normalized.substring(legacyPrivate.length());
        }
        String testsWrapper = prefix + ChallengeTemplateContent.TESTS_DIRECTORY + "/";
        if (normalized.startsWith(testsWrapper)) {
            return normalized.substring(prefix.length());
        }
        if (normalized.equals(prefix + GRADING_FILE_NAME)) {
            return ChallengeTemplateContent.GRADING_FILE;
        }
        if (normalized.startsWith(TESTS_BRANCH_WRAPPER)) {
            return normalized;
        }
        String unwrappedHidden = prefix + "src/test/java/ar/edu/utn/hidden/";
        if (normalized.startsWith(unwrappedHidden)) {
            return ChallengeTemplateContent.HIDDEN_JAVA_TESTS_DIRECTORY + "/"
                    + normalized.substring(unwrappedHidden.length());
        }
        return normalized;
    }

    private static List<WorkspaceFile> legacyTestsOnMain(List<WorkspaceFile> files, String editorRoot) {
        return files.stream().filter(file -> isHiddenTestPath(file.path(), editorRoot))
                .map(file -> new WorkspaceFile(hiddenTestBranchPath(file.path(), editorRoot), file.content()))
                .toList();
    }

    private static List<String> legacyPrivatePathsOnMain(List<WorkspaceFile> files, String editorRoot) {
        return files.stream().map(WorkspaceFile::path).filter(path -> isHiddenTestPath(path, editorRoot)).toList();
    }

    private static boolean containsPath(List<WorkspaceFile> files, String path) {
        return files.stream().anyMatch(file -> path.equals(file.path()));
    }

    private void validateStudentFiles(List<WorkspaceFile> files) {
        String editorRoot = EditorRootPath.resolve(properties);
        if (files.stream().anyMatch(file -> isHiddenTestPath(file.path(), editorRoot))) {
            throw new InvalidWorkspacePathException("Student workspaces cannot write private test paths");
        }
    }

    private static boolean isLegacyTemplate(List<WorkspaceFile> files, String editorRoot) {
        String root = ChallengeTemplateContent.legacyEditorRoot(editorRoot, files);
        String statement = ChallengeTemplateContent.path(root, ChallengeTemplateContent.STATEMENT_FILE);
        String starter = ChallengeTemplateContent.path(root, "starter/");
        return files.stream().anyMatch(file -> file.path() != null
                && (statement.equals(file.path()) || file.path().startsWith(starter)));
    }

    private static List<WorkspaceFile> legacyPrivateTests(List<WorkspaceFile> files, String editorRoot) {
        String legacyRoot = ChallengeTemplateContent.path(
                ChallengeTemplateContent.legacyEditorRoot(editorRoot, files),
                ChallengeTemplateContent.TESTS_DIRECTORY);
        return files.stream().filter(file -> file.path() != null
                && file.path().replace('\\', '/').startsWith(legacyRoot + LEGACY_PRIVATE_TESTS_SEGMENT))
                .map(file -> new WorkspaceFile(ChallengeTemplateContent.HIDDEN_JAVA_TESTS_DIRECTORY + "/"
                        + file.path().replace('\\', '/').substring(
                                legacyRoot.length() + LEGACY_PRIVATE_TESTS_SEGMENT.length()),
                        file.content()))
                .toList();
    }

    private static List<WorkspaceFile> legacyPublicTests(List<WorkspaceFile> files, String editorRoot) {
        String root = ChallengeTemplateContent.legacyEditorRoot(editorRoot, files);
        String publicPrefix = ChallengeTemplateContent.path(root, "tests/public/");
        return files.stream().filter(file -> file.path() != null && file.path().startsWith(publicPrefix))
                .map(file -> new WorkspaceFile(file.path().substring(root.length() + 1), file.content())).toList();
    }

    private static String ensureTestsWrapper(String path) {
        return path.startsWith(TESTS_BRANCH_WRAPPER) ? path : TESTS_BRANCH_WRAPPER + path;
    }

    /**
     * Replaces the file with the given path, or appends it when the commit does
     * not carry it yet, so a derived file is never duplicated.
     * @param files the files of the commit
     * @param replacement the derived file
     * @return the files the commit carries
     */
    private static List<WorkspaceFile> replacingPath(List<WorkspaceFile> files, WorkspaceFile replacement) {
        List<WorkspaceFile> merged = new ArrayList<>();
        for (WorkspaceFile file : files) {
            if (!replacement.path().equals(file.path())) {
                merged.add(file);
            }
        }
        merged.add(replacement);
        return List.copyOf(merged);
    }

    /**
     * Builds the tree the commit would produce: the files the branch already
     * has, minus the paths the commit removes, with the files of the request
     * overwriting them by path.
     * @param before the files the branch already has
     * @param committed the files of the request
     * @param deletedPaths the paths the commit removes
     * @return the resulting files
     */
    private static List<WorkspaceFile> resultingTemplate(List<WorkspaceFile> before, List<WorkspaceFile> committed,
            List<String> deletedPaths) {
        Map<String, WorkspaceFile> byPath = new LinkedHashMap<>();
        for (WorkspaceFile file : before) {
            byPath.put(file.path(), file);
        }
        for (String deleted : deletedPaths) {
            byPath.remove(deleted);
        }
        for (WorkspaceFile file : committed) {
            byPath.put(file.path(), file);
        }
        return List.copyOf(byPath.values());
    }

    /**
     * Reports the readiness of the authoring content of a challenge: the
     * professor reads it to see what is left, the publisher before releasing.
     * While PROVISIONING, content is incomplete for every caller.
     * FAILED is a conflict for the professor, who needs the retry action.
     * @param challengeId the challenge id
     * @param callerId the id of the caller
     * @param serviceCaller whether the caller is another microservice; for it a challenge whose template
     *        repository is not READY is answered as an incomplete content, never as a conflict
     * @return whether the content is complete and which pieces are missing
     */
    public ChallengeContentStatus contentStatus(String challengeId, String callerId, boolean serviceCaller) {
        PracticalChallengeEntity challenge = serviceCaller
                ? loadChallenge(challengeId)
                : loadVisibleChallenge(challengeId, callerId);
        if (serviceCaller && !challenge.isReady()) {
            return new ChallengeContentStatus(false, List.of(TEMPLATE_REPOSITORY_NOT_READY));
        }
        if (challenge.getProvisioningStatus() == ProvisioningStatus.PROVISIONING) {
            return new ChallengeContentStatus(false, List.of(TEMPLATE_REPOSITORY_NOT_READY));
        }
        provisioningGuard.requireReady(challenge);
        GitCourseConfig courseConfig = templateConfig(challenge.getOrganizationId());
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        List<WorkspaceFile> files = reachingProvider("contentStatus", challengeId, courseConfig.providerType(),
                () -> retryPolicy.execute(
                        () -> provider.getFiles(courseConfig, challenge.getRepositoryUrl(), TEMPLATE_BRANCH, true)));
        List<WorkspaceFile> hidden = reachingProvider("contentStatus-hidden-tests", challengeId,
                courseConfig.providerType(), () -> retryPolicy.execute(
                        () -> privateTestFiles(provider, courseConfig, challenge.getRepositoryUrl()).files()));
        List<WorkspaceFile> completenessFiles = new ArrayList<>(hidden);
        completenessFiles.addAll(hidden.stream().map(file -> new WorkspaceFile(
                ChallengeTemplateContent.toEditorPath(EditorRootPath.resolve(properties), file.path()),
                file.content())).toList());
        completenessFiles.addAll(legacyPublicTests(files, EditorRootPath.resolve(properties)));
        completenessFiles.addAll(legacyPrivateTests(files, EditorRootPath.resolve(properties)));
        String editorRoot = EditorRootPath.resolve(properties);
        List<String> missing = new ArrayList<>(ChallengeTemplateContent.missing(
                editorRoot, backendRootOf(challenge, files), files, completenessFiles, typeOf(challenge),
                layoutOf(challenge), frontendKindOf(challenge)));
        if (missing.isEmpty()) {
            missing.addAll(readinessProblems(editorRoot, files, completenessFiles, typeOf(challenge),
                    layoutOf(challenge), challenge.getOrganizationId()));
        }
        if (missing.isEmpty()) {
            missing.addAll(gradingContractProblems(challenge, hidden, files, editorRoot));
        }
        if (missing.isEmpty()) {
            bugFixPreviewSaveGuard.problem(challenge, previewSnapshot(files, hidden, editorRoot))
                    .ifPresent(code -> missing.add(code.legacySlug()));
        }
        return new ChallengeContentStatus(missing.isEmpty(), missing);
    }

    /**
     * Checks the content a save would produce against the grading contract and settles the {@code suite_to_component}
     * block when the composition determines it. Outside {@code GradingContractMode.ON} a problem is only logged: it
     * must not reject a save the platform used to accept.
     * @param challenge the challenge being authored
     * @param hiddenResulting the tests branch files the save would leave
     * @param priorHidden the tests branch files before the save
     * @param resulting the main branch files the save would leave
     * @param editorRoot the editor root
     * @return the descriptor to write instead of the one the save carries, empty when it stays as it is
     * @throws IncompleteChallengeContentException when the contract rejects the content
     */
    private Optional<WorkspaceFile> settledGradingFile(PracticalChallengeEntity challenge,
            List<WorkspaceFile> hiddenResulting, List<WorkspaceFile> priorHidden, List<WorkspaceFile> resulting,
            String editorRoot) {
        if (gradingContract == null) {
            return Optional.empty();
        }
        GradingContractValidator.Verdict verdict = gradingContract.evaluate(gradingSubject(challenge,
                hiddenResulting, GradingContractService.contentOf(priorHidden, ChallengeTemplateContent.GRADING_FILE),
                resulting, editorRoot), GradingContractValidator.Mode.NORMALIZE);
        if (!verdict.satisfied()) {
            if (gradingContract.enforces()) {
                throw new IncompleteChallengeContentException(verdict.missingPieces());
            }
            LOG.warn("GRADING_CONTRACT_UNMET challenge={} problems={}", challenge.getId(),
                    verdict.problems().stream().map(GradingContractProblem::code).toList());
        }
        return verdict.rewrite().map(text -> new WorkspaceFile(ChallengeTemplateContent.GRADING_FILE, text));
    }

    /**
     * Lists how the stored content breaks the grading contract, without writing anything. Outside
     * {@code GradingContractMode.ON} the problems are only logged, so they never change the readiness.
     * @param challenge the challenge
     * @param hidden the tests branch files
     * @param main the main branch files
     * @param editorRoot the editor root
     * @return the problems, as lines of the missing pieces
     */
    private List<String> gradingContractProblems(PracticalChallengeEntity challenge, List<WorkspaceFile> hidden,
            List<WorkspaceFile> main, String editorRoot) {
        if (gradingContract == null) {
            return List.of();
        }
        String current = GradingContractService.contentOf(hidden, ChallengeTemplateContent.GRADING_FILE);
        GradingContractValidator.Verdict verdict = gradingContract.evaluate(
                gradingSubject(challenge, hidden, current, main, editorRoot), GradingContractValidator.Mode.VERIFY);
        if (verdict.satisfied()) {
            return List.of();
        }
        if (gradingContract.enforces()) {
            return verdict.missingPieces();
        }
        LOG.warn("GRADING_CONTRACT_UNMET challenge={} problems={}", challenge.getId(),
                verdict.problems().stream().map(GradingContractProblem::code).toList());
        return List.of();
    }

    private static GradingContractService.Subject gradingSubject(PracticalChallengeEntity challenge,
            List<WorkspaceFile> hidden, String previousGrading, List<WorkspaceFile> main, String editorRoot) {
        return new GradingContractService.Subject(AttemptStackLanguage.ofChallenge(challenge), challenge.getStackId(),
                GradingContractService.contentOf(hidden, ChallengeTemplateContent.GRADING_FILE), previousGrading,
                GradingContractService.contentOf(hidden, EvaluationDocument.PATH),
                GradingContractService.contentOf(main, ChallengeTemplateContent.path(editorRoot,
                        CompositionDocument.PATH)),
                derivedMappingOf(hidden));
    }

    /**
     * The block the hidden test folders give, so the contract decides with it instead of the weaker rule of one
     * selected component. A refusal is already raised earlier by the save, so here it only leaves the contract
     * deciding alone.
     * @param hidden the private files the save would leave
     * @return the derived map; empty when no suite resolves or the folders refuse it
     */
    private static Map<String, String> derivedMappingOf(List<WorkspaceFile> hidden) {
        try {
            return SuiteToComponentDerivation.mapping(hidden).orElseGet(Map::of);
        } catch (GradingSuiteMappingException refused) {
            return Map.of();
        }
    }

    // Runs the checks that need more than reading the answer key, for example running the reference of an
    // SQL exercise. They only run once the key is well formed, so they have a key to check.
    private List<String> readinessProblems(String editorRoot, List<WorkspaceFile> mainFiles,
            List<WorkspaceFile> hiddenFiles, ChallengeType type, ProjectLayout layout, UUID organizationId) {
        if (type == null || !type.isInline() || keyReadiness.stream().noneMatch(check -> check.appliesTo(type))) {
            return List.of();
        }
        Optional<String> yaml = InlineTemplateContent.answerKeyContent(editorRoot, mainFiles, hiddenFiles);
        if (yaml.isEmpty()) {
            return List.of();
        }
        AnswerKey key = AnswerKeyParser.parse(yaml.get(), layout.mainSource());
        return keyReadiness.stream().filter(check -> check.appliesTo(type))
                .flatMap(check -> check.problems(key, organizationId).stream())
                .map(problem -> AnswerKey.PATH + ": " + problem).toList();
    }

    /**
     * Resolves the challenge type of a challenge from the id of its type row,
     * so the lazy association is never initialized.
     * @param challenge the challenge
     * @return its type, null when the row is absent or unknown
     */
    private static ChallengeType typeOf(PracticalChallengeEntity challenge) {
        return challenge.getChallengeType() == null ? null
                : PracticalChallengeCatalog.typeOfId(challenge.getChallengeType().getId()).orElse(null);
    }

    private static FrontendKind frontendKindOf(PracticalChallengeEntity challenge) {
        return challenge.getChallengeType() == null || challenge.getChallengeType().getFrontendKind() == null
                ? FrontendKind.NONE : challenge.getChallengeType().getFrontendKind();
    }

    /**
     * Reads the content an inline challenge is solved with: the main branch at
     * the challenge version and the hidden branch at its tests version, or at
     * their heads when no version was recorded. No owner check applies: the
     * platform reads it to start an attempt, never on behalf of a caller.
     * @param challengeId the challenge id
     * @return the main commit read and the files of both branches
     */
    public InlineTemplateSnapshot readInlineTemplate(String challengeId) {
        return readInlineTemplate(challengeId, null, null);
    }

    /**
     * Reads immutable source and test commits for a baseline or evaluation.
     * @param challengeId challenge identifier
     * @param templateSha pinned source commit, or null for the current template
     * @param testsSha pinned tests commit, or null for the current tests
     * @return the source and test files at the requested commits
     */
    public InlineTemplateSnapshot readInlineTemplate(String challengeId, String templateSha, String testsSha) {
        PracticalChallengeEntity challenge = loadChallenge(challengeId);
        provisioningGuard.requireReady(challenge);
        GitCourseConfig courseConfig = templateConfig(challenge.getOrganizationId());
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        String mainRef = isPresent(templateSha) ? templateSha : isPresent(challenge.getVersionCommitSha())
                ? challenge.getVersionCommitSha() : TEMPLATE_BRANCH;
        String testsRef = isPresent(testsSha) ? testsSha : isPresent(challenge.getTestsVersionCommitSha())
                ? challenge.getTestsVersionCommitSha() : HIDDEN_TESTS_BRANCH;
        // The catalog is fetched in its own query: this read runs outside a session, so the lazy type of
        // the loaded challenge cannot be followed. A challenge without a catalog row reads Java's source.
        String mainSource = challengeRepository.findByIdWithType(challengeId).map(this::layoutOf)
                .orElse(JavaProjectLayout.INSTANCE).mainSource();
        return reachingProvider("readInlineTemplate", challengeId, courseConfig.providerType(),
                () -> retryPolicy.execute(() -> new InlineTemplateSnapshot(mainRef, testsRef,
                        provider.getRepositoryFiles(courseConfig, challenge.getRepositoryUrl(), mainRef),
                        provider.getRepositoryFiles(courseConfig, challenge.getRepositoryUrl(), testsRef),
                        mainSource)));
    }

    /**
     * Tells whether the authoring content of a challenge is complete, under the rule
     * {@link #contentStatus} applies to the service caller. The pool draw uses it to skip
     * variant rows whose content is still missing.
     * @param challengeId the challenge id
     * @return whether the challenge content is complete
     */
    public boolean isContentComplete(String challengeId) {
        return contentStatus(challengeId, null, true).complete();
    }

    /**
     * Resolves what a challenge declares about its template, from its catalog row.
     * @param challenge the challenge
     * @return the language, type, layout and editor root the template is checked against
     */
    public TemplateContentFacts contentFacts(PracticalChallengeEntity challenge) {
        ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity catalog = challenge.getChallengeType();
        ar.edu.utn.frc.tup.p4.entities.LanguageEntity stored = catalog == null || catalog.getProfile() == null
                ? null : catalog.getProfile().getLanguage();
        ProgrammingLanguage language = stored == null || stored.getName() == null ? null
                : ProgrammingLanguage.fromStoredName(stored.getName()).orElse(null);
        boolean enabled = language == null || toolchains.isEnabled(language.templateLanguage());
        return new TemplateContentFacts(language, typeOf(challenge), frontendKindOf(challenge),
                enabled ? layoutOf(challenge) : JavaProjectLayout.INSTANCE, EditorRootPath.resolve(properties),
                enabled, challenge.getCompositionVersion() != null, challenge.getStackId());
    }

    /**
     * Lists the pieces the layout of the challenge requires that the exact commits lack. It reuses the completeness
     * rule of {@link #contentStatus} and, unlike it, runs no key readiness check and no guard that could execute the
     * reference: it only reads the repository.
     * @param challenge the challenge
     * @param mainSha the main commit
     * @param testsSha the tests commit, null when the branch does not exist
     * @return the missing pieces, empty when the content is complete
     */
    public List<String> missingContentAt(PracticalChallengeEntity challenge, String mainSha, String testsSha) {
        GitCourseConfig courseConfig = templateConfig(challenge.getOrganizationId());
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        Map<String, String> branches = new LinkedHashMap<>();
        branches.put(MAIN_REF, mainSha);
        if (isPresent(testsSha)) {
            branches.put(TESTS_REF, testsSha);
        }
        TemplateRefMap observed = new TemplateRefMap(branches);
        List<WorkspaceFile> files = observedMainFiles(provider, courseConfig, challenge.getRepositoryUrl(), observed);
        List<WorkspaceFile> hidden = provider.supportsPreparedRefUpdate()
                ? observedPrivateTestFiles(provider, courseConfig, challenge.getRepositoryUrl(), observed).files()
                : privateTestFiles(provider, courseConfig, challenge.getRepositoryUrl()).files();
        return missingContentFrom(challenge, files, hidden);
    }

    /**
     * Lists the pieces the layout of the challenge requires that a template lacks, from the files of both branches
     * instead of from the provider. It is the same completeness rule as {@link #missingContentAt}, for a template that
     * is not in the provider yet, such as the one a push would produce.
     * @param challenge the challenge
     * @param mainFiles the text files of the public branch
     * @param testsBranchFiles the text files of the private branch, empty when it does not exist
     * @return the missing pieces, empty when the content is complete
     */
    public List<String> missingContentOf(PracticalChallengeEntity challenge, List<WorkspaceFile> mainFiles,
            List<WorkspaceFile> testsBranchFiles) {
        List<WorkspaceFile> hidden = filterPrivateTests(testsBranchFiles, EditorRootPath.resolve(properties));
        List<String> missing = new ArrayList<>(missingContentFrom(challenge, mainFiles, hidden));
        SuiteToComponentDerivation.pushProblem(hidden).ifPresent(missing::add);
        return List.copyOf(missing);
    }

    private List<String> missingContentFrom(PracticalChallengeEntity challenge, List<WorkspaceFile> files,
            List<WorkspaceFile> hidden) {
        String editorRoot = EditorRootPath.resolve(properties);
        List<WorkspaceFile> completenessFiles = new ArrayList<>(hidden);
        completenessFiles.addAll(hidden.stream().map(file -> new WorkspaceFile(
                ChallengeTemplateContent.toEditorPath(editorRoot, file.path()), file.content())).toList());
        completenessFiles.addAll(legacyPublicTests(files, editorRoot));
        completenessFiles.addAll(legacyPrivateTests(files, editorRoot));
        return ChallengeTemplateContent.missing(editorRoot, backendRootOf(challenge, files), files,
                completenessFiles, typeOf(challenge), layoutOf(challenge), frontendKindOf(challenge));
    }

    /**
     * Loads a challenge the caller may edit, concealing other organizations
     * and challenges like every authoring read. It replaces the former
     * creator-only rule: the cohort policy decides, so an assigned teacher,
     * a coordinator and the platform administrator edit the same challenge.
     * @param challengeId the challenge id
     * @param callerId the id of the calling caller
     * @return the challenge
     */
    public PracticalChallengeEntity requireOwnedChallenge(String challengeId, String callerId) {
        return loadEditableChallenge(challengeId, callerId);
    }

    /**
     * Gives the validation module the provider and configuration that read the template repositories.
     * @param organizationId persisted organization of the challenge
     * @return the provider and its configuration without credentials
     */
    public TemplateRepositoryAccess templateRepositoryAccess(UUID organizationId) {
        GitCourseConfig courseConfig = templateConfig(organizationId);
        return new TemplateRepositoryAccess(providerFactory.getProvider(courseConfig.providerType()), courseConfig);
    }

    /**
     * Backup existence check for Motor: whether a challenge's authoring
     * content is complete, reusing the same completeness rule
     * {@link #contentStatus} and {@link #commitCompleteTemplate} already
     * share, with only the boolean answer and none of the missing-pieces
     * detail. It exists for when the {@code PracticalContentPersisted}
     * event is lost, so only the calling service reaches it: it never
     * carries a caller identity of its own to check ownership against.
     * For a pool base, the answer is true when the base or one of its eligible variant rows
     * is complete, because Motor opens the attempt on the variant the draw picks.
     * @param challengeId the challenge id
     * @return whether the challenge content is complete
     */
    public boolean contentExists(String challengeId) {
        if (isContentComplete(challengeId)) {
            return true;
        }
        PracticalChallengeEntity base = loadChallenge(challengeId);
        if (!base.isPoolBase() || base.getCourseCohortId() == null || base.getChallengeType() == null) {
            return false;
        }
        // A pool is complete when the base or one of the variants a student can be drawn to is complete.
        return challengeRepository.findPoolCandidates(base.motorChallengeId(), base.getCourseCohortId(),
                        base.getChallengeType().getId(), ProvisioningStatus.READY, base.getOrganizationId()).stream()
                .filter(variant -> !variant.getId().equals(base.getId()))
                .anyMatch(variant -> isContentComplete(variant.getId()));
    }

    /**
     * Reads the test files (public and reserved) of a challenge's template
     * repository, server side, for the evaluation flows. Unlike
     * {@link #getTemplateFiles}, it applies no owner check: the engine and the
     * sandbox read the secret suite on behalf of the platform, never of the
     * student, so no professor id is available or required. The test cases are
     * not persisted in the database: the template repository is their single
     * store.
     * @param challengeId the challenge id
     * @return the files under the editor root's tests tree
     */
    public List<WorkspaceFile> getTemplateTestFiles(String challengeId) {
        return localTemplateTestFiles(challengeId, JavaProjectLayout.INSTANCE);
    }

    /**
     * Reads a local suite using the already-resolved evaluation language, without lazy catalog navigation.
     * @param challengeId challenge identifier
     * @param language authoritative language from the evaluation profile
     * @return visible and hidden instructor files for the selected layout
     */
    public List<WorkspaceFile> getLocalTemplateTestFiles(String challengeId, ProgrammingLanguage language) {
        return localTemplateTestFiles(challengeId, toolchains.layoutOf(language));
    }

    private List<WorkspaceFile> localTemplateTestFiles(String challengeId, ProjectLayout layout) {
        PracticalChallengeEntity challenge = loadChallenge(challengeId);
        provisioningGuard.requireReady(challenge);
        GitCourseConfig courseConfig = templateConfig(challenge.getOrganizationId());
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        String testsRoot = ChallengeTemplateContent.path(EditorRootPath.resolve(properties),
                ChallengeTemplateContent.TESTS_DIRECTORY);
        boolean nodeLayout = layout.equals(ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout.INSTANCE)
                || layout.equals(ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout.INSTANCE);
        String visibleRoot = ChallengeTemplateContent.path(EditorRootPath.resolve(properties),
                layout.visibleTestsDirectory()) + "/";
        List<WorkspaceFile> files = reachingProvider("getTemplateTestFiles", challengeId,
                courseConfig.providerType(), () -> retryPolicy.execute(() -> {
                     List<WorkspaceFile> mainFiles = provider.getFiles(
                             courseConfig, challenge.getRepositoryUrl(), TEMPLATE_BRANCH, true);
                    List<WorkspaceFile> hidden = privateTestFiles(provider, courseConfig,
                            challenge.getRepositoryUrl()).files();
                    List<WorkspaceFile> legacyTests = mainFiles.stream().filter(file -> file.path() != null
                             && (file.path().replace('\\', '/').startsWith(testsRoot + "/")
                             || file.path().replace('\\', '/').startsWith("template/tests/")
                             || nodeLayout && file.path().replace('\\', '/').startsWith(visibleRoot))).toList();
                    Map<String, WorkspaceFile> merged = new LinkedHashMap<>();
                    legacyTests.forEach(file -> merged.put(file.path(), file));
                     hidden.forEach(file -> merged.put(file.path(), file));
                    return List.copyOf(merged.values());
                }));
        return nodeLayout ? files : testFilesUnder(testsRoot, files);
    }

    /**
     * Keeps only the files under the tests tree: the authored cases live there,
     * and a JSON fixture of the rest of the template must never be mistaken for
     * a case. The dispatch-time read and the generated suite share this rule.
     * @param testsRoot the tests tree root path
     * @param files the repository files to filter
     * @return the files under the tests tree
     */
    private static List<WorkspaceFile> testFilesUnder(String testsRoot, List<WorkspaceFile> files) {
        return files.stream()
                .filter(file -> file.path() != null
                        && (file.path().replace('\\', '/').startsWith(testsRoot + "/")
                        || file.path().replace('\\', '/').startsWith(TESTS_BRANCH_WRAPPER)
                        || file.path().replace('\\', '/').startsWith("template/tests/")
                        || file.path().replace('\\', '/').startsWith("src/test/java/ar/edu/utn/hidden/")))
                .toList();
    }

    /**
     * Runs the pre-flight check of the Git workspace of a course. A professor may
     * only check a course they teach: Motor's {@code course_id} is its renamed
     * cohort identifier, so a UUID id is the cohort and is confirmed
     * with the shared teaching check; a legacy id that cannot identify a cohort
     * is denied, because nothing can be confirmed. With no id the configured
     * workspace is checked only when the local setup verification is enabled
     * ({@code app.git.allow-unscoped-preflight}, dev profile); outside it the
     * check is denied, so the pre-flight never reads a workspace that is not
     * scoped to a course the caller teaches. It resolves the course configuration
     * and the provider adapter, then delegates the check to the port, so the
     * service never knows a provider collaborator.
     * @param courseId the course (cohort) id, may be null for the configured one
     * @param callerId the id of the authenticated caller
     * @return the pre-flight status
     * @throws CourseAccessDeniedException when the course is not one the caller
     *         teaches, or the id is absent and the unscoped check is disabled
     */
    public WorkspaceGitStatus gitStatus(String courseId, String callerId) {
        String cohortId = cohortOf(courseId);
        if (isPresent(courseId)) {
            if (cohortId == null || !teachingAccess.isActiveTeacherOf(callerId, cohortId)) {
                LOG.warn("Git pre-flight refused: caller {} is not an assigned teacher of course {}",
                        callerId, courseId);
                throw new CourseAccessDeniedException();
            }
        } else if (!properties.isAllowUnscopedPreflight()) {
            LOG.warn("Git pre-flight refused: caller {} asked for the unscoped check, which is disabled",
                    callerId);
            throw new CourseAccessDeniedException();
        }
        GitCourseConfig courseConfig = isPresent(cohortId)
                ? resolveCourseConfig(cohortId)
                : courseGitConfigPort.findByCourseId(courseId)
                        .orElseThrow(() -> new WorkspaceNotConfiguredException(
                                "The configured Git workspace is not available"));
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        return reachingProvider("gitStatus", courseId, courseConfig.providerType(),
                () -> provider.checkStatus(courseConfig));
    }

    /**
     * Reads the cohort out of a course id. Motor's {@code course_id} is its
     * renamed cohort identifier, so a UUID id is the cohort, normalized to its
     * canonical lower-case form so the course source confirms it whatever the
     * casing of the request; anything else identifies none.
     * @param courseId the course id, may be null
     * @return the canonical cohort id, or {@code null} when the id is not a UUID
     */
    private static String cohortOf(String courseId) {
        if (!isPresent(courseId)) {
            return null;
        }
        try {
            return UUID.fromString(courseId).toString();
        } catch (IllegalArgumentException notAUuid) {
            return null;
        }
    }

    /**
     * Runs a provider-reaching call reporting its start, outcome and duration.
     * It records the operation, the resource id and the provider type, never the
     * student code or a credential.
     * @param operation the use case name
     * @param resourceId the attempt or challenge id, may be null
     * @param providerType the resolved provider type
     * @param call the provider call
     * @param <T> the type produced by the call
     * @return the value produced by the call
     */
    private <T> T reachingProvider(String operation, String resourceId, GitProviderType providerType,
            Supplier<T> call) {
        long startNanos = System.nanoTime();
        LOG.info("{} started for {} on provider {}", operation, resourceId, providerType);
        try {
            T result = call.get();
            LOG.info("{} finished for {} on provider {} in {} ms", operation, resourceId, providerType,
                    elapsedMillis(startNanos));
            return result;
        } catch (RuntimeException failure) {
            LOG.warn("{} failed for {} on provider {} in {} ms: {}", operation, resourceId, providerType,
                    elapsedMillis(startNanos), failure.getMessage());
            throw failure;
        }
    }

    /**
     * Computes the elapsed milliseconds since a start reading.
     * @param startNanos the value of {@code System.nanoTime()} at the start
     * @return the elapsed milliseconds
     */
    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / NANOS_PER_MILLISECOND;
    }

    private AttemptEntity loadOwnedAttempt(String attemptId, String callerStudentId) {
        return requireOwner(attemptRepository.findByIdWithChallenge(attemptId), attemptId, callerStudentId);
    }

    private AttemptEntity requireOwner(Optional<AttemptEntity> found, String attemptId, String callerStudentId) {
        AttemptEntity attempt = found.orElseThrow(() -> missingAttempt(attemptId));
        requireAttemptOrganization(attempt);
        if (!AttemptOwnership.isOwner(attempt, callerStudentId)) {
            throw new AttemptOwnerMismatchException("The caller is not the owner of attempt " + attemptId);
        }
        return attempt;
    }

    private PracticalChallengeEntity loadChallenge(String challengeId) {
        return loadChallengeOptional(challengeId)
                .orElseThrow(() -> missingChallenge(challengeId));
    }

    private Optional<PracticalChallengeEntity> loadChallengeOptional(String challengeId) {
        return challengeRepository.findById(challengeId);
    }

    /**
     * Loads a challenge the caller may see. A caller who may not see it gets the
     * same not-found as an unknown id.
     * @param challengeId the challenge id
     * @param callerId the id of the caller
     * @return the challenge
     * @throws PracticalChallengeNotFoundException when the challenge is unknown or not visible to the caller
     */
    private PracticalChallengeEntity loadVisibleChallenge(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = loadChallengeForAccess(challengeId);
        requireChallengeOrganization(challenge);
        challengeAccess.requireView(challenge, callerId);
        return challenge;
    }

    /**
     * Loads a challenge the caller may edit.
     * @param challengeId the challenge id
     * @param callerId the id of the caller
     * @return the challenge
     * @throws PracticalChallengeNotFoundException when the caller may not even see the challenge
     * @throws ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException when the caller may only view it
     */
    private PracticalChallengeEntity loadEditableChallenge(String challengeId, String callerId) {
        PracticalChallengeEntity challenge = loadChallengeForAccess(challengeId);
        requireChallengeOrganization(challenge);
        challengeAccess.requireEdit(challenge, callerId);
        return challenge;
    }

    private PracticalChallengeEntity loadChallengeForAccess(String challengeId) {
        return challengeRepository.findByIdWithCatalog(challengeId)
                .or(() -> loadChallengeOptional(challengeId))
                .orElseThrow(() -> missingChallenge(challengeId));
    }

    private void requireAttemptOrganization(AttemptEntity attempt) {
        if (organizationAccess != null) {
            organizationAccess.requireAttempt(attempt);
        }
    }

    private void requireChallengeOrganization(PracticalChallengeEntity challenge) {
        if (organizationAccess != null) {
            organizationAccess.requireChallenge(challenge);
        }
    }

    private RuntimeException missingAttempt(String attemptId) {
        return organizationAccess != null && organizationAccess.isMultiOrgMode()
                ? new ResourceNotFoundException() : new AttemptNotFoundException(attemptId);
    }

    private RuntimeException missingChallenge(String challengeId) {
        return organizationAccess != null && organizationAccess.isMultiOrgMode()
                ? new ResourceNotFoundException() : new PracticalChallengeNotFoundException(challengeId);
    }

    private GitCourseConfig resolveCourseConfig(AttemptEntity attempt) {
        String cohortId = attempt.getCourseCohortId();
        if (!isPresent(cohortId)) {
            throw new WorkspaceNotConfiguredException(
                    "The attempt has no authorized course cohort for its Git workspace");
        }
        return courseGitConfigPort.findByCohortId(cohortId)
                .orElseThrow(() -> new WorkspaceNotConfiguredException(
                        "The Git workspace of attempt cohort " + cohortId + " is not configured"));
    }

    private GitCourseConfig resolveCourseConfig(String cohortId) {
        return CourseGitConfigResolver.resolve(courseGitConfigPort, cohortId)
                .orElseThrow(() -> new WorkspaceNotConfiguredException(
                        "The Git workspace of cohort " + cohortId + " is not configured"));
    }

    /**
     * Commits on the attempt branch, serialized through {@link #attemptGuard}
     * so two commits of the same attempt cannot race the provider. Do not
     * remove this lock as redundant because {@link #sync} already holds one
     * when it calls here: {@link #commitForSubmission} calls this method
     * directly, with no outer lock of its own, so this inner acquisition is
     * commitForSubmission()'s only serialization against a concurrent commit.
     * Reentrant by design ({@link
     * WorkspaceAttemptGuard} is backed by a {@link java.util.concurrent.locks.ReentrantLock}),
     * so sync()'s outer hold does not deadlock against this inner one.
     * @param attempt the attempt whose branch receives the commit
     * @param courseConfig the course Git configuration without credentials
     * @param files the files sent by the editor
     * @param message the commit message
     * @return the resulting commit
     */
    private CommitResult commitOnAttemptBranch(AttemptEntity attempt, GitCourseConfig courseConfig,
            List<WorkspaceFile> files, String message) {
        GitProviderPort provider = providerFactory.getProvider(courseConfig.providerType());
        String repositoryId = attempt.getRepositoryUrl();
        CommitCommand command = new CommitCommand(
                TEMPLATE_BRANCH, message, authorName(attempt), authorEmail(attempt), files, List.of());
        return attemptGuard.runWithLock(attempt.getId(),
                () -> retryPolicy.execute(() -> commitWithConflictRetry(provider, courseConfig, repositoryId, command)));
    }

    private CommitResult commitWithConflictRetry(GitProviderPort provider, GitCourseConfig courseConfig,
            String repositoryId, CommitCommand command) {
        if (TESTS_BRANCH.equals(command.branch())) {
            return provider.commitBranch(courseConfig, repositoryId, command);
        }
        try {
            return provider.commitCode(courseConfig, repositoryId, command);
        } catch (RepositoryConflictException conflict) {
            // The reference moved between reading the head and patching it.
            // The adapter reads the refreshed head on its own, so retrying the
            // whole commit once is enough to close the race.
            return provider.commitCode(courseConfig, repositoryId, command);
        }
    }

    private String authorName(AttemptEntity attempt) {
        if (!isPresent(attempt.getAuthorLogin()) || !isPresent(attempt.getAuthorEmail())) {
            throw new WorkspaceNotConfiguredException("The attempt has no verified Git author identity snapshot");
        }
        requireCurrentAttempt(attempt);
        return attempt.getAuthorLogin();
    }

    private String authorEmail(AttemptEntity attempt) {
        if (!isPresent(attempt.getAuthorLogin()) || !isPresent(attempt.getAuthorEmail())) {
            throw new WorkspaceNotConfiguredException("The attempt has no verified Git author identity snapshot");
        }
        return attempt.getAuthorEmail();
    }

    private static boolean isPresent(String value) {
        return value != null && !value.isBlank();
    }
}

