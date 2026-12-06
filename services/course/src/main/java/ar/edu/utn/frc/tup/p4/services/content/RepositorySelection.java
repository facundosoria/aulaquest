package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.clients.GitHubTree;
import ar.edu.utn.frc.tup.p4.entities.CourseContent;
import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryEntry;
import ar.edu.utn.frc.tup.p4.entities.CourseContentRepositoryRule;
import ar.edu.utn.frc.tup.p4.entities.RepositoryRuleType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What a teacher chose to publish of a repository: each rule names a file or
 * a folder with everything inside, and an exclude wins inside an include.
 *
 * @param includes paths that are published; empty for the whole repository
 * @param excludes paths that are left out
 */
public record RepositorySelection(List<String> includes, List<String> excludes) {

    /** Most rules of each kind, so a selection never grows without limit. */
    static final int MAX_RULES = 500;

    /** Separator of path segments. */
    private static final String SLASH = "/";

    /**
     * Copies and sorts the lists, so the same selection has the same value
     * regardless of the order the teacher sent or the database returned.
     */
    public RepositorySelection {
        includes = sortedCopy(includes);
        excludes = sortedCopy(excludes);
    }

    private static List<String> sortedCopy(List<String> values) {
        List<String> copy = new ArrayList<>(values);
        copy.sort(String::compareTo);
        return List.copyOf(copy);
    }

    /**
     * @return the whole repository
     */
    public static RepositorySelection all() {
        return new RepositorySelection(List.of(), List.of());
    }

    /**
     * Reads the rules a teacher sent; outer slashes and blanks around are ignored.
     *
     * @param rawIncludes paths to publish, or {@code null}
     * @param rawExcludes paths to leave out, or {@code null}
     * @return the selection, without repeated paths
     */
    public static RepositorySelection of(List<String> rawIncludes, List<String> rawExcludes) {
        return new RepositorySelection(clean(rawIncludes), clean(rawExcludes));
    }

    /**
     * @param rules the saved rules of a content
     * @return the selection they make
     */
    public static RepositorySelection fromRules(List<CourseContentRepositoryRule> rules) {
        List<String> includes = new ArrayList<>();
        List<String> excludes = new ArrayList<>();
        for (CourseContentRepositoryRule rule : rules) {
            (rule.getRuleType() == RepositoryRuleType.INCLUDE ? includes : excludes).add(rule.getPath());
        }
        return new RepositorySelection(includes, excludes);
    }

    /**
     * @return true when the whole repository is published
     */
    public boolean isAll() {
        return includes.isEmpty() && excludes.isEmpty();
    }

    /**
     * @param path a file of the repository
     * @return true when the selection publishes it
     */
    public boolean keeps(String path) {
        return (includes.isEmpty() || names(includes, path)) && !names(excludes, path);
    }

    /**
     * Keeps the files the selection publishes and the folders that hold them,
     * in the order of the tree.
     *
     * @param tree the whole tree of a commit
     * @return the part of it that is published
     */
    public List<GitHubTree.Entry> apply(List<GitHubTree.Entry> tree) {
        if (isAll()) {
            return tree;
        }
        Set<String> folders = new HashSet<>();
        for (GitHubTree.Entry entry : tree) {
            if (!entry.directory() && keeps(entry.path())) {
                addFolders(entry.path(), folders);
            }
        }
        return tree.stream()
                .filter(entry -> entry.directory() ? folders.contains(entry.path()) : keeps(entry.path()))
                .toList();
    }

    /**
     * @param content content the rules belong to
     * @return one rule per path, to save
     */
    public List<CourseContentRepositoryRule> toRules(CourseContent content) {
        List<CourseContentRepositoryRule> rules = new ArrayList<>(includes.size() + excludes.size());
        includes.forEach(path -> rules.add(new CourseContentRepositoryRule(content, RepositoryRuleType.INCLUDE, path)));
        excludes.forEach(path -> rules.add(new CourseContentRepositoryRule(content, RepositoryRuleType.EXCLUDE, path)));
        return rules;
    }

    // A rule names a path when it is that path or one of the folders above it.
    private static boolean names(List<String> rules, String path) {
        for (String rule : rules) {
            if (path.equals(rule) || path.startsWith(rule + SLASH)) {
                return true;
            }
        }
        return false;
    }

    private static void addFolders(String path, Set<String> folders) {
        int slash = path.lastIndexOf('/');
        while (slash > 0) {
            String folder = path.substring(0, slash);
            if (!folders.add(folder)) {
                return;
            }
            slash = folder.lastIndexOf('/');
        }
    }

    private static List<String> clean(List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        if (raw.size() > MAX_RULES) {
            throw RepositoryErrors.selectionInvalid();
        }
        Set<String> paths = new LinkedHashSet<>();
        for (String value : raw) {
            paths.add(clean(value));
        }
        return List.copyOf(paths);
    }

    // A path of the tree: no empty, current or parent segments, and no backslashes.
    private static String clean(String raw) {
        String path = raw == null ? "" : raw.trim();
        while (path.startsWith(SLASH)) {
            path = path.substring(1);
        }
        while (path.endsWith(SLASH)) {
            path = path.substring(0, path.length() - 1);
        }
        if (path.isEmpty() || path.length() > CourseContentRepositoryEntry.MAX_PATH_LENGTH
                || path.contains("\\")) {
            throw RepositoryErrors.selectionInvalid();
        }
        for (String segment : path.split(SLASH, -1)) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw RepositoryErrors.selectionInvalid();
            }
        }
        return path;
    }
}
