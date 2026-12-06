package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Part;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.DiagnosticView;
import ar.edu.utn.frc.tup.p4.composition.web.ScaffoldPreviewResponse.ProposedFile;
import ar.edu.utn.frc.tup.p4.engine.toolchain.CSharpProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ProjectLayout;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.DetectedCompositionRequest.Choice;
import ar.edu.utn.frc.tup.p4.workspace.validation.composition.DetectedCompositionResponse.RoleQuestion;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects;
import ar.edu.utn.frc.tup.p4.workspace.validation.rules.ComponentProjects.Project;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Proposes the manifest of a template from the projects its repository holds. It decides nothing alone: a role that
 * the combination of projects does not settle becomes a question, and every proposal must pass the same validator and
 * the same capabilities as a manifest saved by hand. It writes no evaluation and invents no hidden test, and the
 * single-project proposal of version 1 is left to {@link InitialCompositionPlanner}, which stays the authority.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.CyclomaticComplexity", "PMD.CognitiveComplexity",
        "PMD.AvoidInstantiatingObjectsInLoops"})
public final class DetectedCompositionPlanner {

    /** Answer to a question about the function of a project. */
    private static final String KIND_FUNCTION = "FUNCTION";

    /** Id a component gets when its folder gives no valid one. */
    private static final String BACKEND_ID = "api";

    /** Id a frontend gets when its folder gives no valid one. */
    private static final String FRONTEND_ID = "web";

    /** Longest id the composition accepts. */
    private static final int MAX_ID = 32;

