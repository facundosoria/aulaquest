package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import java.util.function.Function;

/**
 * Resolves a secret from an inline value, from the name of an environment
 * variable or from a filesystem path. Escaped {@code \n} sequences are
 * normalised back into real line breaks, which is what multi-line PEM keys
 * need. The reference prefix handling is shared with every store through
 * {@link AbstractSecretStore}.
 */
public class EnvSecretStore extends AbstractSecretStore {

    /**
     * Environment lookup used to read environment variables.
     */
    private final Function<String, String> environment;

    /**
     * Creates the store backed by the real process environment.
     */
    public EnvSecretStore() {
        this(System::getenv);
    }

    /**
     * Creates the store with an environment lookup, so it can be tested
     * without touching the real process environment.
     * @param environmentLookup the environment lookup function
     */
    public EnvSecretStore(Function<String, String> environmentLookup) {
        this.environment = environmentLookup;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    protected String environmentValue(String name) {
        return environment.apply(name);
    }

    /**
     * {@inheritDoc}
     * A bare reference is the name of an environment variable.
     */
    @Override
    protected String resolveBare(String reference) {
        return environment.apply(reference);
    }
}
