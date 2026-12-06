package ar.edu.utn.frc.tup.p4.workspace.domain;

import java.util.Locale;

/**
 * Compares a template snapshot with a generated repository. A generated
 * {@code main} gets a new initial commit but keeps the tree of the base it was
 * generated from, so equal tree shas mean the editor was seeded with exactly
 * the content the repository started with.
 */
@SuppressWarnings("PMD.CommentSize")
public final class TemplateBaseline {

    private TemplateBaseline() {
    }

    /**
     * Tells whether the tree of a generated repository equals the snapshot tree.
     * @param snapshot the snapshot the editor was seeded with, may be null
     * @param generatedTreeSha the tree sha of the generated repository head, may be null
     * @return true only when both tree shas are present and equal
     */
    public static boolean matches(TemplateSnapshot snapshot, String generatedTreeSha) {
        if (snapshot == null || isBlank(snapshot.treeSha()) || isBlank(generatedTreeSha)) {
            return false;
        }
        return snapshot.treeSha().trim().toLowerCase(Locale.ROOT)
                .equals(generatedTreeSha.trim().toLowerCase(Locale.ROOT));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