    /** Ids the composition accepts, as its validator states them. */
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9-]{1,30}[a-z0-9]");

    /** Aliases the platform reserves. */
    private static final Set<String> RESERVED = Set.of("localhost", "gateway", "editor", "ide", "db", "host", "docker",
            "tests", "frontend");

    /** Limits of a composition. */
    private final CompositionLimits limits;

    /**
     * Creates the planner.
     * @param executionLimits the composition limits
     */
    public DetectedCompositionPlanner(CompositionLimits executionLimits) {
        this.limits = executionLimits;
    }

    /**
     * The result of planning.
     * @param status {@code PROPOSED}, {@code NEEDS_CHOICES} or {@code REJECTED}
     * @param files the proposed files
     * @param questions what the professor must decide
     * @param diagnostics what must be repaired
     */
    public record Outcome(String status, List<ProposedFile> files, List<RoleQuestion> questions,
            List<DiagnosticView> diagnostics) {
    }

    /**
     * Plans the manifest.
     * @param detected the projects of the repository, in any order
     * @param choices what the professor decided
     * @param catalogVersion catalog version to write
     * @param chooser the approved runtime of a part, empty when it cannot run in this deployment
     * @param paths every path of the public branch
     * @return the proposal, the questions or the reasons it was refused
     */
    public Outcome plan(List<Project> detected, List<Choice> choices, int catalogVersion,
            Function<Part, Optional<Chosen>> chooser, Collection<String> paths) {
        // Input order does not affect generated ids or questions.
        List<Project> projects = detected.stream().sorted(Comparator.comparing(Project::root)
                .thenComparing(Project::technologyId)).toList();
        if (projects.isEmpty()) {
            return rejected("NO_PROJECT_DETECTED", null, "The repository holds no project a composition can describe");
        }
        Set<String> roots = new HashSet<>();
        for (Project project : projects) {
            if (!roots.add(project.root())) {
                return rejected("ROOT_AMBIGUOUS", project.root(),
                        "One folder holds the descriptors of more than one project; move one of them");
            }
        }
        Map<String, Choice> byRoot = new HashMap<>();
        for (Choice choice : choices == null ? List.<Choice>of() : choices) {
            if (choice == null || choice.root() == null || !roots.contains(ComponentProjects.normalize(choice.root()))) {
                return rejected("CHOICE_UNKNOWN_ROOT", choice == null ? null : choice.root(),
                        "A choice names a folder that holds no detected project");
            }
            byRoot.put(ComponentProjects.normalize(choice.root()), choice);
        }
        Roles roles = new Roles(projects);
        List<RoleQuestion> questions = new ArrayList<>();
        List<Pending> pending = new ArrayList<>();
        for (Project project : projects) {
            Optional<DiagnosticView> problem = decide(project, byRoot.get(project.root()), roles, pending, questions);
            if (problem.isPresent()) {
                return new Outcome(DetectedCompositionResponse.REJECTED, List.of(), List.of(), List.of(problem.get()));
            }
        }
        if (!questions.isEmpty()) {
            return new Outcome(DetectedCompositionResponse.NEEDS_CHOICES, List.of(), List.copyOf(questions), List.of());
        }
        return build(pending, catalogVersion, chooser, paths);
    }

    private Optional<DiagnosticView> decide(Project project, Choice choice, Roles roles, List<Pending> pending,
            List<RoleQuestion> questions) {
        ExecutionFunction function = switch (project.technologyId()) {
            case "java", "csharp" -> ExecutionFunction.BACKEND;
            case "angular", "typescript" -> ExecutionFunction.FRONTEND;
            default -> functionOfScript(project, choice, roles, questions);
        };
        if (function == null) {
            return Optional.empty();
        }
        Optional<ExecutionFunction> asked = parseFunction(choice);
        if (asked.isPresent() && asked.get() != function && !"javascript".equals(project.technologyId())) {
            return Optional.of(view("CHOICE_INVALID", project.root(), "A choice gives a project a function it cannot "
                    + "have", true));
        }
        Optional<ExecutionMode> mode = parseMode(choice, function);
        if (mode.isEmpty() || !mode.get().serves(function)) {
            return Optional.of(view("CHOICE_INVALID", project.root(), "A choice gives a project a mode that does not "
                    + "serve its function", true));
        }
        pending.add(new Pending(project, function, mode.get()));
        return Optional.empty();
    }

    private ExecutionFunction functionOfScript(Project project, Choice choice, Roles roles, List<RoleQuestion> questions) {
        Optional<ExecutionFunction> asked = parseFunction(choice);
        if (asked.isPresent()) {
            return asked.get();
        }
        if (roles.settles()) {
            return roles.suggested();
        }
        questions.add(new RoleQuestion(project.root(), KIND_FUNCTION,
                "Does the JavaScript project in this folder work as a backend or as a frontend?",
                List.of(ExecutionFunction.BACKEND.name(), ExecutionFunction.FRONTEND.name()),
                roles.suggested() == null ? null : roles.suggested().name()));
        return null;
    }

    private Outcome build(List<Pending> pending, int catalogVersion, Function<Part, Optional<Chosen>> chooser,
            Collection<String> paths) {
        Set<String> used = new HashSet<>();
        List<CompositionDocument.Component> components = new ArrayList<>();
        for (Pending item : pending) {
            Part part = new Part(idOf(item, used), item.project().technologyId(), item.function(), item.mode(),
                    item.project().root());
            Optional<Chosen> chosen = chooser.apply(part);
            if (chosen.isEmpty()) {
                return new Outcome(DetectedCompositionResponse.REJECTED, List.of(), List.of(), List.of(
                        new DiagnosticView("COMPONENT_CAPABILITY_UNAVAILABLE", null, part.id(),
                                "This deployment cannot run " + part.technologyId() + " as " + part.function()
                                        + " in mode " + part.mode(), true)));
            }
            components.add(withVisibleTests(InitialCompositionPlanner.component(part, chosen.get()), paths));
        }
        CompositionDocument document = new CompositionDocument(CompositionDocument.VERSION, catalogVersion,
                components);
        List<CompositionDiagnostic> problems = CompositionValidator.validate(document, limits);
        if (!problems.isEmpty()) {
            return new Outcome(DetectedCompositionResponse.REJECTED, List.of(), List.of(), problems.stream()
                    .map(problem -> new DiagnosticView(problem.code(), null, problem.componentId(), problem.message(),
                            true)).toList());
        }
        return new Outcome(DetectedCompositionResponse.PROPOSED, List.of(new ProposedFile(CompositionDocument.PATH,
                ComponentScaffoldPlanner.write(document))), List.of(), List.of());
    }

    // Declare a visible test only when the technology layout defines an existing test folder.
    static CompositionDocument.Component withVisibleTests(CompositionDocument.Component component,
            Collection<String> paths) {
        ProjectLayout layout = layoutOf(component.technologyId());
        boolean hasTestTask = component.tasks().stream().anyMatch(task -> "test".equals(task.id()));
        if (layout == null || !hasTestTask || layout.visibleTestsDirectory() == null
                || layout.visibleTestsDirectory().isBlank()) {
            return component;
        }
        String root = ComponentProjects.normalize(component.root());
        String path = ComponentProjects.ROOT.equals(root) ? layout.visibleTestsDirectory()
                : root + "/" + layout.visibleTestsDirectory();
        if (!ComponentProjects.exists(path, paths)) {
            return component;
        }
        return new CompositionDocument.Component(component.id(), component.technologyId(), component.runtimeRef(),
                component.function(), component.mode(), component.root(), component.tasks(), component.dependsOn(),
                List.of(new CompositionDocument.VisibleTest("unit", "test", path)), component.stackId(),
                component.displayName());
    }

    private static ProjectLayout layoutOf(String technologyId) {
        return switch (technologyId) {
            case "java" -> JavaProjectLayout.INSTANCE;
            case "csharp" -> CSharpProjectLayout.INSTANCE;
            case "javascript" -> JavaScriptProjectLayout.INSTANCE;
            default -> null;
        };
    }

    // Stable ids come from folders, regardless of selection order, without collisions or reserved words.
    private static String idOf(Pending item, Set<String> used) {
        String fallback = item.function() == ExecutionFunction.FRONTEND ? FRONTEND_ID : BACKEND_ID;
        String base = ComponentProjects.ROOT.equals(item.project().root()) ? fallback : slug(item.project().root());
        if (!ID.matcher(base).matches() || RESERVED.contains(base)) {
            base = fallback;
        }
        String candidate = base;
        for (int number = 2; !used.add(candidate); number++) {
            String suffix = "-" + number;
            candidate = base.substring(0, Math.min(base.length(), MAX_ID - suffix.length())) + suffix;
        }
        return candidate;
    }

    private static String slug(String root) {
        String last = root.substring(root.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        String slug = last.replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        return slug.length() > MAX_ID ? slug.substring(0, MAX_ID).replaceAll("-+$", "") : slug;
    }

    private static Optional<ExecutionFunction> parseFunction(Choice choice) {
        if (choice == null || choice.function() == null || choice.function().isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(ExecutionFunction.valueOf(choice.function().trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }

    private static Optional<ExecutionMode> parseMode(Choice choice, ExecutionFunction function) {
        if (choice == null || choice.mode() == null || choice.mode().isBlank()) {
            return Optional.of(function == ExecutionFunction.FRONTEND ? ExecutionMode.BROWSER_DEV_SERVER
                    : ExecutionMode.CONSOLE);
        }
        try {
            return Optional.of(ExecutionMode.valueOf(choice.mode().trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException unknown) {
            return Optional.empty();
        }
    }

    private static Outcome rejected(String code, String field, String message) {
        return new Outcome(DetectedCompositionResponse.REJECTED, List.of(), List.of(),
                List.of(new DiagnosticView(code, field, null, message, true)));
    }

    private static DiagnosticView view(String code, String field, String message, boolean repairable) {
        return new DiagnosticView(code, field, null, message, repairable);
    }

    /**
     * A project with the function and mode decided for it.
     * @param project the project
     * @param function its function
     * @param mode how it runs
     */
    private record Pending(Project project, ExecutionFunction function, ExecutionMode mode) {
    }

    /** What the fixed projects of the repository say about the JavaScript ones. */
    private static final class Roles {

        /** Projects whose function is fixed as backend. */
        private final long backends;

        /** Projects whose function is fixed as frontend. */
        private final long frontends;

        /** JavaScript projects. */
        private final long scripts;

        Roles(List<Project> projects) {
            this.backends = projects.stream().filter(project -> "java".equals(project.technologyId())
                    || "csharp".equals(project.technologyId())).count();
            this.frontends = projects.stream().filter(project -> "angular".equals(project.technologyId())
                    || "typescript".equals(project.technologyId())).count();
            this.scripts = projects.stream().filter(project -> "javascript".equals(project.technologyId())).count();
        }

        // A fixed backend suggests a JavaScript frontend; a fixed frontend suggests a JavaScript backend.
        ExecutionFunction suggested() {
            if (backends >= 1 && frontends == 0) {
                return ExecutionFunction.FRONTEND;
            }
            if (frontends >= 1 && backends == 0) {
                return ExecutionFunction.BACKEND;
            }
            return null;
        }

        // Resolve only when there is one JavaScript project and one fixed project; confirm other cases.
        boolean settles() {
            return scripts == 1 && backends + frontends == 1 && suggested() != null;
        }
    }
}
