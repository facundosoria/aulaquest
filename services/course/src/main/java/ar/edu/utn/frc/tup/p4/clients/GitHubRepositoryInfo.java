package ar.edu.utn.frc.tup.p4.clients;

/**
 * What GitHub reports about a repository.
 *
 * @param owner owner, as GitHub spells it
 * @param name name, as GitHub spells it
 * @param defaultBranch branch used when the teacher names no ref
 * @param description description, or {@code null}
 * @param privateRepository whether GitHub only shows it with a token
 */
@SuppressWarnings("PMD.CommentSize")
public record GitHubRepositoryInfo(String owner, String name, String defaultBranch, String description,
                                   boolean privateRepository) {

    /**
     * A public repository.
     *
     * @param repoOwner owner, as GitHub spells it
     * @param repoName name, as GitHub spells it
     * @param branch branch used when the teacher names no ref
     * @param text description, or {@code null}
     */
    public GitHubRepositoryInfo(String repoOwner, String repoName, String branch, String text) {
        this(repoOwner, repoName, branch, text, false);
    }
}
