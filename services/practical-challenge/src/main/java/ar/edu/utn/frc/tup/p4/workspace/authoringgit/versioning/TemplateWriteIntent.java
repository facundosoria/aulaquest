package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import java.util.List;

/**
 * What the owner observed after acquiring the guard and what it intends to
 * change. The observation is the complete upstream branch map; the required
 * map covers every touched ref, using {@link TemplateRef#ZERO_SHA} for a branch
 * that is absent.
 *
 * @param observedRefs complete upstream branch map read after acquiring the guard
 * @param requiredObservedRefs old sha required for every touched ref, zero when absent
 * @param changes journaled changes; a web CONTENT change carries no new sha yet
 */
@SuppressWarnings("PMD.CommentSize")
public record TemplateWriteIntent(TemplateRefMap observedRefs, java.util.Map<String, String> requiredObservedRefs,
        List<TemplateRefChange> changes) {

    /**
     * Copies the required refs and the changes.
     * @param requiredObservedRefs required old shas
     * @param changes journaled changes
     */
    @SuppressWarnings("PMD.UnusedAssignment") // Compact record parameters initialize their implicit fields.
    public TemplateWriteIntent {
        requiredObservedRefs = requiredObservedRefs == null
                ? java.util.Map.of() : java.util.Map.copyOf(requiredObservedRefs);
        changes = changes == null ? List.of() : List.copyOf(changes);
    }
}
