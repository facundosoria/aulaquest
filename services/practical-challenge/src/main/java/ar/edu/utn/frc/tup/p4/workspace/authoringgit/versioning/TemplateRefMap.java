package ar.edu.utn.frc.tup.p4.workspace.authoringgit.versioning;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Immutable complete map of the {@code refs/heads/*} branches of a template
 * repository. An absent branch is a deletion, never a missing observation: a
 * version always keeps the whole map so the history cannot be reconstructed
 * from deltas.
 */
public final class TemplateRefMap {

    /** Complete branch map, ordered by full ref name. */
    private final Map<String, String> refValues;

    /**
     * Copies and validates a full branch map.
     * @param branches branch ref name to commit sha; null is the empty map
     */
    public TemplateRefMap(Map<String, String> branches) {
        Map<String, String> sorted = new TreeMap<>();
        if (branches != null) {
            branches.forEach((refName, sha) -> {
                TemplateRef.requireBranchRef(refName);
                TemplateRef.requireCommitSha(sha);
                sorted.put(refName, sha);
            });
        }
        this.refValues = Map.copyOf(sorted);
    }

    /**
     * Returns an empty map.
     * @return the empty map
     */
    public static TemplateRefMap empty() {
        return new TemplateRefMap(Map.of());
    }

    /**
     * Builds a map from branches.
     * @param branches the full branch branches
     * @return the map
     */
    public static TemplateRefMap of(List<TemplateRef> branches) {
        Map<String, String> map = new LinkedHashMap<>();
        if (branches != null) {
            branches.forEach(ref -> map.put(ref.refName(), ref.commitSha()));
        }
        return new TemplateRefMap(map);
    }

    /**
     * Returns the branch map, ordered by ref name.
     * @return an unmodifiable map
     */
    public Map<String, String> refs() {
        return refValues;
    }

    /**
     * Reads a branch sha.
     * @param refName the full branch ref name
     * @return the sha, or empty when the branch does not exist
     */
    public Optional<String> sha(String refName) {
        return Optional.ofNullable(refValues.get(refName));
    }

    /**
     * Returns the sha or Git's zero sha when the branch is absent.
     * @param refName the full branch ref name
     * @return the sha or {@link TemplateRef#ZERO_SHA}
     */
    public String shaOrZero(String refName) {
        return refValues.getOrDefault(refName, TemplateRef.ZERO_SHA);
    }

    /**
     * Tells whether the branch exists.
     * @param refName the full branch ref name
     * @return {@code true} when the map carries it
     */
    public boolean contains(String refName) {
        return refValues.containsKey(refName);
    }

    /**
     * Returns a copy with one branch set.
     * @param refName full branch ref name
     * @param commitSha full commit sha
     * @return the new map
     */
    public TemplateRefMap with(String refName, String commitSha) {
        Map<String, String> copy = new LinkedHashMap<>(refValues);
        copy.put(refName, commitSha);
        return new TemplateRefMap(copy);
    }

    /**
     * Returns a copy without one branch.
     * @param refName full branch ref name
     * @return the new map
     */
    public TemplateRefMap without(String refName) {
        Map<String, String> copy = new LinkedHashMap<>(refValues);
        copy.remove(refName);
        return new TemplateRefMap(copy);
    }

    /**
     * Tells whether another map carries exactly the same branches and shas.
     * @param other the map to compare, may be null
     * @return {@code true} when both maps are equal
     */
    public boolean sameAs(TemplateRefMap other) {
        return other != null && refValues.equals(other.refValues);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof TemplateRefMap map && refValues.equals(map.refValues);
    }

    @Override
    public int hashCode() {
        return refValues.hashCode();
    }

    @Override
    public String toString() {
        return "TemplateRefMap" + refValues;
    }
}
