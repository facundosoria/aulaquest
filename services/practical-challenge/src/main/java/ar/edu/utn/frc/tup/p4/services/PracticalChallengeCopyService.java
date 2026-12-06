package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeCopyRequest;
import ar.edu.utn.frc.tup.p4.dtos.ChallengeCopyResponse;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeCopyEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ReferenceSolutionEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeCopyStatus;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.ChallengeCopyException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeCopyJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.publication.infrastructure.PublicationEntity;
import ar.edu.utn.frc.tup.p4.publication.infrastructure.PublicationRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.OrganizationGitRepositoryConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateRefMap;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning.TemplateWriteCoordinator;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.CreateTemplateCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitBranchRef;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.OrganizationGitRepositoryConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceRepository;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.OrganizationGitRepositoryUnavailableException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;

import lombok.RequiredArgsConstructor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Materializes a practical challenge in a new Git repository for another
 * challenge, so Motor can copy the content of a practical without asking the
 * teacher for a personal GitHub account.
 *
 * <p>It copies the public template, the private tests and the reference
 * solution of the source revision. It never copies attempts, progress, drafts,
 * evaluations or comments, and it never touches the source repository. The
 * destination challenge id is the idempotency key: a replay answers the same
 * repository, a different body on the same key is a conflict, and a copy that
 * failed after creating its repository is left as a durable cleanup marker
 * instead of being silently retried.
 */
@Service
@RequiredArgsConstructor
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.AvoidDuplicateLiterals"})
public class PracticalChallengeCopyService {

    /** Prefix of a branch ref as the provider reports it. */
    private static final String BRANCH_REF_PREFIX = "refs/heads/";

    /** Service logger. */
    private static final Logger LOG = LoggerFactory.getLogger(PracticalChallengeCopyService.class);

    /** Immutable Git commit accepted as a source revision. */
    private static final Pattern COMMIT_SHA = Pattern.compile("[0-9a-f]{40}");

    /** Academic version number: the revision number of a published revision of the source. */
    private static final Pattern VERSION_NUMBER = Pattern.compile("[1-9][0-9]{0,8}");

    /** How long an IN_PROGRESS copy keeps its claim before a retry may take it over. */
    private static final Duration LEASE = Duration.ofMinutes(30);

    /** Full ref of the public template branch. */
    private static final String MAIN_REF = "refs/heads/main";

    /** Full ref of the private tests branch. */
    private static final String TESTS_REF = "refs/heads/tests";

    /** Institutional login attributed to the platform's own copy commits. */
    private static final String PLATFORM_LOGIN = "platform";

    /** Author email of the platform's own copy commits. */
    private static final String PLATFORM_EMAIL = "platform@localhost";

    /** Fallback title when Motor keeps no Engine stub row for the source. */
    private static final String FALLBACK_TITLE = "practical-challenge";

    /** Challenge rows, source and destination of the copy. */
    private final PracticalChallengeJpaRepository challenges;

    /** Durable idempotency records of the copies. */
    private final PracticalChallengeCopyJpaRepository copies;

    /** Private reference solutions, copied as a new revision. */
    private final ReferenceSolutionJpaRepository references;

    /** Published revisions of the source, to resolve an academic version to its commit. */
    private final PublicationRepository publications;

    /** Institutional Git configuration of the source organization. */
    private final OrganizationGitRepositoryConfigPort organizationConfigs;

    /** Resolves the Git provider adapter of the configuration. */
    private final GitProviderFactory providers;

    /** Reserves the readable name of the destination repository. */
    private final RepositoryNamingService naming;

    /** Reads the source title for the new repository name. */
    private final EngineStubDataResolver engineData;

    /** Organization of the calling service, the tenant of every copy. */
    private final OrganizationAccess organizationAccess;

    /** Runs the destination row and the operation record in one transaction. */
    private final TransactionTemplate transactions;

    /** Optional template ledger, seeded so a copied challenge can be published. */
    private TemplateWriteCoordinator versionLedger;

    /**
     * Wires the template ledger when the authoring module is present.
     * @param coordinator the template version ledger
     */
    @Autowired(required = false)
    public void setVersionLedger(TemplateWriteCoordinator coordinator) {
        this.versionLedger = coordinator;
    }

