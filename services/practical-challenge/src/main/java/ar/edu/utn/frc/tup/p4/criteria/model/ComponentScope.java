package ar.edu.utn.frc.tup.p4.criteria.model;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;

/**
 * What a criterion measures when it points at a component of a challenge composition: the files under the
 * component root, read with the component language.
 *
 * @param id component identifier in the composition
 * @param root repository directory that holds its files; {@code .} or empty means the whole repository
 * @param language language its files are measured with
 * @param function logical function of the component (BACKEND or FRONTEND), or null when unknown
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.LiteralsFirstInComparisons"})
public record ComponentScope(String id, String root, ProgrammingLanguage language, String function) {

    /**
     * A component whose function is not reported.
     * @param scopeId component identifier in the composition
     * @param scopeRoot repository directory that holds its files
     * @param scopeLanguage language its files are measured with
     */
    public ComponentScope(String scopeId, String scopeRoot, ProgrammingLanguage scopeLanguage) {
        this(scopeId, scopeRoot, scopeLanguage, null);
    }

    /**
     * Whether a file belongs to the component.
     * @param path file path, relative to the repository root
     * @return true when it is under the component root
     */
    public boolean contains(String path) {
        return contains(root, path);
    }

    /**
     * Whether a file is under a root.
     * @param root component root, {@code .} or empty for the whole repository
     * @param path file path
     * @return true when it is under the root
     */
    public static boolean contains(String root, String path) {
        if (path == null) {
            return false;
        }
        String base = normalize(root);
        String file = normalize(path);
        return base.isEmpty() || file.equals(base) || file.startsWith(base + "/");
    }

    /**
     * The files of a list that belong to a root.
     * @param root component root
     * @param paths candidate paths
     * @return the ones under the root, in the same order
     */
    public static List<String> under(String root, List<String> paths) {
        return paths.stream().filter(path -> contains(root, path)).toList();
    }

    private static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String clean = value.replace("\\", "/").strip();
        while (clean.startsWith("./")) {
            clean = clean.substring(2);
        }
        while (clean.startsWith("/")) {
            clean = clean.substring(1);
        }
        while (clean.endsWith("/")) {
            clean = clean.substring(0, clean.length() - 1);
        }
        return clean.equals(".") ? "" : clean;
    }
}
