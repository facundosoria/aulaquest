package ar.edu.utn.frc.tup.p4.workspace.provisioning;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Keeps the root ignore file of a generated challenge repository complete. A repository generated from a web stack
 * template moves the stack tree under {@code components/api} and copies only the {@code frontend/} subtree of the
 * pinned frontend template, so neither template used to contribute a root ignore file. Every provisioning also
 * checks the tree it produced: an npm package whose dependencies are not covered by an ignore file would let the
 * desktop version and deliver them, which the delivery limits reject.
 */
// The utility owns the whole rule set of a generated ignore file: splitting it would scatter related rules
// across classes, so the size and complexity metrics of the single cohesive helper are waived.
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.CognitiveComplexity"})
public final class GeneratedRepositoryGitignore {

    /** Path of the ignore file at the root of a generated repository. */
    public static final String ROOT_PATH = ".gitignore";

    /** Rules a repository with an npm frontend always needs at its root. */
    public static final List<String> NPM_RULES = List.of("node_modules/", ".angular/", "dist/");

    /** Name of the npm project descriptor. */
    private static final String PACKAGE_JSON = "package.json";

    /** Name of the npm dependency folder. */
    private static final String NODE_MODULES = "node_modules";

    /** Separator of the segments of a repository path. */
    private static final String SLASH = "/";

    /** Line separator used to join the rules that are appended. */
    private static final String NEWLINE = "\n";

    /** Prefix of a commented ignore rule. */
    private static final String COMMENT_PREFIX = "#";

    /** Prefix of a rule that re-includes a path instead of ignoring it. */
    private static final String NEGATION_PREFIX = "!";

    /** Prefix of a rule anchored to the root of the repository. */
    private static final String ANY_DEPTH = "**" + SLASH;

    /** Suffix of a rule that ignores everything inside a folder. */
    private static final String ANY_CONTENT = SLASH + "**";

    /** Ignore file of the backend component, where the stack template used to leave its own copy. */
    private static final String BACKEND_GITIGNORE = StackTemplateLayout.BACKEND_ROOT + SLASH + ROOT_PATH;

    /** Build output of a Java backend. */
    private static final List<String> JAVA_RULES = List.of("target/");

    /** Build output of a C# backend. */
    private static final List<String> CSHARP_RULES = List.of("bin/", "obj/");

    private GeneratedRepositoryGitignore() {
    }

    /**
     * Writes the root ignore file of a repository generated from a web stack template and keeps a copy of the stack
     * template ignore file under the backend component. The existing root file is completed, never replaced: its
     * lines, order and comments win, then the frontend template ignore file, the npm rules and the backend build
     * output are appended only when their normalized line is not there yet. A retried run finds nothing to add.
     * @param current the files the generated repository holds before the layout
     * @param frontendGitignore the root ignore file of the pinned frontend template, null when it has none
     * @param language the backend language, whose build output is ignored
     * @param npmFrontend whether the composed repository carries an npm frontend
     * @return the files the layout must write, empty when the repository is already complete
     */
    public static List<WorkspaceFile> composedRoot(List<WorkspaceFile> current, String frontendGitignore,
            ProgrammingLanguage language, boolean npmFrontend) {
        String existingRoot = contentOf(current, ROOT_PATH);
        List<String> sources = new ArrayList<>();
        sources.add(existingRoot);
        sources.add(frontendGitignore);
        sources.add(String.join(NEWLINE, requiredRules(language, npmFrontend)));
        String merged = merge(sources);
        List<WorkspaceFile> additions = new ArrayList<>();
        if (!merged.isBlank() && (existingRoot == null || !existingRoot.equals(merged))) {
            additions.add(new WorkspaceFile(ROOT_PATH, merged));
        }
        if (existingRoot != null && contentOf(current, BACKEND_GITIGNORE) == null) {
            additions.add(new WorkspaceFile(BACKEND_GITIGNORE, existingRoot));
        }
        return additions;
    }

    /**
     * Completes the root ignore file of any generated repository that holds an npm package whose dependency folder
     * is not covered by an ignore file at the root, at the package folder or at any ancestor. A repository without
     * a package, or one whose package is already covered, is left untouched so a retry commits nothing.
     * @param files the files of the generated tree
     * @return the root ignore file to write, empty when no rule is missing
     */
    public static Optional<WorkspaceFile> completeRoot(List<WorkspaceFile> files) {
        return completeRoot(files, NPM_RULES);
    }

