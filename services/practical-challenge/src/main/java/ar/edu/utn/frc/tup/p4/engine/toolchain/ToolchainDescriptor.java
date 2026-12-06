package ar.edu.utn.frc.tup.p4.engine.toolchain;

import java.util.Set;

/**
 * Data that binds one toolchain: the extensions that carry its solutions and
 * the sandbox runtime that executes them.
 *
 * <p>The two sandbox references are separate concepts and must not be merged:
 * the profile is what the remote sandbox runs, while the image is only a hint
 * for the development runner, which does not isolate the code.
 *
 * @param extensions file extensions that count as sources, without the dot
 * @param defaultSolutionFile name given to a solution sent as one code string
 * @param sandboxProfileId runtime profile the remote sandbox runs
 * @param sandboxImageId image hint of the development runner
 */
@SuppressWarnings("PMD.CommentSize")
public record ToolchainDescriptor(Set<String> extensions, String defaultSolutionFile,
        String sandboxProfileId, String sandboxImageId) {

    /**
     * Validates the descriptor where it is declared, not at the first
     * evaluation.
     * @throws IllegalArgumentException if a reference is missing or an
     *         extension keeps its leading dot
     */
    public ToolchainDescriptor {
        if (extensions == null || extensions.isEmpty()) {
            throw new IllegalArgumentException("A toolchain descriptor needs at least one extension");
        }
        for (String extension : extensions) {
            if (extension == null || extension.isBlank() || extension.startsWith(".")) {
                throw new IllegalArgumentException(
                        "A toolchain extension is written without the leading dot: " + extension);
            }
        }
        requireText(defaultSolutionFile, "default solution file");
        requireText(sandboxProfileId, "sandbox profile id");
        requireText(sandboxImageId, "sandbox image id");
    }

    private static void requireText(String value, String what) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("A toolchain descriptor needs a " + what);
        }
    }
}
