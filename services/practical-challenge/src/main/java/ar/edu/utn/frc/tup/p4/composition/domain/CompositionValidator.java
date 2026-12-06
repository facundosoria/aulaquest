package ar.edu.utn.frc.tup.p4.composition.domain;

import ar.edu.utn.frc.tup.p4.authoring.domain.RepositoryPathPolicy;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Dependency;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.VisibleTest;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.ComponentEvaluation;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.HiddenTest;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinition;
import ar.edu.utn.frc.tup.p4.engine.toolchain.TechnologyDefinitions;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Structural rules of a composition, applied to the same revision of the public topology and the private
 * evaluation. The validator is pure and reports every problem it finds, so a draft that is not valid can
 * still be saved and repaired; only publishing is blocked by what it reports.
 *
 * <p>It does not decide whether a technology and mode are <em>available</em>: that comes from the catalog.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass", "PMD.TooManyMethods", "PMD.CyclomaticComplexity", "PMD.CognitiveComplexity",
        "PMD.AvoidLiteralsInIfCondition", "PMD.CompareObjectsWithEquals", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class CompositionValidator {

    /** The current-directory root of the legacy primary project. */
    public static final String LEGACY_ROOT = ".";

    /** The document as a whole cannot be used. */
    private static final String CODE_DOCUMENT = "COMPOSITION_DOCUMENT_INVALID";

    /** The stack_id of a component is not well formed. */
    private static final String CODE_STACK_ID = "STACK_ID_INVALID";

    /** The display name is not a short single-line label. */
    private static final String CODE_DISPLAY_NAME = "DISPLAY_NAME_INVALID";

    /** Longest display name accepted, in characters. */
    public static final int MAX_DISPLAY_NAME = 60;

    /** Shape of a stack id of the stack contract. */
    private static final Pattern STACK_ID = Pattern.compile("[a-z][a-z0-9-]{1,46}[a-z0-9]");

    /** A component id is malformed or reserved. */
    private static final String CODE_ID = "COMPONENT_ID_INVALID";

    /** Two entries claim the same identity. */
    private static final String CODE_ID_CONFLICT = "COMPONENT_ID_CONFLICT";

    /** The technology is not one that runs as a component. */
    private static final String CODE_TECHNOLOGY = "COMPONENT_TECHNOLOGY_UNKNOWN";

    /** The runtime is not the approved runtime of the technology. */
    private static final String CODE_RUNTIME = "COMPONENT_RUNTIME_NOT_APPROVED";

    /** Function and mode are not a supported pair. */
    private static final String CODE_MODE = "COMPONENT_EXECUTION_INVALID";

    /** A root is malformed, reserved or overlaps another one. */
    private static final String CODE_ROOT = "COMPONENT_ROOT_INVALID";

    /** A task is malformed or repeats an id or kind. */
    private static final String CODE_TASK = "COMPONENT_TASK_INVALID";

    /** A dependency is malformed or points nowhere valid. */
    private static final String CODE_DEPENDENCY = "COMPONENT_DEPENDENCY_INVALID";

    /** The dependencies lead back to their origin. */
    private static final String CODE_CYCLE = "COMPONENT_DEPENDENCY_CYCLE";

    /** A visible or hidden test is malformed or misplaced. */
    private static final String CODE_TEST = "COMPONENT_TEST_INVALID";

    /** A selected component no grading suite scores, so it scores 0. It warns and does not block. */
    private static final String CODE_NOT_SCORED = "COMPONENT_NOT_SCORED";

    /** Why a component no suite scores is only warned about. */
    private static final String MESSAGE_NOT_SCORED = "the component is selected for evaluation but no suite of "
            + "tests/grading.yml is assigned to it, so it does not score";

    /** A selected component only its unchanged starter scores: it scores for any code. Warns, never blocks. */
    private static final String CODE_STARTER_ONLY = "COMPONENT_STARTER_ONLY";

    /** Why a component only its starter scores is warned about. */
    private static final String MESSAGE_STARTER_ONLY = "the component is selected for evaluation but its only suite "
            + "selects its starter hidden test, unchanged, which always passes, so the component scores for any code";

    /** The same warning when the caller could not read the descriptor: a declared hidden test is assumed to score. */
    private static final String MESSAGE_NO_HIDDEN_TEST = "the component is selected for evaluation but has no "
            + "hidden test, so it does not score";

    /** The configured execution budget is exceeded. */
    private static final String CODE_BUDGET = "COMPOSITION_RESOURCE_BUDGET_EXCEEDED";

    /** The selection evaluates more components than the Sandbox grades. */
    private static final String CODE_SELECTION_LIMIT = "COMPONENT_SELECTION_LIMIT_EXCEEDED";

    /** The selection of evaluated components names an unknown or repeated component. */
    private static final String CODE_SELECTION = "COMPONENT_SELECTION_INVALID";

    /** Hidden tests belong to a component the professor did not select. */
    private static final String CODE_SUPPORT_TESTS = "EVALUATION_TESTS_ON_SUPPORT_COMPONENT";

    /** A composition that version 1 cannot express has no explicit selection. */
    private static final String CODE_SELECTION_REQUIRED = "EVALUATION_SELECTION_REQUIRED";

    /** The explicit selection evaluates nothing. */
    private static final String CODE_SELECTION_EMPTY = "EVALUATION_SELECTION_EMPTY";

    /** The private source root of a component differs from the root the public topology declares. */
    private static final String CODE_SOURCE_ROOT_MISMATCH = "EVALUATION_SOURCE_ROOT_MISMATCH";

    /** Some evaluated components say where they live and a selected one does not. */
    private static final String CODE_SOURCE_ROOT_REQUIRED = "EVALUATION_SOURCE_ROOT_REQUIRED";

    /** Component id: lowercase, 3 to 32 characters, usable as a network alias. */
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9-]{1,30}[a-z0-9]");

    /** Id of a task or test, unique only within its component. */
    private static final Pattern LOCAL_ID = Pattern.compile("[a-z][a-z0-9-]{0,30}");

    /** Most dependencies of one component; the Desktop stack v2 refuses more. */
    public static final int MAX_DEPENDENCIES = 8;

    /** Path prefix a dev server proxies to a dependency. */
    private static final Pattern PROXY_PREFIX = Pattern.compile("/[a-z][a-z0-9-]{0,30}");

    /** Aliases other parts of the platform already use. */
    private static final Set<String> RESERVED_IDS = Set.of("localhost", "gateway", "editor", "ide", "db", "host",
            "docker", "tests", "frontend");

    /** Catalog entries that are capabilities, not processes. */
    private static final Set<String> NOT_A_COMPONENT = Set.of("h2", "sql-query");

    /** Top-level directories owned by the platform: public metadata and the private tests wrapper. */
    private static final Set<String> RESERVED_ROOTS = Set.of(".tpi", "tests");

    /** Folder names of a mountable root: the segment charset of the component workdir Desktop accepts. */
    private static final Pattern MOUNTABLE_ROOT = Pattern.compile("[A-Za-z0-9._-]+(?:/[A-Za-z0-9._-]+)*");

    private CompositionValidator() {
    }

    /**
     * Validates the public topology.
     * @param document the parsed document
     * @param limits the configured execution budget
     * @return every problem found, empty when the topology is valid
     */
    public static List<CompositionDiagnostic> validate(CompositionDocument document, CompositionLimits limits) {
        List<CompositionDiagnostic> found = new ArrayList<>();
        if (document.compositionVersion() == null || document.compositionVersion() != CompositionDocument.VERSION) {
            found.add(new CompositionDiagnostic(CODE_DOCUMENT, null, "composition_version must be "
                    + CompositionDocument.VERSION));
        }
        if (document.catalogVersion() == null || document.catalogVersion() < 1) {
            found.add(new CompositionDiagnostic(CODE_DOCUMENT, null, "catalog_version must be a positive integer"));
        }
        List<Component> components = document.components();
        if (components == null || components.isEmpty() || components.stream().anyMatch(java.util.Objects::isNull)) {
            found.add(new CompositionDiagnostic(CODE_DOCUMENT, null, "components must hold at least one entry"));
            return found;
        }
        if (components.size() > limits.maxComponents()) {
            found.add(new CompositionDiagnostic(CODE_BUDGET, null, components.size() + " components exceed the "
                    + "configured limit of " + limits.maxComponents() + " (app.composition.max-components), which "
                    + "protects the shared execution budget"));
        }
        Map<String, Component> byId = new HashMap<>();
        for (Component component : components) {
            validateIdentity(component, byId, found);
        }
        for (Component component : components) {
            validateComponent(component, byId, found);
        }
        validateRoots(components, found);
        validateCycles(components, byId, found);
        return found;
    }

    /**
     * Validates the private evaluation against the public topology it refers to.
     * @param document the public topology, already valid
     * @param evaluation the private evaluation
     * @param limits the configured execution budget
     * @return every problem found
     */
    public static List<CompositionDiagnostic> validate(CompositionDocument document, EvaluationDocument evaluation,
            CompositionLimits limits) {
        List<CompositionDiagnostic> found = new ArrayList<>();
        if (evaluation.compositionVersion() == null || evaluation.compositionVersion() != CompositionDocument.VERSION) {
            found.add(new CompositionDiagnostic(CODE_DOCUMENT, null, "composition_version must be "
                    + CompositionDocument.VERSION));
        }
        Map<String, Component> byId = new HashMap<>();
        for (Component component : document.components()) {
            byId.put(component.id(), component);
        }
        List<ComponentEvaluation> entries = evaluation.components();
        if (entries == null || entries.stream().anyMatch(java.util.Objects::isNull)) {
            found.add(new CompositionDiagnostic(CODE_DOCUMENT, null, "components must be a list of entries"));
            return found;
        }
        List<String> selected = evaluation.selectedComponents();
        if (selected != null) {
            validateSelection(selected, byId, found);
            if (selected.size() > limits.maxSelectedComponents()) {
                found.add(new CompositionDiagnostic(CODE_SELECTION_LIMIT, null, selected.size()
                        + " selected components exceed the configured limit of " + limits.maxSelectedComponents()
                        + " (app.composition.max-selected-components), the most the Sandbox grades"));
            }
        }
        Set<String> seen = new HashSet<>();
        Set<String> claimedPaths = new HashSet<>();
        for (ComponentEvaluation entry : entries) {
            Component target = entry.componentId() == null ? null : byId.get(entry.componentId());
            if (target == null) {
                found.add(new CompositionDiagnostic(CODE_TEST, null,
                        "an evaluation entry refers to a component the topology does not declare"));
            } else if (!seen.add(entry.componentId())) {
                found.add(new CompositionDiagnostic(CODE_ID_CONFLICT, entry.componentId(),
                        "the component has more than one evaluation entry"));
            } else {
                if (entry.sourceRoot() != null && !entry.sourceRoot().equals(target.root())) {
                    found.add(new CompositionDiagnostic(CODE_SOURCE_ROOT_MISMATCH, entry.componentId(),
                            "source_root must be the root the composition declares for the component"));
                }
                validateHiddenTests(target, entry, claimedPaths, found);
                if (selected != null && !selected.contains(entry.componentId()) && entry.hiddenTests() != null
                        && !entry.hiddenTests().isEmpty()) {
                    found.add(new CompositionDiagnostic(CODE_SUPPORT_TESTS, entry.componentId(),
                            "the component is not selected for evaluation, so its hidden tests would be dropped"));
                }
            }
        }
        return found;
    }

    /**
     * Lists what blocks publishing even though the draft is saved. Which components are graded is the
     * professor's explicit choice and nothing is graded implicitly: a selected component that is not gradable
     * blocks ({@code COMPONENT_NOT_GRADABLE}, see {@link ComponentGradability}): it declares no TEST task or no
     * runner grades it, so it would score 0 by construction. A missing visible test is reported by
     * {@link #publicationWarnings(CompositionDocument, EvaluationDocument, Set)}. Without a
     * selection only the composition version 1 can express keeps its version 1 evaluation; anything else must be
     * chosen. No weights are defined here.
     * @param document the public topology, already valid
     * @param evaluation the private evaluation, already valid, or null when the file does not exist
     * @return the blockers, empty when publication may proceed
     */
    public static List<CompositionDiagnostic> publicationBlockers(CompositionDocument document,
            EvaluationDocument evaluation) {
        List<String> selected = evaluation == null ? null : evaluation.selectedComponents();
        List<CompositionDiagnostic> unmountable = unmountableRoots(document);
        if (!unmountable.isEmpty()) {
            return unmountable;
        }
        if (selected == null) {
            return V1Projection.of(document).compatible() ? List.of() : List.of(new CompositionDiagnostic(
                    CODE_SELECTION_REQUIRED, null, "version 1 cannot express this composition, so the professor "
                            + "must choose which components are evaluated"));
        }
        if (selected.isEmpty()) {
            return List.of(new CompositionDiagnostic(CODE_SELECTION_EMPTY, null,
                    "the selection evaluates no component"));
        }
        Set<String> withSourceRoot = new HashSet<>();
        if (evaluation.components() != null) {
            for (ComponentEvaluation entry : evaluation.components()) {
                if (entry.sourceRoot() != null) {
                    withSourceRoot.add(entry.componentId());
                }
            }
        }
        List<CompositionDiagnostic> blockers = new ArrayList<>();
        for (Component component : document.components()) {
            if (selected.contains(component.id()) && !withSourceRoot.isEmpty()
                    && !withSourceRoot.contains(component.id())) {
                blockers.add(new CompositionDiagnostic(CODE_SOURCE_ROOT_REQUIRED, component.id(),
                        "the component is selected for evaluation but its entry does not declare source_root, "
                                + "so the Sandbox would grade it over the whole repository"));
            }
        }
        for (Component component : document.components()) {
            if (selected.contains(component.id())) {
                ComponentGradability.whyNotGradable(component).ifPresent(reason -> blockers.add(
                        new CompositionDiagnostic(ComponentGradability.NOT_GRADABLE, component.id(),
                                "the component is selected for evaluation but " + reason
                                        + "; leave it as a support component or give it a gradable technology")));
            }
        }
        return blockers;
    }

    /**
     * Lists what the professor must know before publishing and does not block it. Only a suite of
     * {@code tests/grading.yml} that resolves to a component makes it score, so a selected component no suite
     * selects, visible or hidden tests or none, is published and scores 0. A document without a selection keeps
     * its version 1 evaluation and has nothing to warn about.
     * @param document the public topology
     * @param evaluation the private evaluation, or null when the file does not exist
     * @param scoredComponents ids of the components some suite scores, empty when no suite scores anything
     * @return the warnings, in the order of the components
     */
    public static List<CompositionWarning> publicationWarnings(CompositionDocument document,
            EvaluationDocument evaluation, Set<String> scoredComponents) {
        return publicationWarnings(document, evaluation, scoredComponents, Set.of());
    }

    /**
     * Lists the same warnings, and {@code COMPONENT_STARTER_ONLY} for a
     * scored component whose only suites select its unchanged starter
     * hidden test, which always passes: the component scores for any code.
     * Neither blocks; both come in the order of the components.
     * @param document the public topology
     * @param evaluation the private evaluation, or null when the file does not exist
     * @param scoredComponents ids of the components some suite scores
     * @param starterOnly ids of the components only their unchanged starter scores
     * @return the warnings, in the order of the components
     */
    public static List<CompositionWarning> publicationWarnings(CompositionDocument document,
            EvaluationDocument evaluation, Set<String> scoredComponents, Set<String> starterOnly) {
        List<CompositionWarning> found = new ArrayList<>();
        for (CompositionWarning warning : warnings(document, evaluation, component -> true, MESSAGE_NOT_SCORED)) {
            if (!scoredComponents.contains(warning.componentId())) {
                found.add(warning);
            } else if (starterOnly.contains(warning.componentId())) {
                found.add(new CompositionWarning(CODE_STARTER_ONLY, warning.componentId(), MESSAGE_STARTER_ONLY));
            }
        }
        return found;
    }

    /**
     * Lists the same warnings without knowing the suites, which only happens when the caller was not given the
     * descriptor: a declared hidden test is then taken as what makes the component score.
     * @param document the public topology
     * @param evaluation the private evaluation, or null when the file does not exist
     * @return the warnings, in the order of the components
     */
    public static List<CompositionWarning> publicationWarnings(CompositionDocument document,
            EvaluationDocument evaluation) {
        Set<String> withHiddenTests = new HashSet<>();
        if (evaluation != null && evaluation.components() != null) {
            for (ComponentEvaluation entry : evaluation.components()) {
                if (entry != null && entry.hiddenTests() != null && !entry.hiddenTests().isEmpty()) {
                    withHiddenTests.add(entry.componentId());
                }
            }
        }
        return warnings(document, evaluation, component -> !withHiddenTests.contains(component.id()),
                MESSAGE_NO_HIDDEN_TEST);
    }

    private static List<CompositionWarning> warnings(CompositionDocument document, EvaluationDocument evaluation,
            Predicate<Component> doesNotScore, String message) {
        List<String> selected = evaluation == null ? null : evaluation.selectedComponents();
        if (selected == null || document.components() == null) {
            return List.of();
        }
        return document.components().stream()
                .filter(component -> component != null && component.id() != null && selected.contains(component.id())
                        && doesNotScore.test(component))
                .map(component -> new CompositionWarning(CODE_NOT_SCORED, component.id(), message))
                .toList();
    }

    /**
     * A version 2 stack mounts every component in its own folder, so it cannot mount the repository root. Only a
     * composition version 1 expresses keeps the legacy root; any other one that still uses it cannot produce a
     * usable environment and must not be published. The stack also becomes the workdir {@code /workspace/<root>}
     * of the component, and Desktop accepts only {@link #MOUNTABLE_ROOT} folders there: a root it would reject
     * must be refused here, because a publication is immutable.
     * @param document the composition whose component roots are checked
     * @return the diagnostics of the roots a version 2 stack cannot mount
     */
    private static List<CompositionDiagnostic> unmountableRoots(CompositionDocument document) {
        if (V1Projection.of(document).compatible()) {
            return List.of();
        }
        List<CompositionDiagnostic> found = new ArrayList<>();
        for (Component component : document.components()) {
            if (LEGACY_ROOT.equals(component.root())) {
                found.add(new CompositionDiagnostic(CODE_ROOT, component.id(), "a composition version 1 "
                        + "cannot express must give every component its own folder: move the primary project out "
                        + "of the repository root " + LEGACY_ROOT + " before publishing"));
            } else if (component.root() != null && !MOUNTABLE_ROOT.matcher(component.root()).matches()) {
                found.add(new CompositionDiagnostic(CODE_ROOT, component.id(), "a root that a version 2 stack "
                        + "mounts may only use letters, digits, '.', '_' and '-' in each folder name: rename it "
                        + "before publishing"));
            }
        }
        return found;
    }

    private static void validateSelection(List<String> selected, Map<String, Component> byId,
            List<CompositionDiagnostic> found) {
        Set<String> seen = new HashSet<>();
        for (String id : selected) {
            if (id == null || !byId.containsKey(id) || !seen.add(id)) {
                found.add(new CompositionDiagnostic(CODE_SELECTION, id,
                        "selected_components must name each declared component at most once"));
            }
        }
    }
    private static void validateIdentity(Component component, Map<String, Component> byId,
            List<CompositionDiagnostic> found) {
        String id = component.id();
        if (id == null || !ID.matcher(id).matches() || RESERVED_IDS.contains(id)) {
            found.add(new CompositionDiagnostic(CODE_ID, id, "id must match " + ID.pattern()
                    + " and not be reserved"));
        } else if (byId.putIfAbsent(id, component) != null) {
            found.add(new CompositionDiagnostic(CODE_ID_CONFLICT, id, "the id is used by another component"));
        }
    }

    private static void validateComponent(Component component, Map<String, Component> byId,
            List<CompositionDiagnostic> found) {
        validateTechnology(component, found);
        validateRoot(component, found);
        validateStackId(component, found);
        validateDisplayName(component, found);
        Set<String> testTasks = validateTasks(component, found);
        validateDependencies(component, byId, found);
        validateVisibleTests(component, testTasks, found);
    }

    /**
     * Tells whether a stack id has the shape of a stack contract id.
     * @param stackId the candidate, may be null
     * @return true when it is well formed
     */
    public static boolean isStackIdShape(String stackId) {
        return stackId != null && STACK_ID.matcher(stackId).matches();
    }

    /**
     * Tells whether a path prefix is one an {@code HTTP_API} dependency may proxy.
     * @param prefix the candidate, may be null
     * @return true when it is well formed
     */
    public static boolean isProxyPrefix(String prefix) {
        return prefix != null && PROXY_PREFIX.matcher(prefix).matches();
    }

    private static void validateDisplayName(Component component, List<CompositionDiagnostic> found) {
        String name = component.displayName();
        if (name != null && (name.length() > MAX_DISPLAY_NAME
                || name.codePoints().anyMatch(Character::isISOControl))) {
            found.add(new CompositionDiagnostic(CODE_DISPLAY_NAME, component.id(), "display_name must have at most "
                    + MAX_DISPLAY_NAME + " characters and no control characters"));
        }
    }

    private static void validateStackId(Component component, List<CompositionDiagnostic> found) {
        String stackId = component.stackId();
        if (stackId != null && !isStackIdShape(stackId)) {
            found.add(new CompositionDiagnostic(CODE_STACK_ID, component.id(), "stack_id must match "
                    + STACK_ID.pattern()));
        }
    }

    private static void validateTechnology(Component component, List<CompositionDiagnostic> found) {
        String id = component.id();
        Optional<TechnologyDefinition> definition = component.technologyId() == null ? Optional.empty()
                : TechnologyDefinitions.byId(component.technologyId());
        if (definition.isEmpty() || NOT_A_COMPONENT.contains(component.technologyId())) {
            found.add(new CompositionDiagnostic(CODE_TECHNOLOGY, id,
                    "technology_id is not a technology that runs as a component"));
            return;
        }
        if (!definition.get().runtime().equals(component.runtimeRef())) {
            found.add(new CompositionDiagnostic(CODE_RUNTIME, id,
                    "runtime_ref must be the approved runtime of the technology: " + definition.get().runtime()));
        }
        if (component.function() == null || component.mode() == null || !component.mode().serves(component.function())
                || !runsAs(definition.get(), component.function())) {
            found.add(new CompositionDiagnostic(CODE_MODE, id,
                    "function and mode must be a pair the technology supports"));
        }
    }

    private static boolean runsAs(TechnologyDefinition definition, ExecutionFunction function) {
        return definition.executionRoles().contains(function.name()) || definition.executionRoles().contains("BOTH");
    }

    private static void validateRoot(Component component, List<CompositionDiagnostic> found) {
        String root = component.root();
        boolean legacy = LEGACY_ROOT.equals(root);
        boolean reserved = root != null && RESERVED_ROOTS.contains(firstSegment(root).toLowerCase(Locale.ROOT));
        if (root == null || !(legacy || RepositoryPathPolicy.ALL_REPOSITORY_EXCEPT_GIT.isAllowed(root)) || reserved) {
            found.add(new CompositionDiagnostic(CODE_ROOT, component.id(),
                    "root must be a normalized relative directory outside .tpi and tests, or ."));
        }
    }

    private static Set<String> validateTasks(Component component, List<CompositionDiagnostic> found) {
        Set<String> ids = new HashSet<>();
        Set<TaskKind> kinds = new HashSet<>();
        Set<String> testTasks = new HashSet<>();
        List<Task> tasks = component.tasks();
        if (tasks == null || tasks.stream().anyMatch(java.util.Objects::isNull)) {
            found.add(new CompositionDiagnostic(CODE_TASK, component.id(), "tasks must be a list"));
            return testTasks;
        }
        for (Task task : tasks) {
            if (task.id() == null || !LOCAL_ID.matcher(task.id()).matches() || task.kind() == null
                    || !ids.add(task.id()) || !kinds.add(task.kind())) {
                found.add(new CompositionDiagnostic(CODE_TASK, component.id(),
                        "each task needs a unique id and a kind used once per component"));
            } else if (task.kind() == TaskKind.TEST) {
                testTasks.add(task.id());
            }
        }
        return testTasks;
    }

    private static void validateDependencies(Component component, Map<String, Component> byId,
            List<CompositionDiagnostic> found) {
        List<Dependency> dependencies = component.dependsOn();
        if (dependencies == null || dependencies.stream().anyMatch(java.util.Objects::isNull)) {
            found.add(new CompositionDiagnostic(CODE_DEPENDENCY, component.id(), "depends_on must be a list"));
            return;
        }
        if (dependencies.size() > MAX_DEPENDENCIES) {
            found.add(new CompositionDiagnostic(CODE_DEPENDENCY, component.id(), "depends_on lists more than "
                    + MAX_DEPENDENCIES + " components, the most a Desktop stack awaits"));
            return;
        }
        Set<String> pairs = new HashSet<>();
        Set<String> prefixes = new HashSet<>();
        for (Dependency dependency : dependencies) {
            Component target = dependency.componentId() == null ? null : byId.get(dependency.componentId());
            // Desktop awaits a dependency until it is ready, so only a server (never a CONSOLE program) qualifies.
            boolean valid = target != null && !target.id().equals(component.id()) && dependency.kind() != null
                    && target.mode() != null && target.mode() != ExecutionMode.CONSOLE
                    && pairs.add(dependency.componentId() + "/" + dependency.kind());
            if (valid && dependency.kind() == DependencyKind.HTTP_API) {
                valid = target.mode() == ExecutionMode.HTTP_SERVICE && dependency.proxyPrefix() != null
                        && PROXY_PREFIX.matcher(dependency.proxyPrefix()).matches()
                        && prefixes.add(dependency.proxyPrefix());
            } else if (valid) {
                valid = dependency.proxyPrefix() == null;
            }
            if (!valid) {
                found.add(new CompositionDiagnostic(CODE_DEPENDENCY, component.id(),
                        "a dependency needs an existing other server component (not CONSOLE); HTTP_API needs an "
                                + "HTTP_SERVICE target and a unique proxy_prefix, START_AFTER none"));
            }
        }
    }

    private static void validateVisibleTests(Component component, Set<String> testTasks,
            List<CompositionDiagnostic> found) {
        List<VisibleTest> tests = component.tests();
        if (tests == null || tests.stream().anyMatch(java.util.Objects::isNull)) {
            found.add(new CompositionDiagnostic(CODE_TEST, component.id(), "tests must be a list"));
            return;
        }
        Set<String> ids = new HashSet<>();
        for (VisibleTest test : tests) {
            if (test.id() == null || !LOCAL_ID.matcher(test.id()).matches() || !ids.add(test.id())
                    || !testTasks.contains(test.task()) || !insideRoot(component.root(), test.path())) {
                found.add(new CompositionDiagnostic(CODE_TEST, component.id(),
                        "a visible test needs a unique id, a TEST task of the component and a path inside its root"));
            }
        }
    }

    private static void validateHiddenTests(Component component, ComponentEvaluation entry,
            Set<String> claimedPaths, List<CompositionDiagnostic> found) {
        List<HiddenTest> tests = entry.hiddenTests();
        if (tests == null || tests.stream().anyMatch(java.util.Objects::isNull)) {
            found.add(new CompositionDiagnostic(CODE_TEST, component.id(), "hidden_tests must be a list"));
            return;
        }
        Set<String> testTasks = new HashSet<>();
        for (Task task : component.tasks()) {
            if (task.kind() == TaskKind.TEST) {
                testTasks.add(task.id());
            }
        }
        // A frontend's Vitest configuration only picks up tests/hidden/**/*.test.{js,ts} below its tests root.
        boolean frontend = component.function() == ExecutionFunction.FRONTEND;
        String prefix = frontend ? ComponentGradability.frontendHiddenFolder(component)
                : EvaluationDocument.HIDDEN_ROOT + component.id() + "/";
        Set<String> ids = new HashSet<>();
        for (HiddenTest test : tests) {
            boolean valid = test.id() != null && LOCAL_ID.matcher(test.id()).matches() && ids.add(test.id())
                    && testTasks.contains(test.task()) && test.path() != null
                    && RepositoryPathPolicy.ALL_REPOSITORY_EXCEPT_GIT.isAllowed(test.path())
                    && test.path().startsWith(prefix)
                    && (!frontend || ComponentGradability.isFrontendHiddenTestPath(component, test.path()))
                    && claimedPaths.add(test.path());
            if (!valid) {
                found.add(new CompositionDiagnostic(CODE_TEST, component.id(),
                        "a hidden test needs a unique id, a TEST task of the component and a path below " + prefix
                                + (frontend ? " ending in .test.js or .test.ts" : "")));
            }
        }
    }

    private static void validateRoots(List<Component> components, List<CompositionDiagnostic> found) {
        List<Component> owners = components.stream().filter(component -> component.root() != null).toList();
        int legacy = 0;
        for (int index = 0; index < owners.size(); index++) {
            Component first = owners.get(index);
            legacy += LEGACY_ROOT.equals(first.root()) ? 1 : 0;
            for (int other = index + 1; other < owners.size(); other++) {
                if (overlap(first.root(), owners.get(other).root())) {
                    found.add(new CompositionDiagnostic(CODE_ROOT, first.id(),
                            "root overlaps the root of " + owners.get(other).id()));
                }
            }
        }
        if (legacy > 1) {
            found.add(new CompositionDiagnostic(CODE_ROOT, null, "only one component may use the root ."));
        }
    }

    private static boolean overlap(String left, String right) {
        if (LEGACY_ROOT.equals(left) || LEGACY_ROOT.equals(right)) {
            return false;
        }
        String first = left.toLowerCase(Locale.ROOT);
        String second = right.toLowerCase(Locale.ROOT);
        return first.equals(second) || first.startsWith(second + "/") || second.startsWith(first + "/");
    }

    private static boolean insideRoot(String root, String path) {
        if (path == null || !RepositoryPathPolicy.ALL_REPOSITORY_EXCEPT_GIT.isAllowed(path)
                || RESERVED_ROOTS.contains(firstSegment(path).toLowerCase(Locale.ROOT))) {
            return false;
        }
        return LEGACY_ROOT.equals(root) || (root != null && path.startsWith(root + "/"));
    }

    private static String firstSegment(String path) {
        int slash = path.indexOf('/');
        return slash < 0 ? path : path.substring(0, slash);
    }

    private static void validateCycles(List<Component> components, Map<String, Component> byId,
            List<CompositionDiagnostic> found) {
        Set<String> done = new HashSet<>();
        for (Component component : components) {
            if (component.id() != null && byId.get(component.id()) == component
                    && cyclic(component.id(), byId, new HashSet<>(), done)) {
                found.add(new CompositionDiagnostic(CODE_CYCLE, component.id(),
                        "the dependencies of the component lead back to itself"));
                return;
            }
        }
    }

    private static boolean cyclic(String id, Map<String, Component> byId, Set<String> path, Set<String> done) {
        if (done.contains(id)) {
            return false;
        }
        if (!path.add(id)) {
            return true;
        }
        Component component = byId.get(id);
        List<Dependency> dependencies = component == null || component.dependsOn() == null ? List.of()
                : component.dependsOn();
        for (Dependency dependency : dependencies) {
            if (dependency != null && dependency.componentId() != null && byId.containsKey(dependency.componentId())
                    && cyclic(dependency.componentId(), byId, path, done)) {
                return true;
            }
        }
        path.remove(id);
        done.add(id);
        return false;
    }
}
