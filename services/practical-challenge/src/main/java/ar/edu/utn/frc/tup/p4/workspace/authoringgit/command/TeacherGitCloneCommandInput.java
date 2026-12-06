package ar.edu.utn.frc.tup.p4.workspace.authoringgit.command;

import java.time.Instant;

/**
 * Everything the server knows when it prints the one-use command a teacher pastes to clone the
 * template of a challenge on their own PC.
 *
 * <p>The bootstrap code is a one-use secret tied to the teacher and the challenge. It may travel
 * inside the command because it is consumed by the exchange and expires in minutes. The reusable
 * device credential does not exist yet: the script receives it from the exchange and stores it in
 * Git Credential Manager, never in this record.
 *
 * @param bootstrapCode the one-use bootstrap code, opaque and URL-safe
 * @param exchangeUrl the HTTPS endpoint that consumes the bootstrap and answers the device credential
 * @param cloneUrl the clean HTTPS URL the teacher's Git client clones; it never carries credentials
 * @param repositorySlug the persisted standard repository name used as the local folder
 * @param expiresAt the instant the bootstrap stops being usable, shown to the teacher
 */
@SuppressWarnings("PMD.CommentSize")
public record TeacherGitCloneCommandInput(
        String bootstrapCode,
        String exchangeUrl,
        String cloneUrl,
        String repositorySlug,
        Instant expiresAt) {

    /**
     * Redacts the one-use bootstrap so a logged input never leaks it.
     * @return a description with the bootstrap replaced by {@code ***}
     */
    @Override
    public String toString() {
        return "TeacherGitCloneCommandInput[bootstrapCode=***, exchangeUrl=" + exchangeUrl
                + ", cloneUrl=" + cloneUrl + ", repositorySlug=" + repositorySlug
                + ", expiresAt=" + expiresAt + "]";
    }
}
