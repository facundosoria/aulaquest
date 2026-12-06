package ar.edu.utn.frc.tup.p4.clients;

import java.util.regex.Pattern;

/**
 * Token a teacher pastes to publish a private repository. It is used for the
 * calls of that one request and then dropped: it is never saved, logged or
 * sent anywhere but GitHub's API.
 *
 * @param value the token as GitHub issued it
 */
public record GitHubToken(String value) {

    /** A fine-grained token, or a classic one. */
    private static final Pattern FORMAT = Pattern.compile("github_pat_\\w{22,240}|ghp_[A-Za-z0-9]{36,240}");

    /**
     * Rejects a value that cannot be a GitHub token.
     */
    public GitHubToken {
        if (!isWellFormed(value)) {
            throw new IllegalArgumentException("Not a GitHub token");
        }
    }

    /**
     * @param value text to check
     * @return true when it has the shape of a GitHub personal access token
     */
    public static boolean isWellFormed(String value) {
        return value != null && FORMAT.matcher(value).matches();
    }

    @Override
    public String toString() {
        // The token must never reach a log through this record.
        return "GitHubToken[***]";
    }
}
