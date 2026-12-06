package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitCommand;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;

import lombok.RequiredArgsConstructor;

import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;

/**
 * Gives a pool variant the content of its pool base. The {@code main} and
 * {@code tests} branches of the variant receive the files the base has at the
 * commits it is READY with, and the copied {@code main} is certified again.
 * Copying is idempotent: a branch that already holds that content gets no new
 * commit, so a retried provisioning run leaves the same heads behind.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
@RequiredArgsConstructor
public class PoolBaseContentCopier {

    /** Author name of the platform commits, the same identity the sanitizer uses. */
    private static final String PLATFORM_AUTHOR_NAME = "Platform";

    /** Author email of the platform commits, the same identity the sanitizer uses. */
    private static final String PLATFORM_AUTHOR_EMAIL = "platform@localhost";

    /** Challenge repository, source of the pool base row. */
    private final PracticalChallengeJpaRepository repository;

    /** Certifies the copied main branch before the variant can be ready. */
    private final WorkspaceService workspaceService;

    /**
     * Copies the content of the pool base of a variant into its repository.
     * @param challenge the variant being provisioned
     * @param provider the resolved provider adapter
     * @param courseConfig the course Git configuration
     * @param repositoryUrl the provider URL of the variant repository
     * @param renew renews the lease of the run before every commit
     * @return the new heads of {@code main} and {@code tests}, or null when the lease was lost
     * @throws ProviderTransientException when the pool base is not READY with its version commits
     */
    public CopiedRefs copy(PracticalChallengeEntity challenge, GitProviderPort provider,
            GitCourseConfig courseConfig, String repositoryUrl, BooleanSupplier renew) {
        PracticalChallengeEntity base = readyPoolBase(challenge);
        if (CompositePrivateTests.isStacklessComposite(base)) {
            // A base provisioned before its composite template carried the tests is stale: copying it would hand
            // every variant a challenge that cannot be saved.
            CompositePrivateTests.require(workspaceService, provider, courseConfig, base, base.getRepositoryUrl(),
                    base.getVersionCommitSha(), base.getTestsVersionCommitSha());
        }
        Target target = new Target(provider, courseConfig, repositoryUrl, renew);
        String mainSha = copyBranch(target, WorkspaceService.MAIN_BRANCH,
                new BaseCommit(base.getRepositoryUrl(), base.getVersionCommitSha()), base.getId());
        if (mainSha == null) {
            return null;
        }
        String testsSha = copyBranch(target, WorkspaceService.TESTS_BRANCH,
                new BaseCommit(base.getRepositoryUrl(), base.getTestsVersionCommitSha()), base.getId());
        if (testsSha == null) {
            return null;
        }
        workspaceService.verifySanitizedTemplateMain(courseConfig, repositoryUrl, mainSha);
        return renew.getAsBoolean() ? new CopiedRefs(mainSha, testsSha, base.isComponentsLayout()) : null;
    }

    /**
     * Reads the pool base of a variant, which must be READY with both version
     * commits recorded. Otherwise the variant waits: the failure is transient.
     * @param challenge the variant being provisioned
     * @return the base row
     */
    private PracticalChallengeEntity readyPoolBase(PracticalChallengeEntity challenge) {
        String baseId = challenge.motorChallengeId();
        PracticalChallengeEntity base = repository.findByIdWithCatalog(baseId).orElse(null);
        if (base == null || !Objects.equals(base.getOrganizationId(), challenge.getOrganizationId())
                || !base.isReady() || base.getVersionCommitSha() == null
                || base.getTestsVersionCommitSha() == null || base.getRepositoryUrl() == null
                || base.getRepositoryUrl().isBlank()) {
            throw new ProviderTransientException("The pool base " + baseId + " is not ready to be copied yet");
        }
        return base;
    }

    /**
     * Makes a branch of the variant hold exactly the files of the base commit:
     * files that differ or are missing are written, and paths the base does not
     * have are deleted. When nothing differs the current head is returned as is.
     * @param target the provider, repository and lease of this run
     * @param branch the variant branch to fill
     * @param baseCommit the base commit whose content is copied, with the repository that holds it
     * @param baseId the id of the pool base, for the commit message
     * @return the resulting head of the branch, or null when the lease was lost
     */
    private String copyBranch(Target target, String branch, BaseCommit baseCommit, String baseId) {
        GitProviderPort provider = target.provider();
        GitCourseConfig courseConfig = target.courseConfig();
        String repositoryUrl = target.repositoryUrl();
        String head = provider.resolveRef(courseConfig, repositoryUrl, branch).commitSha();
        // The commit of the base exists only in the repository of the base: asking the repository of the variant for
        // it is what the provider answered with 422, and left every variant FAILED.
        List<WorkspaceFile> baseFiles = provider.getRepositoryFiles(courseConfig, baseCommit.repositoryUrl(),
                baseCommit.sha());
        List<WorkspaceFile> currentFiles = provider.getRepositoryFiles(courseConfig, repositoryUrl, head);
        Set<WorkspaceFile> current = new HashSet<>(currentFiles);
        Set<String> basePaths = baseFiles.stream().map(WorkspaceFile::path).collect(Collectors.toSet());
        List<WorkspaceFile> files = baseFiles.stream().filter(file -> !current.contains(file)).toList();
        List<String> deletions = currentFiles.stream().map(WorkspaceFile::path)
                .filter(path -> !basePaths.contains(path)).toList();
        if (files.isEmpty() && deletions.isEmpty()) {
            return head;
        }
        if (!target.renew().getAsBoolean()) {
            return null;
        }
        CommitCommand commit = new CommitCommand(branch, "Copy the content of the pool base " + baseId,
                PLATFORM_AUTHOR_NAME, PLATFORM_AUTHOR_EMAIL, files, deletions);
        return provider.commitCode(courseConfig, repositoryUrl, commit).commitSha();
    }

    /**
     * The commits a variant ends on after its content is copied, and the layout its base was provisioned with.
     * A variant receives the tree of its base, so it also receives its layout: a base provisioned before the
     * project moved under its backend component keeps the project at the repository root.
     * @param mainSha the head commit of the main branch
     * @param testsSha the head commit of the tests branch
     * @param componentsLayout whether the base keeps its project under its backend component
     */
    public record CopiedRefs(String mainSha, String testsSha, boolean componentsLayout) {
    }

    /**
     * A commit of the pool base together with the repository of the base that holds it.
     * @param repositoryUrl the provider URL of the base repository
     * @param sha the commit whose content is copied
     */
    private record BaseCommit(String repositoryUrl, String sha) {
    }

    /**
     * Everything a copy needs from the run that performs it.
     * @param provider the resolved provider adapter
     * @param courseConfig the course Git configuration
     * @param repositoryUrl the provider URL of the variant repository
     * @param renew renews the lease of the run
     */
    private record Target(GitProviderPort provider, GitCourseConfig courseConfig, String repositoryUrl,
            BooleanSupplier renew) {
    }
}
