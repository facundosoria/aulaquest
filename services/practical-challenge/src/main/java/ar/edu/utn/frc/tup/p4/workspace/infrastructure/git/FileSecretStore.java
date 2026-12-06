package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

/**
 * Reads a secret from a file mounted at a known path, the classic pattern for
 * Docker secrets and mounted service-account keys. The reference prefix
 * handling is shared with the other stores through
 * {@link AbstractSecretStore}, so a {@code file:} prefix is stripped here too,
 * and escaped newline sequences are normalised with the same rule, so a
 * single-line file that carries a PEM key as {@code \n} works as well.
 */
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class FileSecretStore extends AbstractSecretStore {

    /**
     * {@inheritDoc}
     * The file store does not resolve environment variables.
     */
    @Override
    protected String environmentValue(String name) {
        return null;
    }

    /**
     * {@inheritDoc}
     * A bare reference is the path of the secret file.
     */
    @Override
    protected String resolveBare(String reference) {
        return readFile(reference);
    }
}