    /**
     * Copies a READY practical challenge into a new repository for the
     * destination challenge.
     * @param request the source, destination, revision and attribution
     * @return the answer and whether this call created it
     * @throws ChallengeCopyException with a problem code when the copy is
     *         refused, the source is not ready, the same key is used with
     *         another body or the provider cannot produce the repository
     */
    public CopyResult copy(ChallengeCopyRequest request) {
        UUID organization = organizationAccess.currentServiceOrganization();
        String sourceRevision = requireRevision(request.sourceRevision());
        String requestHash = requestHash(request, sourceRevision);
        Optional<PracticalChallengeCopyEntity> completed = copies.findById(request.destinationChallengeId());
        completed.ifPresent(row -> requireSameOrganization(row, organization));
        if (completed.isPresent() && completed.get().getStatus() == ChallengeCopyStatus.COMPLETED) {
            if (!completed.get().getRequestHash().equals(requestHash)) {
                throw conflict("Challenge " + request.destinationChallengeId()
                        + " was already copied with another request");
            }
            return new CopyResult(responseOf(completed.get()), false);
        }
        PracticalChallengeEntity source = loadSource(request.sourceChallengeId(), sourceRevision, organization);
        Start start = start(request, source, sourceRevision, requestHash);
        if (start.replay() != null) {
            return new CopyResult(start.replay(), false);
        }
        PracticalChallengeCopyEntity operation = start.operation();
        String claim = operation.getClaimToken();
        WorkspaceRepository created = null;
        try {
            String title = titleOf(source);
            OrganizationGitRepositoryConfig config = organizationConfigs.resolve(source.getOrganizationId());
            GitProviderPort provider = providers.getProvider(config.provider());
            String repositoryName = naming.reserveTemplateName(request.destinationChallengeId(), title, PLATFORM_LOGIN);
            created = provider.createTemplateRepository(config, new CreateTemplateCommand(source.getRepositoryUrl(),
                    config.organization(), repositoryName, "Copy of practical challenge " + source.getId(),
                    "practical-template:" + request.destinationChallengeId(), true));
            provider.ensureBranch(config.asCourseConfig(), created.httpUrl(), WorkspaceService.TESTS_BRANCH,
                    WorkspaceService.MAIN_BRANCH);
            requireStillClaimed(request.destinationChallengeId(), claim);
            CopiedContent content = copyContent(provider, config.asCourseConfig(), source,
                    source.getVersionCommitSha(), created.httpUrl());
            requireStillClaimed(request.destinationChallengeId(), claim);
            pruneInheritedBranches(provider, config.asCourseConfig(), created.httpUrl());
            ChallengeCopyResponse response = complete(request, source, sourceRevision, requestHash, claim,
                    new CopiedRepository(created.httpUrl(), repositoryName), content);
            return new CopyResult(response, true);
        } catch (ChallengeCopyException refusal) {
            markFailure(operation.getDestinationChallengeId(), created, refusal.getCode(), claim);
            throw refusal;
        } catch (RuntimeException failure) {
            PracticalErrorCode code = failureCodeOf(failure);
            markFailure(operation.getDestinationChallengeId(), created, code, claim);
            throw translate(failure, code);
        }
    }

    /**
     * Starts the operation or answers the existing one. A FAILED operation is
     * restarted because nothing was published; IN_PROGRESS, COMPLETED with
     * another body and CLEANUP_PENDING are conflicts.
     * @param request the copy request
     * @param source the ready source challenge
     * @param sourceRevision the immutable source revision
     * @param requestHash the fingerprint of the request
     * @return the operation this call owns, or the replay answer
     */
    private Start start(ChallengeCopyRequest request, PracticalChallengeEntity source, String sourceRevision,
            String requestHash) {
        String destination = request.destinationChallengeId();
        Instant now = Instant.now();
        try {
            Start started = transactions.execute(status -> {
                Optional<PracticalChallengeCopyEntity> existing = copies.findForUpdate(destination);
                existing.ifPresent(row -> requireSameOrganization(row, source.getOrganizationId()));
                if (existing.isPresent()) {
                    return replayOrRestart(existing.get(), request, source, sourceRevision, requestHash, now);
                }
                PracticalChallengeCopyEntity operation = PracticalChallengeCopyEntity.builder()
                        .destinationChallengeId(destination)
                        .organizationId(source.getOrganizationId())
                        .sourceChallengeId(source.getId())
                        .sourceRevision(sourceRevision)
                        .sourceRepository(source.getRepositoryUrl())
                        .sourceCommit(source.getVersionCommitSha())
                        .targetProfessorId(request.targetProfessorId())
                        .requestHash(requestHash)
                        .status(ChallengeCopyStatus.IN_PROGRESS)
                        .claimToken(UUID.randomUUID().toString())
                        .createdAt(now)
                        .updatedAt(now)
                        .build();
                copies.saveAndFlush(operation);
                return new Start(operation, null);
            });
            return Objects.requireNonNull(started, "The copy operation could not start");
        } catch (DataIntegrityViolationException race) {
            PracticalChallengeCopyEntity winner = copies.findById(destination).orElseThrow(() -> race);
            requireSameOrganization(winner, source.getOrganizationId());
            return replayOrRestart(winner, request, source, sourceRevision, requestHash, now);
        }
    }

