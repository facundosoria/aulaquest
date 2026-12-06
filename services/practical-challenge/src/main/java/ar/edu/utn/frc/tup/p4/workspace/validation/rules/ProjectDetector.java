package ar.edu.utn.frc.tup.p4.workspace.validation.rules;

import ar.edu.utn.frc.tup.p4.workspace.domain.GitTreeEntry;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.DetectedProject;
import ar.edu.utn.frc.tup.p4.workspace.validation.domain.TemplateTree;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Lists the projects the descriptor files of the repository reveal, from names alone. It is informative: it neither
 * decides the role of a project nor configures anything, it only gives the later composition work a starting point.
 */
@SuppressWarnings({"PMD.AvoidLiteralsInIfCondition", "PMD.CommentSize"})
public final class ProjectDetector {

    /** Most projects reported, so a huge repository cannot inflate the report. */
    static final int MAX_PROJECTS = 50;

    private ProjectDetector() {
    }

    /**
     * Detects the projects of the given branches.
     * @param trees the branches to look at
     * @return the detected projects, ordered by branch, folder and kind
     */
    public static List<DetectedProject> detect(List<TemplateTree> trees) {
        Set<DetectedProject> found = new LinkedHashSet<>();
        for (TemplateTree tree : trees) {
            for (GitTreeEntry entry : tree.entries()) {
                kindOf(entry.path()).ifPresent(kind -> found.add(new DetectedProject(
                        FileNames.folderOf(entry.path()), kind, FileNames.nameOf(entry.path()), tree.branch())));
            }
        }
        List<DetectedProject> sorted = new ArrayList<>(found);
        sorted.sort(Comparator.comparing(DetectedProject::branch).thenComparing(DetectedProject::root)
                .thenComparing(DetectedProject::kind));
        return sorted.size() > MAX_PROJECTS ? List.copyOf(sorted.subList(0, MAX_PROJECTS)) : List.copyOf(sorted);
    }

    /**
     * Names the kind of project a descriptor reveals.
     * @param path the path of a file
     * @return the kind, empty when the file is not a project descriptor
     */
    static java.util.Optional<String> kindOf(String path) {
        String name = FileNames.nameOf(path).toLowerCase(Locale.ROOT);
        if ("pom.xml".equals(name)) {
            return java.util.Optional.of("maven");
        }
        if (name.endsWith(".csproj") || name.endsWith(".sln")) {
            return java.util.Optional.of("dotnet");
        }
        if ("angular.json".equals(name)) {
            return java.util.Optional.of("angular");
        }
        if ("package.json".equals(name)) {
            return java.util.Optional.of("node");
        }
        if ("tsconfig.json".equals(name)) {
            return java.util.Optional.of("typescript");
        }
        if (name.endsWith(".sql")) {
            return java.util.Optional.of("sql");
        }
        return java.util.Optional.empty();
    }
}
