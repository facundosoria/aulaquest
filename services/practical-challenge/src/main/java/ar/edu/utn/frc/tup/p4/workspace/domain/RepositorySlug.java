package ar.edu.utn.frc.tup.p4.workspace.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;

import java.util.ArrayList;
import java.util.List;

/**
 * Owner and name of a repository, resolved from the reference stored by the
 * module. A challenge stores its template repository as a URL, while the
 * provider addresses a repository by an owner and a name pair (for example in
 * the generate call), so this helper centralizes the translation and rejects a
 * reference it cannot parse.
 *
 * @param owner the organization or user that owns the repository
 * @param name the repository name
 */
@SuppressWarnings("PMD.CommentSize")
public record RepositorySlug(String owner, String name) {

    /**
     * Separator between the scheme and the authority of an absolute URL.
     */
    private static final String SCHEME_SEPARATOR = "://";

    /**
     * Suffix of a clonable repository URL.
     */
    private static final String GIT_SUFFIX = ".git";

    /**
     * Path separator of a repository reference.
     */
    private static final String PATH_SEPARATOR = "/";

    /**
     * Number of parts a repository reference must contain: owner and name.
     */
    private static final int MINIMUM_PARTS = 2;

    /**
     * Resolves the owner and the name from a repository URL or slug. The
     * reference may be an absolute URL ({@code https://host/owner/name}), an
     * scp-like reference ({@code git@host:owner/name}) or a plain slug
     * ({@code owner/name}); the last two path segments are the owner and the
     * name, so a nested group path also resolves.
     * @param repository the repository reference, may be null
     * @return the owner and the name
     * @throws ProviderClientException when the reference is missing or does
     *         not contain an owner and a name
     */
    public static RepositorySlug of(String repository) {
        if (repository == null || repository.isBlank()) {
            throw new ProviderClientException("The repository reference is missing");
        }
        String value = repository.trim();
        int schemeIndex = value.indexOf(SCHEME_SEPARATOR);
        if (schemeIndex >= 0) {
            value = value.substring(schemeIndex + SCHEME_SEPARATOR.length());
        }
        value = value.replace(':', '/');
        if (value.endsWith(GIT_SUFFIX)) {
            value = value.substring(0, value.length() - GIT_SUFFIX.length());
        }
        List<String> parts = new ArrayList<>();
        for (String part : value.split(PATH_SEPARATOR)) {
            if (!part.isBlank()) {
                parts.add(part);
            }
        }
        if (parts.size() < MINIMUM_PARTS) {
            throw new ProviderClientException("The repository reference is not valid");
        }
        return new RepositorySlug(parts.get(parts.size() - MINIMUM_PARTS), parts.get(parts.size() - 1));
    }
}
