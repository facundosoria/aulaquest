package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.WorkspaceException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Base of the secret stores. It owns the reference prefix handling shared by
 * every store: an {@code inline:} value, an {@code env:} name and a
 * {@code file:} path are understood by all of them, so a store never reads a
 * raw reference that still carries its prefix. The concrete store only decides
 * how a bare reference and an environment name are resolved.
 */
@SuppressWarnings("PMD.AtLeastOneConstructor")
abstract class AbstractSecretStore implements SecretStore {

    /**
     * Prefix that marks a reference whose value is provided inline.
     */
    private static final String INLINE_PREFIX = "inline:";

    /**
     * Prefix that marks a reference that names an environment variable.
     */
    private static final String ENV_PREFIX = "env:";

    /**
     * Prefix that marks a reference that points to a filesystem path.
     */
    private static final String FILE_PREFIX = "file:";

    /**
     * {@inheritDoc}
     * The prefixes are stripped before the value is resolved, so a store that
     * receives {@code file:/run/secrets/key} reads the file at
     * {@code /run/secrets/key} and not a path that contains the prefix.
     */
    @Override
    public Optional<String> read(String reference) {
        if (reference == null || reference.isBlank()) {
            return Optional.empty();
        }
        if (reference.startsWith(INLINE_PREFIX)) {
            return ofNormalized(reference.substring(INLINE_PREFIX.length()));
        }
        if (reference.startsWith(ENV_PREFIX)) {
            return ofNormalized(environmentValue(reference.substring(ENV_PREFIX.length())));
        }
        if (reference.startsWith(FILE_PREFIX)) {
            return ofNormalized(readFile(reference.substring(FILE_PREFIX.length())));
        }
        return ofNormalized(resolveBare(reference));
    }

    /**
     * Resolves the name of an environment variable.
     * @param name the variable name, without the {@code env:} prefix
     * @return the variable value, or null when it is not set
     */
    protected abstract String environmentValue(String name);

    /**
     * Resolves a reference that carries no known prefix.
     * @param reference the raw reference
     * @return the resolved value, or null when it cannot be resolved
     */
    protected abstract String resolveBare(String reference);

    /**
     * Wraps a raw value, normalising its escaped newlines and keeping a null
     * value as an empty result.
     * @param raw the raw secret value, may be null
     * @return the normalised value, or empty when the input is null
     */
    protected static Optional<String> ofNormalized(String raw) {
        return Optional.ofNullable(SecretValues.normalizeNewlines(raw));
    }

    /**
     * Reads a secret from a filesystem path.
     * @param path the path of the secret file
     * @return the file content
     * @throws WorkspaceException when the file cannot be read
     */
    protected static String readFile(String path) {
        try {
            return Files.readString(Path.of(path), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new WorkspaceException("The secret file referenced by the configuration could not be read", e);
        }
    }
}
