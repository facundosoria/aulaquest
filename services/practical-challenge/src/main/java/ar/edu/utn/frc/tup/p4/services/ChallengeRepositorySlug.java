package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidRepositoryNameException;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deterministic, readable repository name of a challenge template. The first
 * candidate joins the normalized title and the professor GitHub login; later
 * candidates only append a collision ordinal, never a random suffix.
 */
public final class ChallengeRepositorySlug {

    /** Maximum repository name accepted for a challenge template. */
    private static final int MAX_REPOSITORY_NAME_LENGTH = 75;

    /** Maximum length of a GitHub login. */
    private static final int MAX_GITHUB_USERNAME_LENGTH = 39;

    /** Separator between the readable title and the professor login. */
    private static final String SEPARATOR = "-";

    /** Lowest accepted collision ordinal. */
    private static final int MIN_COLLISION_ORDINAL = 1;

    /** Smallest title room left after reserving the login and suffix. */
    private static final int MIN_TITLE_LENGTH = 1;

    /** GitHub login grammar: alphanumeric edges and no consecutive hyphens. */
    private static final Pattern GITHUB_USERNAME =
            Pattern.compile("[a-z0-9](?:[a-z0-9]|-(?=[a-z0-9])){0,38}");

    private ChallengeRepositorySlug() {
    }

    /**
     * Builds the candidate template name for a collision ordinal.
     * @param title challenge title
     * @param githubUsername professor GitHub login
     * @param collisionOrdinal 1 for the base name, 2 or more for a retry
     * @return a repository name of at most 75 characters
     * @throws InvalidRepositoryNameException when the name is unusable
     */
    public static String templateName(String title, String githubUsername, int collisionOrdinal) {
        if (collisionOrdinal < MIN_COLLISION_ORDINAL) {
            throw new InvalidRepositoryNameException("The collision ordinal must be positive");
        }
        String username = normalizedUsername(githubUsername);
        String normalizedTitle = normalizedTitle(title);
        String suffix = collisionOrdinal == 1 ? "" : SEPARATOR + collisionOrdinal;
        int maxTitleLength = MAX_REPOSITORY_NAME_LENGTH - SEPARATOR.length() - username.length() - suffix.length();
        if (maxTitleLength < MIN_TITLE_LENGTH) {
            throw new InvalidRepositoryNameException("The professor GitHub login leaves no room for a title");
        }
        String base = normalizedTitle;
        if (base.length() > maxTitleLength) {
            base = base.substring(0, maxTitleLength).replaceAll("-+$", "");
        }
        if (base.isEmpty()) {
            throw new InvalidRepositoryNameException("The title has no usable characters");
        }
        return base + SEPARATOR + username + suffix;
    }

    /**
     * Normalizes the full title without truncating it, for the immutable
     * reservation seed.
     * @param title challenge title
     * @return the normalized ASCII kebab title
     * @throws InvalidRepositoryNameException when the title has no usable characters
     */
    static String titleSeed(String title) {
        return normalizedTitle(title);
    }

    /**
     * Validates and normalizes a professor GitHub login.
     * @param githubUsername professor login
     * @return the lowercase login
     * @throws InvalidRepositoryNameException when the login is absent or invalid
     */
    static String normalizedUsername(String githubUsername) {
        String username = githubUsername == null ? "" : githubUsername.trim().toLowerCase(Locale.ROOT);
        if (username.length() > MAX_GITHUB_USERNAME_LENGTH || !GITHUB_USERNAME.matcher(username).matches()) {
            throw new InvalidRepositoryNameException("The professor GitHub login is invalid");
        }
        return username;
    }

    private static String normalizedTitle(String title) {
        String normalized = Normalizer.normalize(title == null ? "" : title, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", SEPARATOR)
                .replaceAll("^-+|-+$", "");
        if (normalized.isEmpty()) {
            throw new InvalidRepositoryNameException("The title has no usable characters");
        }
        return normalized;
    }
}
