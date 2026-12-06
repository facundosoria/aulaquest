package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git;

/**
 * Normalisation shared by the secret stores. An environment value or a
 * single-line mounted file often carries a multi-line PEM key as escaped
 * {@code \n} sequences, so every store turns those back into real line breaks
 * and both stores behave the same.
 */
final class SecretValues {

    private SecretValues() {
    }

    /**
     * Normalises escaped backslash-n and backslash-r sequences into real line
     * breaks.
     * @param raw the raw secret value, may be null
     * @return the normalised value, or null when the input is null
     */
    static String normalizeNewlines(String raw) {
        if (raw == null) {
            return null;
        }
        return raw.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\\r", "\n");
    }
}
