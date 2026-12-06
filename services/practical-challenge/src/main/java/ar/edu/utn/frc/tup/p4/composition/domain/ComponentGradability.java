package ar.edu.utn.frc.tup.p4.composition.domain;

import ar.edu.utn.frc.tup.p4.authoring.domain.RepositoryPathPolicy;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Whether a runner can grade a component: the single rule behind selecting an added component for evaluation and
 * behind the publication blocker {@value #NOT_GRADABLE}. A component is gradable when its technology has a runner
 * (Java, C#, JavaScript, TypeScript; Angular has none yet), it declares a {@code TEST} task, and, for a frontend,
 * it carries the frontend stack that tells the Sandbox to grade it with Vitest. Practical names that stack only when
 * the deployment makes it available, so its presence is what proves a runner exists for the frontend.
 */
@SuppressWarnings("PMD.CommentSize")
public final class ComponentGradability {

    /** A selected component no runner can grade, so it would score 0 by construction. */
    public static final String NOT_GRADABLE = "COMPONENT_NOT_GRADABLE";

    /** Technologies some Sandbox runner grades: JUnit, MSTest and Vitest. */
    private static final Set<String> RUNNER_TECHNOLOGIES = Set.of("java", "csharp", "javascript", "typescript");

    /** Folder of a frontend's hidden tests, relative to the component's tests root, as its template reads them. */
    private static final String FRONTEND_HIDDEN_FOLDER = "tests/hidden/";

    private ComponentGradability() {
    }

    /**
     * Tells whether some runner grades components of a technology.
     * @param technologyId catalog technology id, may be null
     * @return true for java, csharp, javascript and typescript
     */
    public static boolean hasRunner(String technologyId) {
        return technologyId != null && RUNNER_TECHNOLOGIES.contains(technologyId);
    }

    /**
     * The tasks a planner declares for a new component: a backend {@code run} and {@code test}; a frontend
     * {@code run}, plus {@code test} only when it also carries its frontend stack and a runner grades its
     * technology (JavaScript and TypeScript, graded by Vitest; Angular only runs). Without that stack the frontend
     * is never gradable, so it keeps {@code run} only.
     * @param function BACKEND or FRONTEND
     * @param technologyId catalog technology id
     * @param stackId the stack id the component carries, may be null
     * @return the tasks
     */
    public static List<Task> defaultTasks(ExecutionFunction function, String technologyId, String stackId) {
        boolean graded = function != ExecutionFunction.FRONTEND
                || hasRunner(technologyId) && CompositionValidator.isStackIdShape(stackId);
        return graded ? List.of(new Task("run", TaskKind.RUN), new Task("test", TaskKind.TEST))
                : List.of(new Task("run", TaskKind.RUN));
    }

    /**
     * The first TEST task the component declares.
     * @param component the component
     * @return its id, empty when it declares none
     */
    public static Optional<String> testTask(Component component) {
        return component.tasks() == null ? Optional.empty()
                : component.tasks().stream().filter(Objects::nonNull).filter(task -> task.kind() == TaskKind.TEST)
                        .map(Task::id).filter(id -> id != null && !id.isBlank()).findFirst();
    }

    /**
     * Why no runner can grade the component.
     * @param component the component
     * @return the reason, empty when it is gradable
     */
    public static Optional<String> whyNotGradable(Component component) {
        if (!hasRunner(component.technologyId())) {
            return Optional.of("no runner grades " + component.technologyId() + " components yet");
        }
        if (component.function() == ExecutionFunction.FRONTEND
                && !CompositionValidator.isStackIdShape(component.stackId())) {
            return Optional.of("no frontend stack of " + component.technologyId() + " is available in this"
                    + " deployment, so no runner grades it");
        }
        if (testTask(component).isEmpty()) {
            return Optional.of("the component declares no TEST task, so no runner grades it");
        }
        return Optional.empty();
    }

    /**
     * Tells whether a runner can grade the component.
     * @param component the component
     * @return true when {@link #whyNotGradable} has no reason
     */
    public static boolean isGradable(Component component) {
        return whyNotGradable(component).isEmpty();
    }

    /**
     * Tells whether a hidden test path follows the frontend template convention: below the component's tests root,
     * in {@code tests/hidden/}, a Vitest file ending in {@code .test.js} or {@code .test.ts}.
     * @param component the frontend component
     * @param path repository path of the hidden test
     * @return true when the template's Vitest configuration picks it up
     */
    public static boolean isFrontendHiddenTestPath(Component component, String path) {
        return path != null && RepositoryPathPolicy.ALL_REPOSITORY_EXCEPT_GIT.isAllowed(path)
                && path.startsWith(frontendHiddenFolder(component))
                && (path.endsWith(".test.js") || path.endsWith(".test.ts"));
    }

    /**
     * The folder of a frontend's hidden tests.
     * @param component the frontend component
     * @return {@code tests/components/<id>/tests/hidden/}
     */
    public static String frontendHiddenFolder(Component component) {
        return EvaluationDocument.HIDDEN_ROOT + component.id() + "/" + FRONTEND_HIDDEN_FOLDER;
    }
}
