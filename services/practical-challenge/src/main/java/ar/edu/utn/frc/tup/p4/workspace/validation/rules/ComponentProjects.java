package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Groups the descriptors of a public branch into the projects a composition can describe, from path names alone. It
 * builds on the same descriptor names as {@link ProjectDetector} and adds what a composition needs: one project per
 * folder (an Angular workspace is one project, not three), modules folded into the project that holds them, and the
 * test projects of a solution left out because they are not components. Nothing is read or executed.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidLiteralsInIfCondition", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class ComponentProjects {

    /** Folder name that stands for the root of the repository, the way a composition writes it. */
    public static final String ROOT = ".";

    /** Most projects reported, so a huge repository cannot inflate a report. */
    static final int MAX_PROJECTS = 50;

    /** Folders whose content is generated or private: no project is looked for inside them. */
    private static final Set<String> SKIPPED_FOLDERS = Set.of("node_modules", "target", "bin", "obj", "dist",
            ".angular", ".git", ".gradle", ".idea", ".vs", "tests", ".tpi");

    private ComponentProjects() {
    }

    /**
     * A project of the repository.
     * @param root the folder that holds it, {@code .} for the root of the repository
     * @param technologyId catalog technology: {@code java}, {@code csharp}, {@code javascript}, {@code typescript} or
     *        {@code angular}
     * @param descriptor the file that revealed it
     */
    public record Project(String root, String technologyId, String descriptor) {
    }

    /**
     * Detects the projects of a public branch.
     * @param paths the repository relative paths of the files of the branch
     * @return the projects, ordered by folder and technology, at most {@link #MAX_PROJECTS}
     */
    public static List<Project> detect(Collection<String> paths) {
        return fold(detectDescriptors(paths));
    }

    /**
     * Detects every folder with its own project descriptor, including modules below an aggregator.
     * @param paths the repository relative paths
     * @return the descriptor projects before modules are folded
     */
    public static List<Project> detectDescriptors(Collection<String> paths) {
        Map<String, Folder> folders = new LinkedHashMap<>();
        for (String raw : paths) {
            String path = raw == null ? "" : raw.replace('\\', '/');
            if (!path.isEmpty() && !skipped(path)) {
                folders.computeIfAbsent(FileNames.folderOf(path), key -> new Folder()).see(FileNames.nameOf(path));
            }
        }
        List<Project> found = new ArrayList<>();
        folders.forEach((folder, content) -> found.addAll(content.projects(folder)));
        found.sort(Comparator.comparing(Project::root).thenComparing(Project::technologyId));
        return List.copyOf(found);
    }

    /**
     * Tells whether a declared technology can run the project found in a folder.
     * @param declared the technology a component declares
     * @param detected the technology of a project in its folder
     * @return true when the project is of the declared technology or one that runs the same way
     */
    public static boolean runs(String declared, String detected) {
        if (declared == null || detected == null) {
            return false;
        }
        return declared.equals(detected) || "javascript".equals(declared) && "typescript".equals(detected);
    }

    /**
     * Tells whether a folder is the one that holds files of the branch.
     * @param paths the paths of the branch
     * @param root the folder, {@code .} for the root of the repository
     * @return true when the folder is the root of the repository or has at least one file below it
     */
    public static boolean hasFiles(Collection<String> paths, String root) {
        if (ROOT.equals(root)) {
            return !paths.isEmpty();
        }
        String prefix = root + "/";
        return paths.stream().anyMatch(path -> path != null && path.startsWith(prefix));
    }

    /**
     * Tells whether a path is a file below a folder, or the folder itself when it names a file.
     * @param path the path to look for
     * @param candidates the paths of the branch
     * @return true when some path equals it or lies below it
     */
    public static boolean exists(String path, Collection<String> candidates) {
        String prefix = path.endsWith("/") ? path : path + "/";
        return candidates.stream().anyMatch(candidate -> candidate != null
                && (candidate.equals(path) || candidate.startsWith(prefix)));
    }

    /**
     * Normalizes the root of a component the way the projects are named.
     * @param root the root as the manifest wrote it
     * @return {@code .} for the root of the repository, else the folder without leading {@code ./} or a trailing slash
     */
    public static String normalize(String root) {
        if (root == null) {
            return ROOT;
        }
        String normalized = root.replace('\\', '/');
        while (normalized.startsWith("./")) {
            normalized = normalized.substring(2);
        }
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.isEmpty() ? ROOT : normalized;
    }

    private static boolean skipped(String path) {
        for (String segment : path.split("/")) {
            if (SKIPPED_FOLDERS.contains(segment.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Folds nested descriptors of the same technology for the bounded report summary and proposal.
     * @param sorted descriptor projects ordered by folder and technology
     * @return top-level projects, at most {@link #MAX_PROJECTS}
     */
    public static List<Project> fold(List<Project> sorted) {
        List<Project> kept = new ArrayList<>();
        for (Project candidate : sorted) {
            boolean module = kept.stream().anyMatch(holder -> holder.technologyId().equals(candidate.technologyId())
                    && contains(holder.root(), candidate.root()));
            if (!module) {
                kept.add(candidate);
            }
        }
        return kept.size() > MAX_PROJECTS ? List.copyOf(kept.subList(0, MAX_PROJECTS)) : List.copyOf(kept);
    }

    private static boolean contains(String holder, String inner) {
        return !holder.equals(inner) && (ROOT.equals(holder) || inner.startsWith(holder + "/"));
    }

    private static boolean testProject(String folder) {
        for (String segment : folder.split("/")) {
            String name = segment.toLowerCase(Locale.ROOT);
            if ("test".equals(name) || "tests".equals(name) || name.endsWith(".tests") || name.endsWith(".test")) {
                return true;
            }
        }
        return false;
    }

    /** Descriptor names seen in one folder. */
    private static final class Folder {

        /** Descriptor of a Maven project, if seen. */
        private String maven;

        /** Descriptor of a .NET project or solution, if seen. */
        private String dotnet;

        /** Descriptor of an Angular workspace, if seen. */
        private String angular;

        /** Descriptor of a Node project, if seen. */
        private String node;

        /** TypeScript configuration, if seen. */
        private String typescript;

        void see(String name) {
            String lower = name.toLowerCase(Locale.ROOT);
            if ("pom.xml".equals(lower)) {
                maven = name;
            } else if (lower.endsWith(".csproj") || lower.endsWith(".sln")) {
                dotnet = dotnet == null || lower.endsWith(".sln") ? name : dotnet;
            } else if ("angular.json".equals(lower)) {
                angular = name;
            } else if ("package.json".equals(lower)) {
                node = name;
            } else if ("tsconfig.json".equals(lower)) {
                typescript = name;
            }
        }

        List<Project> projects(String folder) {
            String root = folder.isEmpty() ? ROOT : folder;
            Set<Project> found = new TreeSet<>(Comparator.comparing(Project::technologyId));
            if (maven != null) {
                found.add(new Project(root, "java", maven));
            }
            if (dotnet != null && !testProject(folder)) {
                found.add(new Project(root, "csharp", dotnet));
            }
            if (angular != null) {
                found.add(new Project(root, "angular", angular));
            } else if (node != null) {
                found.add(new Project(root, typescript == null ? "javascript" : "typescript", node));
            }
            return List.copyOf(found);
        }
    }
}
