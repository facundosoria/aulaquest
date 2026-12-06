package ar.edu.utn.frc.tup.p4.workspace.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProfessorGitNotConfiguredException;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Git author identity of a professor, resolved from Users once before an
 * authoring operation.
 * @param githubUsername the linked GitHub login, normalized to lowercase
 * @param authorEmail the author email used for Git commits
 */
public record ProfessorIdentity(String githubUsername, String authorEmail) {

    /** Maximum length of a GitHub login. */
    private static final int MAX_GITHUB_USERNAME_LENGTH = 39;

    /** GitHub login grammar: alphanumeric edges and no consecutive hyphens. */
    private static final Pattern GITHUB_USERNAME =
            Pattern.compile("[a-z0-9](?:[a-z0-9]|-(?=[a-z0-9])){0,38}");

    /** Complete author email with a local part, domain and top-level domain. */
    private static final Pattern AUTHOR_EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

    /**
     * Validates and normalizes the identity.
     * @throws ProfessorGitNotConfiguredException when identity is unusable
     */
    public ProfessorIdentity {
        String username = githubUsername == null ? "" : githubUsername.trim().toLowerCase(Locale.ROOT);
        String email = authorEmail == null ? "" : authorEmail.trim();
        if (!GITHUB_USERNAME.matcher(username).matches()
                || username.length() > MAX_GITHUB_USERNAME_LENGTH
                || !AUTHOR_EMAIL.matcher(email).matches()) {
            throw new ProfessorGitNotConfiguredException();
        }
        githubUsername = username;
        authorEmail = email;
    }
}
