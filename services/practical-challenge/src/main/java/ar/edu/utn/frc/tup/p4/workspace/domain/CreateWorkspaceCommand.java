package ar.edu.utn.frc.tup.p4.workspace.domain;

/**
 * Command that provisions the dedicated repository of an attempt.
 * @param templateRepository the exercise template to generate from
 * @param repositoryName the name of the repository to create
 * @param branch the repository's main branch
 * @param studentId the owner of the attempt
 * @param accessLevel the access level granted to the student
 * @param courseId the course the challenge belongs to
 * @param ownershipMarker the exact provider marker that proves this attempt owns the repository
 */
@SuppressWarnings("PMD.CommentSize")
public record CreateWorkspaceCommand(String templateRepository, String repositoryName, String branch,
        String studentId, AccessLevel accessLevel, String courseId, String ownershipMarker) {

    /**
     * Creates a command without an ownership marker, kept for the same-source
     * path and its existing fixtures. The split source/destination path
     * requires a non-blank marker.
     * @param templateRepositoryValue the exercise template to generate from
     * @param repositoryNameValue the name of the repository to create
     * @param branchValue the repository's main branch
     * @param studentIdValue the owner of the attempt
     * @param accessLevelValue the access level granted to the student
     * @param courseIdValue the course the challenge belongs to
     */
    public CreateWorkspaceCommand(String templateRepositoryValue, String repositoryNameValue, String branchValue,
            String studentIdValue, AccessLevel accessLevelValue, String courseIdValue) {
        this(templateRepositoryValue, repositoryNameValue, branchValue, studentIdValue, accessLevelValue,
                courseIdValue, null);
    }
}
