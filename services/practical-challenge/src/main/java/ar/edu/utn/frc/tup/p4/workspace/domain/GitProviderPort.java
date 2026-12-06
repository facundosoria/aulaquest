package ar.edu.utn.frc.tup.p4.workspace.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceNotConfiguredException;

import java.util.List;
import java.util.Map;

/**
 * Port to a Git hosting provider. Every operation receives a
 * {@link GitCourseConfig} that carries no credentials: the adapter itself
 * resolves the secret material it needs (for example through the secret store
 * and the credential resolver), so the domain never sees a token.
 */
@SuppressWarnings("PMD.CommentSize")
public interface GitProviderPort {

    /**
     * Reports whether the provider supports restricted historical submission reads.
     * @return the authorized read result
     */
    default boolean supportsSubmissionRead() {
        return false;
    }

    /**
     * Reads only regular textual files for historical review; excludes symbolic links.
     * @return the allowed submission files
     * @param config the authorized course provider configuration
     * @param repositoryId the repository recorded for the attempt
     * @param submittedSha the immutable submission commit
     */
    default List<WorkspaceFile> getSubmissionFiles(GitCourseConfig config, String repositoryId, String submittedSha) {
        throw new WorkspaceNotConfiguredException("The provider does not support frozen submission review");
    }

    /**
     * Compares the verified base with the immutable submission, read-only.
     * @param config the authorized course provider configuration
     * @param repositoryId the repository recorded for the attempt
     * @param baseSha the verified starting commit of the attempt repository
     * @param headSha the immutable submission commit
     * @return the allowed changed files and whether the provider truncated the list
     */
    default SubmissionDiff compareSubmission(GitCourseConfig config, String repositoryId, String baseSha,
            String headSha) {
        throw new WorkspaceNotConfiguredException("The provider does not support frozen submission review");
    }

    /**
     * Returns the provider type this adapter implements.
     * @return the provider type
     */
    GitProviderType getProviderType();

