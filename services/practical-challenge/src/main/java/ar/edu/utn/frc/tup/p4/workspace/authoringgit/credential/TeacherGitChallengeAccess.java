package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential;

/**
 * Current server-side binding of a challenge to its owner and canonical
 * repository. The teacher Git proxy resolves it on every request instead of
 * trusting a repository URL carried by the client.
 *
 * @param challengeId id of the challenge
 * @param ownerUserId id of the professor that currently owns the challenge
 * @param canonicalRepositoryUrl exact repository URL of the challenge template
 * @param repositorySlug standard repository name used as the local clone folder
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitChallengeAccess(
        String challengeId,
        String ownerUserId,
        String canonicalRepositoryUrl,
        String repositorySlug) {
}