    /**
     * Same check as {@link #completeRoot(List)} but adds only the {@code node_modules/} rule, for a template the
     * professor edits: the build folders ({@code dist/}, {@code .angular/}) may be deliberate content of it, the
     * dependency folder never is. The rule is appended after the existing ones, so it also wins over a negation
     * ({@code !node_modules}) written earlier in the file.
     * @param files the files of the tree being saved
     * @return the root ignore file to write, empty when every package already has its dependencies ignored
     */
    public static Optional<WorkspaceFile> completeNodeModules(List<WorkspaceFile> files) {
        return completeRoot(files, List.of(NPM_RULES.getFirst()));
    }

    private static Optional<WorkspaceFile> completeRoot(List<WorkspaceFile> files, List<String> rules) {
        if (files == null || !hasUncoveredPackage(files)) {
            return Optional.empty();
        }
        String existingRoot = contentOf(files, ROOT_PATH);
        List<String> sources = new ArrayList<>();
        sources.add(existingRoot);
        sources.add(String.join(NEWLINE, rules));
        String merged = merge(sources);
        if (merged.isBlank() || merged.equals(existingRoot == null ? "" : existingRoot)) {
            return Optional.empty();
        }
        return Optional.of(new WorkspaceFile(ROOT_PATH, merged));
    }