    /**
     * Idempotently gets or creates the dedicated repository of an attempt,
     * generating it from the exercise template when it does not exist yet.
     * @param courseConfig the course configuration without credentials
     * @param command the provisioning command
     * @return the existing or newly created repository
     */
    WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig courseConfig, CreateWorkspaceCommand command);

    /**
     * Idempotently gets or creates the dedicated repository of an attempt by
     * copying the immutable tree of a institutional template commit into the cohort
     * organization. The source and destination authorizations are distinct and
     * must never share a token, a host or an organization.
     * @param destinationConfig the authorized cohort configuration without credentials
     * @param templateSourceConfig the authorized institutional template configuration without credentials
     * @param templateCommitSha the immutable template commit to copy, never a moving head
     * @param command the provisioning command with its ownership marker
     * @return the existing or newly created repository
     */
    default WorkspaceRepository getOrCreateStudentRepository(GitCourseConfig destinationConfig,
            OrganizationGitRepositoryConfig templateSourceConfig, String templateCommitSha,
            CreateWorkspaceCommand command) {
        throw new WorkspaceNotConfiguredException(
                "The Git provider does not support split template source and cohort destination provisioning");
    }

    /**
     * Verifies the complete attempt tree against a trusted template commit.
     * @param courseConfig the course configuration without credentials
     * @param command the command identifying the template and attempt branch
     * @param repository the provisioned repository reference
     * @param templateCommitSha the expected immutable template commit
     * @return the observed commits and their matching tree
     */
    default VerifiedTemplateSnapshot verifyTemplateSnapshot(GitCourseConfig courseConfig,
            CreateWorkspaceCommand command, WorkspaceRepository repository, String templateCommitSha) {
        throw new WorkspaceNotConfiguredException(
                "The Git provider does not support template snapshot verification");
    }

    /**
     * Verifies the complete attempt tree against a trusted template commit read
     * with the institutional source authorization while the destination is read with
     * the cohort authorization.
     * @param destinationConfig the authorized cohort configuration without credentials
     * @param templateSourceConfig the authorized institutional template configuration without credentials
     * @param command the command identifying the template and attempt branch
     * @param repository the provisioned repository reference
     * @param templateCommitSha the expected immutable template commit
     * @return the observed commits and their matching tree
     */
    default VerifiedTemplateSnapshot verifyTemplateSnapshot(GitCourseConfig destinationConfig,
            OrganizationGitRepositoryConfig templateSourceConfig, CreateWorkspaceCommand command,
            WorkspaceRepository repository, String templateCommitSha) {
        throw new WorkspaceNotConfiguredException(
                "The Git provider does not support split template source and cohort destination verification");
    }

    /**
     * Creates an exercise template repository.
     * @param courseConfig the course configuration without credentials
     * @param command the template creation command
     * @return the created template repository
     */
    WorkspaceRepository createTemplateRepository(GitCourseConfig courseConfig, CreateTemplateCommand command);

    /**
     * Creates an exercise template repository in the institutional organization
     * resolved by Backoffice, using only the global authorization.
     * @param globalConfig the authorized institutional template configuration without credentials
     * @param command the template creation command with its ownership marker
     * @return the created or reused template repository
     */
    default WorkspaceRepository createTemplateRepository(OrganizationGitRepositoryConfig globalConfig,
            CreateTemplateCommand command) {
        throw new WorkspaceNotConfiguredException(
                "The Git provider does not support creating templates in the institutional organization");
    }

    /**
     * Atomically commits a set of files on a branch.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider identifier of the repository
     * @param command the commit command
     * @return the resulting commit
     */
    CommitResult commitCode(GitCourseConfig courseConfig, String repositoryId, CommitCommand command);

    /**
     * Commits a branch update; older adapters reuse {@link #commitCode}.
     * @param courseConfig course configuration without credentials
     * @param repositoryId provider repository identifier
     * @param command branch commit
     * @return the resulting commit
     */
    default CommitResult commitBranch(GitCourseConfig courseConfig, String repositoryId, CommitCommand command) {
        return commitCode(courseConfig, repositoryId, command);
    }

    /**
     * Reads the files at a reference, projected to the editor root.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider identifier of the repository
     * @param ref the branch or commit to read from
     * @param includeTestArtifacts false for the student, true for the creator
     * @return the files at that reference
     */
    List<WorkspaceFile> getFiles(GitCourseConfig courseConfig, String repositoryId, String ref,
            boolean includeTestArtifacts);

    /**
     * Reads every file of a reference, without the editor projection.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider identifier of the repository
     * @param ref the branch or commit to read from
     * @return every file at that reference
     */
    List<WorkspaceFile> getRepositoryFiles(GitCourseConfig courseConfig, String repositoryId, String ref);

    /**
     * Lists every file-like entry of the tree of an exact commit with its mode, size and object id, without reading
     * any content. Directories are not listed. A listing the provider had to cut is refused, never returned partial.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider identifier of the repository
     * @param commitSha the full commit sha to list
     * @return the entries of the tree
     */
    default List<GitTreeEntry> listTree(GitCourseConfig courseConfig, String repositoryId, String commitSha) {
        throw new WorkspaceNotConfiguredException("The Git provider does not support tree listing");
    }

    /**
     * Reads the bytes of some regular files of an exact commit. An entry larger than the limit is left out of the
     * result instead of being read or truncated, so the caller can tell it was not read.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider identifier of the repository
     * @param commitSha the full commit sha the entries were listed from
     * @param entries the entries whose bytes are wanted
     * @param maxBytesPerBlob the largest blob that may be read
     * @return the bytes of every entry that was read, by path
     */
    default Map<String, byte[]> readBlobs(GitCourseConfig courseConfig, String repositoryId, String commitSha,
            List<GitTreeEntry> entries, int maxBytesPerBlob) {
        throw new WorkspaceNotConfiguredException("The Git provider does not support bounded blob reads");
    }

    /**
     * Resolves a branch or commit to the immutable commit it points at and to
     * the tree of that commit. Read-only; older adapters do not support it.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider identifier of the repository
     * @param ref the branch or commit sha to resolve
     * @return the commit sha and the root tree sha
     */
    default ResolvedGitRef resolveRef(GitCourseConfig courseConfig, String repositoryId, String ref) {
        throw new WorkspaceNotConfiguredException("The Git provider does not support reference resolution");
    }

    /**
     * Reports whether the adapter can prepare a commit and move a ref only when
     * it still points at the expected commit.
     * @return {@code true} when exact prepared ref updates are supported
     */
    default boolean supportsPreparedRefUpdate() {
        return false;
    }

    /**
     * Lists every branch of a repository with its current commit. It is the
     * authoritative full map the shared template CAS baselines and reconciles
     * against; older adapters do not support it.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider identifier of the repository
     * @return every branch ref and its commit
     */
    default List<GitBranchRef> listBranchRefs(GitCourseConfig courseConfig, String repositoryId) {
        throw new WorkspaceNotConfiguredException("The Git provider does not support listing branch refs");
    }

    /**
     * Creates the immutable commit object of a branch command without moving the
     * branch, so a writer can journal the candidate sha before the ref update.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider identifier of the repository
     * @param baseRef the branch or commit whose tree the commit is based on
     * @param command the commit command
     * @return the prepared commit and the base commit
     */
    default PreparedCommit prepareCommit(GitCourseConfig courseConfig, String repositoryId, String baseRef,
            CommitCommand command) {
        throw new WorkspaceNotConfiguredException("The Git provider does not support preparing a commit");
    }

    /**
     * Moves a branch only when it still points at the expected commit.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider identifier of the repository
     * @param branch the branch to update, without the {@code refs/heads/} prefix
     * @param expectedOldSha the commit the branch must still point at, or null/zero to create it
     * @param newSha the commit to point at, or null to delete the branch
     * @return the resulting commit
     */
    default CommitResult updateRefCas(GitCourseConfig courseConfig, String repositoryId, String branch,
            String expectedOldSha, String newSha) {
        throw new WorkspaceNotConfiguredException("The Git provider does not support a compare-and-swap ref update");
    }

    /**
     * Idempotently creates a branch from the head of another branch. A branch
     * that already exists is left untouched, so a retried call is safe.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider identifier of the repository
     * @param branch the branch to create
     * @param sourceBranch the branch whose head the new branch starts from
     */
    void ensureBranch(GitCourseConfig courseConfig, String repositoryId, String branch, String sourceBranch);

    /**
     * Idempotently gets or creates a private platform repository of the course organization, used
     * for the teacher re-correction snapshots. It is never a student repository: it is created with
     * an initial commit on {@code main} and no collaborators, and an existing one is reused.
     * @param courseConfig the course configuration without credentials
     * @param repositoryName the platform repository name, configured by the deployment
     * @return the existing or newly created repository
     */
    WorkspaceRepository getOrCreatePlatformRepository(GitCourseConfig courseConfig, String repositoryName);

    /**
     * Commits a complete set of files on a new branch of a platform repository, created from its
     * {@code main}, with a token restricted to that single repository.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider identifier of the platform repository
     * @param branch the branch to create and commit to
     * @param files every file of the snapshot
     * @param message the commit message
     * @return the resulting commit
     */
    CommitResult commitToPlatformRepository(GitCourseConfig courseConfig, String repositoryId, String branch,
            List<WorkspaceFile> files, String message);

    /**
     * Reads the commit history of the branch named by {@code ref}.
     * @param courseConfig the course configuration without credentials
     * @param repositoryId the provider identifier of the repository
     * @param ref the branch whose history is read
     * @param limit the maximum number of commits to return
     * @return the commit summaries, newest first
     */
    List<CommitSummary> getCommitHistory(GitCourseConfig courseConfig, String repositoryId, String ref, int limit);

    /**
     * Deletes a student repository only when it is proven to belong to the attempt
     * and to hold nothing but its provisioning snapshot. The adapter re-reads the
     * repository, its ownership marker, its references and its head before deleting;
     * an unproven ownership or any student work leaves it untouched.
     * @param courseConfig the authorized cohort configuration without credentials
     * @param repositoryName the reserved repository name of the attempt
     * @param expectedOwnershipMarker the exact marker stored in the repository description
     * @param expectedProviderRepositoryId the provider id stored at READY, or null when unknown
     * @param expectedHeadSha the bound workspace commit or the persisted generated head, null when unknown
     * @return what happened to the repository
     */
    default StudentRepositoryCleanupResult deleteOwnedStudentRepository(GitCourseConfig courseConfig,
            String repositoryName, String expectedOwnershipMarker, String expectedProviderRepositoryId,
            String expectedHeadSha) {
        throw new WorkspaceNotConfiguredException(
                "The Git provider does not support safe student repository cleanup");
    }

    /**
     * Reports the pre-flight status of a course without throwing on an expected
     * provider failure. The adapter resolves its own credentials and the port
     * never receives them, so the status only reports whether the credentials of
     * the course are accepted for that organization.
     * @param courseConfig the course configuration without credentials
     * @return the pre-flight status, which never carries a credential
     */
    WorkspaceGitStatus checkStatus(GitCourseConfig courseConfig);
}
