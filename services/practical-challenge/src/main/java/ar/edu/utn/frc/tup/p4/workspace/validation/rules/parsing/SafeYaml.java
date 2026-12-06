package ar.edu.utn.frc.tup.p4.workspace.validation.rules.parsing;

import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Parses a YAML descriptor with the safe constructor, so no class is ever instantiated, and with small limits on
 * aliases, nesting and size. A document whose aliases make it refer to itself is refused too: it would loop any
 * consumer that walks it.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.PreserveStackTrace"})
public final class SafeYaml {

    /** Most aliases of collections. */
    private static final int MAX_ALIASES = 10;

    /** Deepest nesting. */
    private static final int MAX_NESTING = 50;

    /** Largest document, in code points. */
    private static final int MAX_CODE_POINTS = 262_144;

    /** Deepest walk when looking for a cycle. */
    private static final int MAX_WALK_DEPTH = 200;

    private SafeYaml() {
    }

    /**
     * Parses the text.
     * @param text the YAML text
     * @return the loaded value: a map, a list or a scalar; null for an empty document
     * @throws DescriptorRejectedException when the YAML is malformed, expands too much or contains a cycle
     */
    public static Object parse(String text) {
        LoaderOptions options = new LoaderOptions();
        options.setMaxAliasesForCollections(MAX_ALIASES);
        options.setAllowRecursiveKeys(false);
        options.setNestingDepthLimit(MAX_NESTING);
        options.setCodePointLimit(MAX_CODE_POINTS);
        options.setAllowDuplicateKeys(false);
        Object loaded;
        try {
            loaded = new Yaml(new SafeConstructor(options)).load(text);
        } catch (RuntimeException failure) {
            throw new DescriptorRejectedException("The YAML is not well formed or expands beyond the supported limits");
        }
        if (hasCycle(loaded, java.util.Collections.newSetFromMap(new IdentityHashMap<>()), 0)) {
            throw new DescriptorRejectedException("The YAML refers to itself through its aliases");
        }
        return loaded;
    }

    private static boolean hasCycle(Object node, Set<Object> path, int depth) {
        if (depth > MAX_WALK_DEPTH) {
            return true;
        }
        Collection<?> children;
        if (node instanceof Map<?, ?> map) {
            children = map.values();
        } else if (node instanceof Collection<?> collection) {
            children = collection;
        } else {
            return false;
        }
        if (!path.add(node)) {
            return true;
        }
        for (Object child : children) {
            if (hasCycle(child, path, depth + 1)) {
                return true;
            }
        }
        path.remove(node);
        return false;
    }
}