    private Start replayOrRestart(PracticalChallengeCopyEntity operation, ChallengeCopyRequest request,
            PracticalChallengeEntity source, String sourceRevision, String requestHash, Instant now) {
        return switch (operation.getStatus()) {
            case COMPLETED -> {
                if (!operation.getRequestHash().equals(requestHash)) {
                    throw conflict("Challenge " + request.destinationChallengeId()
                            + " was already copied with another request");
                }
                yield new Start(null, responseOf(operation));
            }
            case IN_PROGRESS -> {
                // A crash between start and complete would strand the key forever: after the lease the
                // claim is taken over. The retry reuses the reserved name and the provider's ownership
                // marker, and overwrites both branches, so a half-done first attempt is harmless.
                if (operation.getUpdatedAt().isAfter(now.minus(LEASE))) {
                    throw new ChallengeCopyException(HttpStatus.CONFLICT,
                            PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_IN_PROGRESS,
                            "A copy of challenge " + request.destinationChallengeId() + " is already in progress");
                }
                operation.restart(source.getId(), sourceRevision, source.getRepositoryUrl(),
                        source.getVersionCommitSha(), request.targetProfessorId(), requestHash, now);
                copies.saveAndFlush(operation);
                yield new Start(operation, null);
            }
            case CLEANUP_PENDING -> throw new ChallengeCopyException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_CLEANUP_PENDING,
                    "A previous copy of challenge " + request.destinationChallengeId()
                            + " left a repository pending cleanup; it cannot be copied again yet");
            case FAILED -> {
                operation.restart(source.getId(), sourceRevision, source.getRepositoryUrl(),
                        source.getVersionCommitSha(), request.targetProfessorId(), requestHash, now);
                copies.saveAndFlush(operation);
                yield new Start(operation, null);
            }
        };
    }

    /**
     * A copy record of another organization is never visible: the same
     * destination key under another tenant is a conflict that reveals nothing.
     * @param row the stored operation
     * @param organization the tenant of the caller
     */
    private void requireSameOrganization(PracticalChallengeCopyEntity row, UUID organization) {
        if (!Objects.equals(row.getOrganizationId(), organization)) {
            throw conflict("Challenge " + row.getDestinationChallengeId() + " cannot be copied");
        }
    }

    private PracticalChallengeEntity loadSource(String sourceChallengeId, String sourceRevision,
            UUID organization) {
        PracticalChallengeEntity source = challenges.findByIdWithCatalog(sourceChallengeId)
                .filter(found -> Objects.equals(found.getOrganizationId(), organization))
                .orElseThrow(() -> new ChallengeCopyException(HttpStatus.NOT_FOUND,
                        PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_FOUND,
                        "The source challenge " + sourceChallengeId + " was not found"));
        if (!source.isReady() || source.getVersionCommitSha() == null
                || source.getTestsVersionCommitSha() == null
                || source.getRepositoryUrl() == null || source.getRepositoryUrl().isBlank()) {
            throw new ChallengeCopyException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_READY,
                    "The source challenge " + sourceChallengeId + " must be READY with its template and tests before"
                            + " it can be copied");
        }
        requireCurrentRevision(source, sourceRevision);
        return source;
    }

    /**
     * The commit an academic version token denotes: the one of its published revision. A challenge
     * created before publications existed has none, so its token is its own current version and
     * denotes the commit it points at now; once it moves on, that token is stale and resolves to
     * nothing.
     * @param source the source challenge as it is now
     * @param token the academic version the origin reviewed
     * @return the commit sha, or null when the token denotes no known revision
     */
    private String resolveVersion(PracticalChallengeEntity source, String token) {
        List<PublicationEntity> published = publications.findByChallengeIdOrderByRevisionNumberAsc(source.getId());
        if (published.isEmpty()) {
            return token.equals(String.valueOf(source.getVersion())) ? source.getVersionCommitSha() : null;
        }
        return published.stream()
                .filter(publication -> token.equals(String.valueOf(publication.getRevisionNumber())))
                .map(PublicationEntity::getMainSha)
                .findFirst().orElse(null);
    }

    /**
     * Resolves the revision Motor reviewed to the commit it denotes and refuses
     * it unless that is the commit the source points at now: a commit sha is
     * compared as is, an academic version is read from the published revisions
     * of the source. An unknown or stale version is never copied.
     * @param source the source challenge as it is now
     * @param sourceRevision a 40-hex commit or a version number
     */
    private void requireCurrentRevision(PracticalChallengeEntity source, String sourceRevision) {
        String resolved = COMMIT_SHA.matcher(sourceRevision).matches() ? sourceRevision
                : resolveVersion(source, sourceRevision);
        if (resolved == null || !resolved.equals(source.getVersionCommitSha())) {
            throw new ChallengeCopyException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_REVISION_CONFLICT,
                    "The source challenge " + source.getId() + " no longer points at revision "
                            + sourceRevision + "; reload it before copying");
        }
    }

    private CopiedContent copyContent(GitProviderPort provider, GitCourseConfig config,
            PracticalChallengeEntity source, String sourceCommit, String repositoryUrl) {
        List<WorkspaceFile> mainFiles = provider.getRepositoryFiles(config, source.getRepositoryUrl(), sourceCommit);
        List<WorkspaceFile> testsFiles = provider.getRepositoryFiles(config, source.getRepositoryUrl(),
                source.getTestsVersionCommitSha());
        if (mainFiles.isEmpty()) {
            throw new ChallengeCopyException(HttpStatus.CONFLICT,
                    PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_READY,
                    "The source commit " + sourceCommit + " has no public template files");
        }
        String mainCommit = overwriteBranch(provider, config, repositoryUrl, WorkspaceService.MAIN_BRANCH, mainFiles,
                "Copy public template of " + source.getId() + " at " + sourceCommit);
        String testsCommit = testsFiles.isEmpty() ? null
                : overwriteBranch(provider, config, repositoryUrl, WorkspaceService.TESTS_BRANCH, testsFiles,
                        "Copy private tests of " + source.getId() + " at " + sourceCommit);
        return new CopiedContent(mainCommit, testsCommit);
    }

    /**
     * The generated repository inherits every branch of the origin: the legacy {@code test} one and any
     * branch a teacher pushed. The contract never copies drafts, so only {@code main} and {@code tests}
     * stay; each of them was just overwritten with the pinned content.
     * @param provider the Git provider
     * @param config the course configuration without credentials
     * @param repositoryUrl the destination repository
     */
    private void pruneInheritedBranches(GitProviderPort provider, GitCourseConfig config, String repositoryUrl) {
        for (GitBranchRef ref : provider.listBranchRefs(config, repositoryUrl)) {
            String branch = ref.refName().startsWith(BRANCH_REF_PREFIX)
                    ? ref.refName().substring(BRANCH_REF_PREFIX.length()) : ref.refName();
            if (!WorkspaceService.MAIN_BRANCH.equals(branch) && !WorkspaceService.TESTS_BRANCH.equals(branch)) {
                provider.updateRefCas(config, repositoryUrl, branch, ref.commitSha(), null);
            }
        }
    }

    private String overwriteBranch(GitProviderPort provider, GitCourseConfig config, String repositoryUrl,
            String branch, List<WorkspaceFile> files, String message) {
        List<WorkspaceFile> current = currentFiles(provider, config, repositoryUrl, branch);
        Map<String, WorkspaceFile> wanted = new HashMap<>();
        files.forEach(file -> wanted.put(file.path(), file));
        List<String> deleted = current.stream()
                .map(WorkspaceFile::path)
                .filter(path -> !wanted.containsKey(path))
                .toList();
        return provider.commitBranch(config, repositoryUrl,
                new CommitCommand(branch, message, PLATFORM_LOGIN, PLATFORM_EMAIL, files, deleted)).commitSha();
    }

    private List<WorkspaceFile> currentFiles(GitProviderPort provider, GitCourseConfig config,
            String repositoryUrl, String branch) {
        try {
            return provider.getRepositoryFiles(config, repositoryUrl, branch);
        } catch (ProviderNotFoundException | WorkspaceNotConfiguredException absentBranch) {
            return List.of();
        }
    }

    private ChallengeCopyResponse complete(ChallengeCopyRequest request, PracticalChallengeEntity source,
            String sourceRevision, String requestHash, String claim, CopiedRepository repository,
            CopiedContent content) {
        String repositoryUrl = repository.url();
        String repositorySlug = repository.slug();
        Instant now = Instant.now();
        transactions.executeWithoutResult(status -> {
            PracticalChallengeCopyEntity operation = copies.findForUpdate(request.destinationChallengeId())
                    .orElseThrow(() -> new ChallengeCopyException(HttpStatus.CONFLICT,
                            PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_CONFLICT,
                            "The copy operation of challenge " + request.destinationChallengeId()
                                    + " disappeared before it completed"));
            if (operation.getStatus() != ChallengeCopyStatus.IN_PROGRESS
                    || !operation.getRequestHash().equals(requestHash)
                    || !operation.isClaimedBy(claim)) {
                throw conflict("Challenge " + request.destinationChallengeId()
                        + " was completed by another request");
            }
            PracticalChallengeEntity currentSource = challenges.findByIdWithCatalog(source.getId())
                    .orElseThrow(() -> new ChallengeCopyException(HttpStatus.CONFLICT,
                            PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_SOURCE_NOT_READY,
                            "The source challenge " + source.getId() + " disappeared while it was being copied"));
            requireCurrentRevision(currentSource, sourceRevision);
            PracticalChallengeEntity destination = challenges.findByIdForUpdate(
                    request.destinationChallengeId()).orElse(null);
            if (destination == null) {
                destination = newDestination(request, currentSource, repositoryUrl, repositorySlug, content, now);
            } else {
                requireCopyableDestination(destination, currentSource);
                destination.recordCopiedTemplate(repositoryUrl, repositorySlug, content.mainCommit(),
                        content.testsCommit(), request.targetProfessorId(), now);
                if (request.destinationCourseCohortId() != null) {
                    destination.assignCourseCohort(request.destinationCourseCohortId());
                }
            }
            challenges.save(destination);
            copyReferenceSolution(currentSource, destination, currentSource.getVersionCommitSha(),
                    content.mainCommit(), request.targetProfessorId(), now);
            operation.complete(repositoryUrl, currentSource.getVersionCommitSha(), now);
            copies.save(operation);
        });
        recordLedger(request.destinationChallengeId(), content);
        return new ChallengeCopyResponse(request.destinationChallengeId(), repositoryUrl,
                source.getRepositoryUrl(), source.getVersionCommitSha());
    }

    private PracticalChallengeEntity newDestination(ChallengeCopyRequest request, PracticalChallengeEntity source,
            String repositoryUrl, String repositorySlug, CopiedContent content, Instant now) {
        PracticalChallengeEntity destination = PracticalChallengeEntity.builder()
                .id(request.destinationChallengeId())
                .organizationId(source.getOrganizationId())
                .challengeId(request.destinationChallengeId())
                .challengeType(source.getChallengeType())
                .statement(source.getStatement())
                .repositoryUrl(repositoryUrl)
                .versionCommitSha(content.mainCommit())
                .testsVersionCommitSha(content.testsCommit())
                // The destination cohort comes from the request, never from the source cohort.
                .ideTutorial(source.isIdeTutorial())
                .compositionVersion(source.getCompositionVersion())
                .executionFunction(source.getExecutionFunction())
                .persistenceKind(source.getPersistenceKind())
                .stackId(source.getStackId())
                .componentsLayout(source.isComponentsLayout())
                .courseCohortId(request.destinationCourseCohortId())
                .userCreatorId(request.targetProfessorId())
                .creationDatetime(now)
                .version(1)
                .provisioningStatus(ProvisioningStatus.READY)
                .provisioningUpdatedAt(now)
                .build();
        destination.recordRepositorySlug(repositorySlug);
        return destination;
    }

    private void requireCopyableDestination(PracticalChallengeEntity destination, PracticalChallengeEntity source) {
        if (!Objects.equals(destination.getOrganizationId(), source.getOrganizationId())) {
            throw conflict("Challenge " + destination.getId() + " belongs to another organization");
        }
        if (destination.getProvisioningStatus() == ProvisioningStatus.PROVISIONING) {
            throw conflict("Challenge " + destination.getId() + " is still being provisioned");
        }
        if (destination.getVersionCommitSha() != null) {
            throw conflict("Challenge " + destination.getId() + " already has content");
        }
        if (destination.getRepositoryUrl() != null || destination.getRepositorySlug() != null) {
            throw conflict("Challenge " + destination.getId() + " already has a repository");
        }
    }

    private void copyReferenceSolution(PracticalChallengeEntity source, PracticalChallengeEntity destination,
            String sourceCommit, String destinationMainCommit, String targetProfessorId, Instant now) {
        if (references.findFirstByChallengeIdOrderByRevisionNumberDesc(destination.getId()).isPresent()) {
            return;
        }
        Optional<ReferenceSolutionEntity> sourceReference =
                references.findFirstByChallengeIdOrderByRevisionNumberDesc(source.getId());
        if (sourceReference.isEmpty()
                || !sourceCommit.equals(sourceReference.get().getTemplateCommitSha())) {
            return;
        }
        ReferenceSolutionEntity from = sourceReference.get();
        references.saveAndFlush(ReferenceSolutionEntity.builder()
                .id(UUID.randomUUID())
                .challengeId(destination.getId())
                .revisionNumber(1)
                .content(from.getContent())
                .contentHash(from.getContentHash())
                .templateCommitSha(destinationMainCommit)
                .statementHash(statementHash(destination.getStatement()))
                .createdBy(targetProfessorId)
                .createdAt(now)
                .build());
    }

    private static String statementHash(String statement) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest((statement == null ? "" : statement).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    private void recordLedger(String destinationChallengeId, CopiedContent content) {
        TemplateWriteCoordinator ledger = versionLedger;
        if (ledger == null) {
            return;
        }
        try {
            Map<String, String> branches = new HashMap<>();
            branches.put(MAIN_REF, content.mainCommit());
            if (content.testsCommit() != null) {
                branches.put(TESTS_REF, content.testsCommit());
            }
            ledger.recordProvisionedBaseline(destinationChallengeId, new TemplateRefMap(branches));
        } catch (RuntimeException failure) {
            LOG.warn("The template ledger baseline of copied challenge {} could not be recorded: {}",
                    destinationChallengeId, failure.getMessage());
        }
    }

    /**
     * Stops an attempt whose lease a retry took over before it writes to the shared repository.
     * @param destinationChallengeId the operation row
     * @param claim the token this attempt was started with
     */
    private void requireStillClaimed(String destinationChallengeId, String claim) {
        copies.findById(destinationChallengeId)
                .filter(row -> !row.isClaimedBy(claim))
                .ifPresent(row -> {
                    throw conflict("Copy " + destinationChallengeId + " was taken over by another attempt");
                });
    }

    private void markFailure(String destinationChallengeId, WorkspaceRepository created, PracticalErrorCode code,
            String claim) {
        String failureCode = code.name();
        try {
            transactions.executeWithoutResult(status ->
                    markOperationFailure(destinationChallengeId, created, failureCode, claim));
        } catch (RuntimeException markerFailure) {
            LOG.error("The failure of copy {} could not be recorded; a repository may need cleanup",
                    destinationChallengeId, markerFailure);
        }
    }

    private void markOperationFailure(String destinationChallengeId, WorkspaceRepository created, String failureCode,
            String claim) {
        copies.findForUpdate(destinationChallengeId).ifPresent(operation -> {
            // A retry that took over an expired lease owns the row now: the attempt that was still alive
            // must not turn its outcome into a failure.
            if (operation.getStatus() != ChallengeCopyStatus.IN_PROGRESS || !operation.isClaimedBy(claim)) {
                return;
            }
            Instant now = Instant.now();
            if (created == null) {
                operation.fail(failureCode, now);
            } else {
                operation.markCleanupPending(created.httpUrl(), failureCode, now);
                LOG.error("COPY_CLEANUP_PENDING challenge={} repository={} code={}",
                        destinationChallengeId, created.httpUrl(), failureCode);
            }
            copies.save(operation);
        });
    }

    private PracticalErrorCode failureCodeOf(RuntimeException failure) {
        if (failure instanceof RepositoryConflictException) {
            return PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_CONFLICT;
        }
        if (failure instanceof ProviderTransientException || failure instanceof ProviderAuthException
                || failure instanceof ProviderRateLimitException
                || failure instanceof OrganizationGitRepositoryUnavailableException
                || failure instanceof WorkspaceNotConfiguredException) {
            return PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_PROVIDER_UNAVAILABLE;
        }
        if (failure instanceof ProviderClientException) {
            return PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_PROVIDER_FAILED;
        }
        return PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_FAILED;
    }

    private ChallengeCopyException translate(RuntimeException failure, PracticalErrorCode code) {
        if (failure instanceof ChallengeCopyException refusal) {
            return refusal;
        }
        HttpStatus status = switch (code) {
            case PRACTICAL_CHALLENGE_COPY_CONFLICT -> HttpStatus.CONFLICT;
            case PRACTICAL_CHALLENGE_COPY_PROVIDER_UNAVAILABLE -> HttpStatus.SERVICE_UNAVAILABLE;
            case PRACTICAL_CHALLENGE_COPY_PROVIDER_FAILED -> HttpStatus.BAD_GATEWAY;
            default -> HttpStatus.INTERNAL_SERVER_ERROR;
        };
        return new ChallengeCopyException(status, code, publicMessageOf(code), failure);
    }

    private static String publicMessageOf(PracticalErrorCode code) {
        return switch (code) {
            case PRACTICAL_CHALLENGE_COPY_CONFLICT -> "The destination challenge already has content";
            case PRACTICAL_CHALLENGE_COPY_PROVIDER_UNAVAILABLE ->
                    "The Git provider of the challenge templates is not available";
            case PRACTICAL_CHALLENGE_COPY_PROVIDER_FAILED -> "The Git provider could not copy the challenge";
            default -> "The practical challenge copy could not be completed";
        };
    }

    private ChallengeCopyException conflict(String message) {
        return new ChallengeCopyException(HttpStatus.CONFLICT,
                PracticalErrorCode.PRACTICAL_CHALLENGE_COPY_CONFLICT, message);
    }

    private ChallengeCopyResponse responseOf(PracticalChallengeCopyEntity operation) {
        return new ChallengeCopyResponse(operation.getDestinationChallengeId(), operation.getRepositoryUrl(),
                operation.getSourceRepository(), operation.getSourceCommit());
    }

    private String titleOf(PracticalChallengeEntity source) {
        try {
            String title = engineData.resolveFromBatchOrFallback(
                    engineData.resolveBatch(List.of(source.motorChallengeId())), source.motorChallengeId()).getTitle();
            return title == null || title.isBlank() ? FALLBACK_TITLE : title;
        } catch (RuntimeException unavailable) {
            return FALLBACK_TITLE;
        }
    }

    private static String requireRevision(String sourceRevision) {
        String revision = sourceRevision == null ? "" : sourceRevision.trim();
        if (!COMMIT_SHA.matcher(revision).matches() && !VERSION_NUMBER.matcher(revision).matches()) {
            throw new ChallengeCopyException(HttpStatus.BAD_REQUEST, PracticalErrorCode.VALIDATION_ERROR,
                    "source_revision must be a version number or a 40-character lowercase commit sha");
        }
        return revision;
    }

    private static String requestHash(ChallengeCopyRequest request, String sourceRevision) {
        String payload = String.join("\n", request.sourceChallengeId(), request.destinationChallengeId(),
                sourceRevision, request.targetProfessorId(),
                String.valueOf(request.destinationCourseCohortId()));
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(payload.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException("SHA-256 is unavailable", unavailable);
        }
    }

    /**
     * The repository the copy created.
     *
     * @param url the repository address
     * @param slug the readable name reserved for it
     */
    private record CopiedRepository(String url, String slug) {
    }

    /**
     * What the copy produced: the two immutable branch heads.
     *
     * @param mainCommit the commit of the public template branch
     * @param testsCommit the commit of the private tests branch, or null
     */
    private record CopiedContent(String mainCommit, String testsCommit) {
    }

    /**
     * The existing answer, or the operation this call owns.
     *
     * @param operation the operation to run, or null on a replay
     * @param replay the replay answer, or null when the operation must run
     */
    private record Start(PracticalChallengeCopyEntity operation, ChallengeCopyResponse replay) {
    }

    /**
     * The answer of a copy request.
     *
     * @param response the repository and provenance of the copy
     * @param created whether this call produced it, false on a replay
     */
    public record CopyResult(ChallengeCopyResponse response, boolean created) {
    }
}
