package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.ComponentGradability;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.VisibleTest;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.HiddenTest;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The starter hidden test a component is created with, so it is evaluable from
 * creation: a class in the folder the suite map is derived from, in the
 * technology of the component.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ComponentStarterTests {

    /** Technology whose hidden tests are JUnit classes of its Maven project. */
    private static final String JAVA = "java";

    /** Technology whose hidden tests are Vitest files of its Node project. */
    private static final String JAVASCRIPT = "javascript";

    /** Technology whose frontend hidden tests are TypeScript Vitest files. */
    private static final String TYPESCRIPT = "typescript";

    /** Technology whose hidden tests are MSTest classes of a private project. */
    private static final String CSHARP = "csharp";

    /** Folder, relative to the component, the Vitest configuration of a frontend template includes. */
    private static final String FRONTEND_HIDDEN = "tests/hidden/";

    /** Name of a frontend starter after the component id, before its extension. */
    private static final String STARTER_SUFFIX = "-starter";

    /** Identity of the starter test within its component. */
    private static final String STARTER_ID = "starter";

    /** Student project, below the component root, a console C# starter references. */
    private static final String CSHARP_STUDENT_PROJECT = "src/Exercise/Exercise.csproj";

    private ComponentStarterTests() {
    }

    /**
     * A starter test and the way the private evaluation declares it.
     * @param component the component it is created for
     * @param file the source to write on the tests branch
     * @param entry the hidden test entry that names it
     * @param support the files its project needs to build, next to it
     */
    public record Starter(Component component, WorkspaceFile file, HiddenTest entry,
            List<WorkspaceFile> support) {

        /**
         * Every file the starter writes: the test first, then its support.
         * @return the test and its support files
         */
        public List<WorkspaceFile> files() {
            List<WorkspaceFile> all = new ArrayList<>();
            all.add(file);
            all.addAll(support);
            return List.copyOf(all);
        }
    }

    /**
     * The starter test of a component. A C# starter carries the project and
     * lock file the Sandbox restores; a technology no runner grades, and a
     * component that declares no TEST task, have none.
     * @param component the component
     * @return the starter, or empty when this build cannot produce one
     */
    public static Optional<Starter> of(Component component) {
        if (component == null || component.id() == null || component.id().isBlank()) {
            return Optional.empty();
        }
        Optional<String> task = testTask(component);
        String technology = component.technologyId() == null ? "" : component.technologyId();
        if (task.isEmpty()) {
            return Optional.empty();
        }
        if (component.function() == ExecutionFunction.FRONTEND) {
            return frontendStarter(component, task.get(), technology);
        }
        String id = component.id();
        return switch (technology) {
            case JAVA -> Optional.of(starter(component, task.get(), StarterTestSources.javaFile(id),
                    StarterTestSources.javaSource(id)));
            case JAVASCRIPT -> Optional.of(starter(component, task.get(), StarterTestSources.javaScriptFile(id),
                    StarterTestSources.javaScriptSource(id)));
            case TYPESCRIPT -> Optional.of(starter(component, task.get(), StarterTestSources.typeScriptFile(id),
                    StarterTestSources.javaScriptSource(id)));
            case CSHARP -> Optional.of(cSharpStarter(component, task.get()));
            default -> Optional.empty();
        };
    }

    /**
     * Starts the components a save adds to the composition. A component the previous composition already had is
     * never touched again, and a component whose folder already holds a test or project file, or whose visible test
     * sits at the starter path, is left as it is. A console C# component whose tree lacks the student project its
     * starter references gets none ({@link #restores}).
     * @param before the composition the draft had, null when it had none
     * @param after the composition the save leaves
     * @param main the public files the save leaves
     * @param testsBranch the private files the save leaves
     * @return one starter per component the save adds, empty when it adds none
     */
    public static List<Starter> addedBy(CompositionDocument before, CompositionDocument after,
            List<WorkspaceFile> main, List<WorkspaceFile> testsBranch) {
        if (after == null || after.components() == null) {
            return List.of();
        }
        Set<String> known = new HashSet<>();
        if (before != null && before.components() != null) {
            before.components().stream().filter(Objects::nonNull).forEach(item -> known.add(item.id()));
        }
        List<String> mainPaths = main.stream().map(WorkspaceFile::path).toList();
        List<String> paths = new ArrayList<>(mainPaths);
        testsBranch.forEach(file -> paths.add(file.path()));
        List<Starter> found = new ArrayList<>();
        for (Component component : after.components()) {
            if (component == null || known.contains(component.id())) {
                continue;
            }
            Optional<Starter> starter = of(component);
            if (starter.isPresent() && !occupies(starter.get(), paths) && restores(starter.get(), mainPaths)) {
                found.add(starter.get());
            }
        }
        return List.copyOf(found);
    }

    /**
     * Tells whether the paths, or the visible tests the component declares, already hold the starter or a test of
     * its component.
     * @param starter the starter that would be written
     * @param paths every path of the branches that matter
     * @return true when the starter must not be written
     */
    public static boolean occupies(Starter starter, Collection<String> paths) {
        String folder = folder(starter.component());
        String mirror = mirror(starter);
        return declaredVisible(starter.component()).stream().anyMatch(mirror::equals)
                || paths.stream().filter(Objects::nonNull).map(path -> path.replace('\\', '/'))
                        .anyMatch(path -> path.equals(starter.file().path()) || path.startsWith(folder)
                                || path.equals(mirror));
    }

    /**
     * Tells whether the project a starter brings can restore in the
     * public tree. The console C# descriptor references the student
     * project at {@code src/Exercise/Exercise.csproj} of the component,
     * the only folder the Sandbox keeps, so without it no starter is
     * better than one that cannot build. Every other starter restores.
     * @param starter the starter that would be written
     * @param main the public paths the save leaves
     * @return false when its project references a missing one
     */
    public static boolean restores(Starter starter, Collection<String> main) {
        Component component = starter.component();
        if (!CSHARP.equals(component.technologyId()) || component.mode() == ExecutionMode.HTTP_SERVICE
                || starter.support().isEmpty()) {
            return true;
        }
        String project = rootPrefix(component) + CSHARP_STUDENT_PROJECT;
        return main.stream().filter(Objects::nonNull).map(path -> path.replace('\\', '/'))
                .anyMatch(project::equals);
    }

    private static Starter starter(Component component, String task, String relative, String content) {
        return new Starter(component, new WorkspaceFile(path(component, relative), content),
                new HiddenTest(STARTER_ID, task, path(component, relative)), List.of());
    }

    /**
     * The MSTest starter of a C# backend with the project and lock file it
     * builds with: the web pair for an HTTP service, the console pair,
     * which references the student project, otherwise.
     * @param component the backend
     * @param task its TEST task
     * @return the starter and its support files
     */
    private static Starter cSharpStarter(Component component, String task) {
        Starter test = starter(component, task, StarterTestSources.cSharpFile(component.id()),
                StarterTestSources.cSharpSource(component.id()));
        boolean web = component.mode() == ExecutionMode.HTTP_SERVICE;
        List<WorkspaceFile> support = StarterTestSources.cSharpSupport(web).stream()
                .map(file -> new WorkspaceFile(path(component, file.path()), file.content())).toList();
        return new Starter(component, test.file(), test.entry(), support);
    }

    private static List<String> declaredVisible(Component component) {
        return component.tests() == null ? List.of()
                : component.tests().stream().filter(Objects::nonNull).map(VisibleTest::path)
                        .filter(Objects::nonNull).toList();
    }

    /**
     * The TEST task a starter is declared with; the same lookup that decides whether a component is gradable.
     * @param component the component
     * @return the id of its first TEST task, empty when it declares none
     */
    static Optional<String> testTask(Component component) {
        return ComponentGradability.testTask(component);
    }

    /**
     * The starter of a frontend: a Vitest file in {@code tests/hidden/} of its tests root, the folder the template's
     * Vitest configuration includes, in the language of the frontend. A frontend no runner grades gets none.
     * @param component the frontend
     * @param task its TEST task
     * @param technology its technology
     * @return the starter, empty when the frontend is not gradable or its language has no starter
     */
    private static Optional<Starter> frontendStarter(Component component, String task, String technology) {
        if (!ComponentGradability.isGradable(component)) {
            return Optional.empty();
        }
        String extension = JAVASCRIPT.equals(technology) ? ".test.js" : TYPESCRIPT.equals(technology) ? ".test.ts"
                : null;
        if (extension == null) {
            return Optional.empty();
        }
        String relative = FRONTEND_HIDDEN + component.id() + STARTER_SUFFIX + extension;
        return Optional.of(starter(component, task, relative, StarterTestSources.javaScriptSource(component.id())));
    }

    private static String path(Component component, String relative) {
        return folder(component) + relative;
    }

    private static String folder(Component component) {
        return EvaluationDocument.HIDDEN_ROOT + component.id() + "/";
    }

    private static String mirror(Starter starter) {
        return rootPrefix(starter.component())
                + starter.file().path().substring(folder(starter.component()).length());
    }

    private static String rootPrefix(Component component) {
        String root = component.root();
        return root == null || ".".equals(root) ? "" : root + "/";
    }
}
