package ar.edu.utn.frc.tup.p4.workspace.application;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidWorkspacePathException;

/**
 * Validates the Git reference a repository is hydrated from: a branch name or
 * a commit sha. The reference is interpolated into the provider request path,
 * so only the characters a branch or a sha can contain are accepted; anything
 * else is rejected with the exception the module maps to a bad request.
 */
final class GitRefValidator {

    /**
     * Pattern of a valid branch name or commit sha: letters, digits, dot,
     * underscore, hyphen and slash. It excludes the characters that would
     * break or redirect the interpolated URL such as {@code ?}, {@code #},
     * space and {@code %}.
     */
    private static final String ALLOWED_PATTERN = "^[A-Za-z0-9._/-]+$";

    /**
     * Sequence that points to the parent directory, never part of a branch or
     * a commit sha and a path traversal risk once interpolated in a URL.
     */
    private static final String PARENT_SEGMENT = "..";

    private GitRefValidator() {
    }

    /**
     * Validates a reference before it is interpolated into a provider path.
     * @param reference the branch name or commit sha, may be null or blank
     * @return the reference unchanged when it is valid or absent
     * @throws InvalidWorkspacePathException when the reference is not valid
     */
    static String validate(String reference) {
        if (reference == null || reference.isBlank()) {
            return reference;
        }
        if (!reference.matches(ALLOWED_PATTERN) || reference.contains(PARENT_SEGMENT)) {
            throw new InvalidWorkspacePathException(
                    "The Git reference is not a valid branch or commit sha: " + reference);
        }
        return reference;
    }
}