    /**
     * Tells whether a tree declares an npm project at any depth, ignoring packages already inside a dependency
     * folder.
     * @param files the files of the generated tree
     * @return true when at least one package descriptor is part of the delivered tree
     */
    public static boolean hasPackageJson(List<WorkspaceFile> files) {
        if (files == null) {
            return false;
        }
        for (WorkspaceFile file : files) {
            String path = file.path();
            if (path != null && isPackageJson(path) && !isInsideNodeModules(path)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Merges ignore file contents, keeping the first occurrence of each normalized line. Empty lines and comments
     * are preserved in their original order, and the line ending style of the first CRLF source is kept so a retry
     * produces byte for byte the same file.
     * @param contents the contents to merge, null entries are skipped
     * @return the merged content, always ending with a line separator
     */
    private static String merge(List<String> contents) {
        String eol = NEWLINE;
        for (String content : contents) {
            if (content != null && content.contains("\r" + NEWLINE)) {
                eol = "\r" + NEWLINE;
                break;
            }
        }
        Set<String> seen = new HashSet<>();
        List<String> lines = new ArrayList<>();
        for (String content : contents) {
            if (content == null || content.isEmpty()) {
                continue;
            }
            String[] split = content.split("\\r?\\n", -1);
            int length = split.length;
            if (length > 0 && split[length - 1].isEmpty()) {
                length--;
            }
            for (int index = 0; index < length; index++) {
                if (seen.add(split[index].trim())) {
                    lines.add(split[index]);
                }
            }
        }
        return String.join(eol, lines) + eol;
    }

    /**
     * Lists the rules the composed root ignore file must hold.
     * @param language the backend language of the challenge
     * @param npmFrontend whether an npm frontend is part of the composition
     * @return the required ignore rules, in a stable order
     */
    private static List<String> requiredRules(ProgrammingLanguage language, boolean npmFrontend) {
        List<String> rules = new ArrayList<>();
        if (npmFrontend) {
            rules.addAll(NPM_RULES);
        }
        if (language == ProgrammingLanguage.CSHARP) {
            rules.addAll(CSHARP_RULES);
        } else if (language == ProgrammingLanguage.JAVA) {
            rules.addAll(JAVA_RULES);
        }
        return rules;
    }

    /**
     * Tells whether some package descriptor of the tree has an uncovered dependency folder.
     * @param files the files of the generated tree
     * @return true when at least one package needs the root ignore file to be completed
     */
    private static boolean hasUncoveredPackage(List<WorkspaceFile> files) {
        for (WorkspaceFile file : files) {
            String path = file.path();
            if (path != null && isPackageJson(path) && !isInsideNodeModules(path)
                    && !isCovered(files, directoryOf(path))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tells whether one of the ignore files that can cover a package folder already ignores its dependencies.
     * @param files the files of the generated tree
     * @param packageDir the folder of the package descriptor, empty at the repository root
     * @return true when a rule of a covering ignore file matches the dependency folder
     */
    private static boolean isCovered(List<WorkspaceFile> files, String packageDir) {
        for (String path : ignorePaths(packageDir)) {
            String content = contentOf(files, path);
            if (content != null && coversNodeModules(content, packageDir)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Lists the ignore files that can cover the dependency folder of a package: the root one, the one of the
     * package folder and the ones of its ancestors.
     * @param packageDir the folder of the package descriptor, empty at the repository root
     * @return the candidate ignore file paths
     */
    private static List<String> ignorePaths(String packageDir) {
        List<String> paths = new ArrayList<>();
        paths.add(ROOT_PATH);
        String dir = packageDir;
        while (!dir.isEmpty()) {
            paths.add(dir + SLASH + ROOT_PATH);
            int lastSlash = dir.lastIndexOf(SLASH);
            dir = lastSlash < 0 ? "" : dir.substring(0, lastSlash);
        }
        return paths;
    }

    /**
     * Tells whether an ignore file content has a rule that ignores the dependency folder of a package.
     * @param content the content of a candidate ignore file
     * @param packageDir the folder of the package descriptor, empty at the repository root
     * @return true when a non-negated rule matches the dependency folder at that depth
     */
    private static boolean coversNodeModules(String content, String packageDir) {
        String target = packageDir.isEmpty() ? NODE_MODULES : packageDir + SLASH + NODE_MODULES;
        for (String line : lines(content)) {
            String rule = line.trim();
            if (rule.isEmpty() || rule.startsWith(COMMENT_PREFIX) || rule.startsWith(NEGATION_PREFIX)) {
                continue;
            }
            boolean anchored = rule.startsWith(SLASH);
            if (anchored) {
                rule = rule.substring(1);
            }
            if (rule.endsWith(SLASH)) {
                rule = rule.substring(0, rule.length() - 1);
            }
            if (rule.endsWith(ANY_CONTENT)) {
                rule = rule.substring(0, rule.length() - ANY_CONTENT.length());
            }
            boolean anyDepth = rule.startsWith(ANY_DEPTH);
            if (anyDepth) {
                rule = rule.substring(ANY_DEPTH.length());
            }
            if (NODE_MODULES.equals(rule) && (!anchored || anyDepth || packageDir.isEmpty())) {
                return true;
            }
            if (rule.equals(target) || (anyDepth && target.endsWith(SLASH + rule))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Splits an ignore file content into its lines.
     * @param content the content to split, null or empty gives no line
     * @return the lines of the content
     */
    private static List<String> lines(String content) {
        if (content == null || content.isEmpty()) {
            return List.of();
        }
        return List.of(content.split("\\r?\\n", -1));
    }

    /**
     * Reads the content of a file of the tree by its exact path.
     * @param files the files of the generated tree
     * @param path the repository relative path
     * @return the content, or null when the path is not in the tree
     */
    private static String contentOf(List<WorkspaceFile> files, String path) {
        if (files == null) {
            return null;
        }
        for (WorkspaceFile file : files) {
            if (path.equals(file.path())) {
                return file.content() == null ? "" : file.content();
            }
        }
        return null;
    }

    /**
     * Tells whether a path names an npm package descriptor.
     * @param path the repository relative path
     * @return true when the path is a package descriptor
     */
    private static boolean isPackageJson(String path) {
        return PACKAGE_JSON.equals(path) || path.endsWith(SLASH + PACKAGE_JSON);
    }

    /**
     * Tells whether a path is inside a dependency folder, whose own descriptors are not delivered.
     * @param path the repository relative path
     * @return true when a segment of the path is the dependency folder
     */
    private static boolean isInsideNodeModules(String path) {
        for (String segment : path.split(SLASH)) {
            if (NODE_MODULES.equals(segment)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Extracts the folder of a path.
     * @param path the repository relative path
     * @return the folder, empty when the file is at the root
     */
    private static String directoryOf(String path) {
        int lastSlash = path.lastIndexOf(SLASH);
        return lastSlash < 0 ? "" : path.substring(0, lastSlash);
    }
}
