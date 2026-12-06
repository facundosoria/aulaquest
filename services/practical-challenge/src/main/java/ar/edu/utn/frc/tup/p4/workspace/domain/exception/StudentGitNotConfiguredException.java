package ar.edu.utn.frc.tup.p4.workspace.domain.exception;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;

import java.util.Locale;
import java.util.Objects;

/**
 * The student has no Git account configured for the provider of the course they
 * are trying to work on. It is a business prerequisite, not a dependency
 * failure: the Users service answered and its answer carries no usable account.
 */
public class StudentGitNotConfiguredException extends WorkspaceException {

    /**
     * Serial version identifier for the exception serialization.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Provider the course requires.
     */
    private final GitProviderType provider;

    /**
     * Creates the failure for a provider.
     * @param providerType the provider of the course
     */
    public StudentGitNotConfiguredException(GitProviderType providerType) {
        super("The student has no Git account configured for the course provider");
        this.provider = Objects.requireNonNull(providerType, "providerType");
    }

    /**
     * Returns the provider the course requires.
     * @return the provider type
     */
    public GitProviderType providerType() {
        return provider;
    }

    /**
     * Returns the normalized lowercase provider value used on the wire.
     * @return the lowercase provider name
     */
    public String providerSlug() {
        return provider.name().toLowerCase(Locale.ROOT);
    }
}
