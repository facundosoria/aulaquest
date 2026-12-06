package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.ComponentGradability;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract;
import ar.edu.utn.frc.tup.p4.composition.domain.WebStackContract.Stack;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionCapabilitiesResponse.WebStack;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Judges the {@code stack_id} of the components against the stack contract and this deployment. The pure
 * validator only checks the shape; this policy knows the catalog of stacks and what the deployment makes
 * available. Like the capability diagnostic, everything it reports blocks publication while the draft stays
 * savable. A document without any {@code stack_id} yields nothing, with or without a contract, unless it runs more
 * HTTP services than this deployment allows: a backend counts as one with or without a stack. A stack describes
 * the function its own mode runs, so the same table judges a BACKEND web stack and a FRONTEND browser one.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public final class ComponentStackPolicy {

    /** The id is not a stack of the contract. */
    public static final String UNKNOWN = "STACK_ID_UNKNOWN";

    /** The id names a legacy stack the composition does not express (a legacy stack that is not a console one). */
    public static final String UNSUPPORTED = "STACK_ID_UNSUPPORTED";

    /** The technology of the component is not the one of the stack. */
    public static final String TECHNOLOGY_MISMATCH = "STACK_TECHNOLOGY_MISMATCH";

    /** The mode of the component is not the one of the stack. */
    public static final String MODE_MISMATCH = "STACK_MODE_MISMATCH";

    /** The function of the component is not the one the stack runs. */
    public static final String FUNCTION_MISMATCH = "STACK_FUNCTION_MISMATCH";

    /** The component is not in the folder the stack template is scaffolded to. */
    public static final String ROOT_MISMATCH = "STACK_ROOT_MISMATCH";

    /** Folder that holds the components of a web stack; the component of id {@code x} lives in {@code components/x}. */
    public static final String COMPONENTS_FOLDER = "components/";

    /** The deployment cannot run the stack. */
    public static final String UNAVAILABLE = "STACK_UNAVAILABLE";

    /** The composition runs more HTTP services than this deployment allows. */
    public static final String MULTI_SERVICE_UNAVAILABLE = "STACK_MULTI_SERVICE_UNAVAILABLE";

    /** The stack the Sandbox grades the frontend of a technology with, by technology. */
    private static final Map<String, String> FRONTEND_STACKS = Map.of("javascript", "javascript-frontend",
            "typescript", "typescript-frontend");

    /** The stack the Sandbox grades a console component of another language than the job with, by technology. */
    private static final Map<String, String> CONSOLE_STACKS = Map.of("javascript", "javascript-console",
            "typescript", "typescript-console", "java", "java-console", "csharp", "csharp-console");

    /** Mode of the stacks a console component is graded with. */
    private static final String CONSOLE_MODE = "CONSOLE";

    /** Mode of the stacks a frontend is graded with. */
    private static final String BROWSER_DEV_SERVER = "BROWSER_DEV_SERVER";

    /** Availability of the web stacks, {@code null} when this deployment loads no contract. */
    private final WebStackAvailabilityService webStacks;

    /** Most HTTP services one composition may run. */
    private final int maxHttpServices;

    /**
     * Creates the policy with the default number of HTTP services.
     * @param availability the stack contract and availability, {@code null} when none is loaded
     */
    public ComponentStackPolicy(WebStackAvailabilityService availability) {
        this(availability, CompositionLimits.DEFAULT_MAX_HTTP_SERVICES);
    }

    /**
     * Creates the policy.
     * @param availability the stack contract and availability, {@code null} when none is loaded
     * @param httpServicesLimit most HTTP services one composition may run
     */
    public ComponentStackPolicy(WebStackAvailabilityService availability, int httpServicesLimit) {
        this.webStacks = availability;
        this.maxHttpServices = httpServicesLimit;
    }

    /**
     * Tells whether the author can repair a stack problem. A stack the deployment does not run cannot be fixed from
     * the draft, since enabling it belongs to the deployment; every other problem is in what the author wrote.
     * @param code the code of the stack problem
     * @return false for {@link #UNAVAILABLE}
     */
    public static boolean isRepairable(String code) {
        return !UNAVAILABLE.equals(code);
    }

    /**
     * Lists the stack problems of a document.
     * @param document the parsed document
     * @return the problems, empty when no component names a stack or all of them are usable
     */
    public List<CompositionDiagnostic> problems(CompositionDocument document) {
        List<CompositionDiagnostic> found = new ArrayList<>();
        List<Component> stacked = stacked(document);
        for (Component component : stacked) {
            judge(component, found);
        }
        List<Component> services = httpServices(document);
        if (services.size() > maxHttpServices) {
            services.forEach(component -> found.add(new CompositionDiagnostic(MULTI_SERVICE_UNAVAILABLE,
                    component.id(), "more than " + maxHttpServices + " HTTP services (app.composition.max-http-services) "
                            + "are unavailable: grading and resource limits of several services are not proven")));
        }
        return found;
    }

    /**
     * The frontend stack of a technology: the stack the Sandbox grades a JavaScript or TypeScript frontend with.
     * @param technologyId catalog technology id
     * @return {@code javascript-frontend} or {@code typescript-frontend}, empty for any other technology
     */
    public static Optional<String> frontendStackId(String technologyId) {
        return Optional.ofNullable(technologyId == null ? null : FRONTEND_STACKS.get(technologyId));
    }

    /**
     * The frontend with its frontend stack when the stack check accepts it, so it can be graded; the frontend as it
     * is otherwise. The stack is named only when it introduces no problem the stackless frontend does not have, so
     * an unknown or unavailable stack id never reaches the composition and the Sandbox.
     * @param frontend a FRONTEND component without a stack
     * @param others the other components of the composition
     * @param stackCheck the stack problems of a document, as the service layer supplies them
     * @return the frontend, with its stack when it is usable
     */
    public static Component withUsableFrontendStack(Component frontend, List<Component> others,
            Function<CompositionDocument, List<CompositionDiagnostic>> stackCheck) {
        Optional<String> stackId = frontendStackId(frontend.technologyId());
        if (frontend.function() != ExecutionFunction.FRONTEND || frontend.stackId() != null || stackId.isEmpty()
                || frontend.mode() != ExecutionMode.BROWSER_DEV_SERVER) {
            return frontend;
        }
        Component stacked = new Component(frontend.id(), frontend.technologyId(), frontend.runtimeRef(),
                frontend.function(), frontend.mode(), frontend.root(),
                ComponentGradability.defaultTasks(frontend.function(), frontend.technologyId(), stackId.get()),
                frontend.dependsOn(),
                frontend.tests(), stackId.get(), frontend.displayName());
        List<CompositionDiagnostic> without = stackCheck.apply(documentOf(others, frontend));
        boolean introduces = stackCheck.apply(documentOf(others, stacked)).stream()
                .anyMatch(item -> !without.contains(item));
        return introduces ? frontend : stacked;
    }

    /**
     * The stack the Sandbox grades a console component with, by technology: JavaScript and TypeScript, and the legacy
     * Java and C# console stacks, which the Sandbox runs per component with their own profile. A console component of
     * another language than the job's must carry it, or the Sandbox would run it with the job profile.
     * @param technologyId catalog technology id
     * @return {@code javascript-console}, {@code typescript-console}, {@code java-console} or {@code csharp-console},
     *         empty for any other technology
     */
    public static Optional<String> consoleStackId(String technologyId) {
        return Optional.ofNullable(technologyId == null ? null : CONSOLE_STACKS.get(technologyId));
    }

    /**
     * The console backend with its console stack when the stack check accepts it, so the Sandbox can grade it with
     * its own profile next to components of other languages; the component as it is otherwise. Like a frontend,
     * the stack is named only when it introduces no problem the stackless component does not have.
     * @param backend a BACKEND component without a stack
     * @param others the other components of the composition
     * @param stackCheck the stack problems of a document, as the service layer supplies them
     * @return the component, with its console stack when it is usable
     */
    public static Component withUsableConsoleStack(Component backend, List<Component> others,
            Function<CompositionDocument, List<CompositionDiagnostic>> stackCheck) {
        return withUsableConsoleStack(backend, others, stackCheck, null);
    }

    /**
     * The console backend with its console stack when it runs a language other than the challenge's and the stack
     * check accepts it. A component of the language of the challenge is graded with the profile of the job already,
     * so naming a stack on it would only make {@code component_stacks} travel for a challenge that never needed
     * them.
     * @param backend a BACKEND component without a stack
     * @param others the other components of the composition
     * @param stackCheck the stack problems of a document, as the service layer supplies them
     * @param challengeTechnologyId catalog technology of the language of the challenge, null when unknown
     * @return the component, with its console stack when it is needed and usable
     */
    public static Component withUsableConsoleStack(Component backend, List<Component> others,
            Function<CompositionDocument, List<CompositionDiagnostic>> stackCheck, String challengeTechnologyId) {
        Optional<String> stackId = consoleStackId(backend.technologyId());
        if (backend.function() != ExecutionFunction.BACKEND || backend.stackId() != null || stackId.isEmpty()
                || backend.mode() != ExecutionMode.CONSOLE || backend.technologyId().equals(challengeTechnologyId)) {
            return backend;
        }
        Component stacked = new Component(backend.id(), backend.technologyId(), backend.runtimeRef(),
                backend.function(), backend.mode(), backend.root(), backend.tasks(), backend.dependsOn(),
                backend.tests(), stackId.get(), backend.displayName());
        List<CompositionDiagnostic> without = stackCheck.apply(documentOf(others, backend));
        boolean introduces = stackCheck.apply(documentOf(others, stacked)).stream()
                .anyMatch(item -> !without.contains(item));
        return introduces ? backend : stacked;
    }

    private static CompositionDocument documentOf(List<Component> others, Component last) {
        List<Component> all = new ArrayList<>(others);
        all.add(last);
        return new CompositionDocument(CompositionDocument.VERSION, 1, all);
    }

    private static List<Component> httpServices(CompositionDocument document) {
        if (document.components() == null) {
            return List.of();
        }
        // A frontend never counts, even with a stack: a frontend stack is graded by Vitest and runs no service.
        return document.components().stream().filter(component -> component != null
                && component.mode() == ExecutionMode.HTTP_SERVICE
                && component.function() != ExecutionFunction.FRONTEND
                && (component.function() == ExecutionFunction.BACKEND
                        || CompositionValidator.isStackIdShape(component.stackId()))).toList();
    }

    private static List<Component> stacked(CompositionDocument document) {
        if (document.components() == null) {
            return List.of();
        }
        return document.components().stream().filter(component -> component != null
                && CompositionValidator.isStackIdShape(component.stackId())).toList();
    }

    private void judge(Component component, List<CompositionDiagnostic> found) {
        if (webStacks == null) {
            found.add(new CompositionDiagnostic(UNAVAILABLE, component.id(),
                    "no stack contract is loaded in this deployment"));
            return;
        }
        Optional<Stack> stack = webStacks.stackById(component.stackId());
        if (stack.isEmpty()) {
            found.add(new CompositionDiagnostic(UNKNOWN, component.id(),
                    "stack_id is not a stack of the stack contract"));
        } else if (WebStackContract.STATUS_LEGACY.equals(stack.get().status())
                && !CONSOLE_MODE.equals(stack.get().mode())) {
            found.add(new CompositionDiagnostic(UNSUPPORTED, component.id(), "the legacy stack "
                    + component.stackId() + " is expressed by leaving stack_id out"));
        } else if (CONSOLE_MODE.equals(stack.get().mode())) {
            // A script console stack describes a console component in its own folder, which the Sandbox grades with
            // its own profile; it runs no service, so no readiness or port is judged.
            matches(component, stack.get(), found, false);
        } else if (BROWSER_DEV_SERVER.equals(stack.get().mode())) {
            judgeFrontend(component, stack.get(), found);
        } else if (matches(component, stack.get(), found, true)) {
            Optional<WebStack> availability = webStacks.availabilityOf(component.stackId());
            if (availability.isEmpty() && ExecutionMode.HTTP_SERVICE.name().equals(stack.get().mode())) {
                // The contract declares it and the shape matches, but this build cannot resolve the combination:
                // a service it cannot run is not provisionable, so the composition cannot be published.
                found.add(new CompositionDiagnostic(UNAVAILABLE, component.id(), "this deployment cannot run the "
                        + "stack " + component.stackId() + ": its combination is not one it executes"));
            }
            availability.filter(item -> !item.available())
                    .map(WebStack::unavailableReason).ifPresent(reason -> found.add(
                            new CompositionDiagnostic(UNAVAILABLE, component.id(), reason)));
        }
    }

    // A frontend stack names no service: its component keeps the folder of its own template, and the deployment
    // decides whether its Vitest runner is available.
    private void judgeFrontend(Component component, Stack stack, List<CompositionDiagnostic> found) {
        if (matches(component, stack, found, false)) {
            Optional<WebStack> availability = webStacks.frontendStackAvailability(component.stackId());
            // A browser stack this build does not resolve keeps being accepted as before; only a frontend stack it
            // resolves (the Vitest ones) depends on the deployment having opted in.
            availability.filter(item -> !item.available()).map(WebStack::unavailableReason).ifPresent(reason ->
                    found.add(new CompositionDiagnostic(UNAVAILABLE, component.id(), reason)));
        }
    }

    private static boolean matches(Component component, Stack stack, List<CompositionDiagnostic> found,
            boolean inStackFolder) {
        int before = found.size();
        if (!stack.technologyId().equals(component.technologyId())) {
            found.add(new CompositionDiagnostic(TECHNOLOGY_MISMATCH, component.id(),
                    "the stack " + stack.id() + " runs " + stack.technologyId()));
        }
        if (component.mode() == null || !stack.mode().equals(component.mode().name())) {
            found.add(new CompositionDiagnostic(MODE_MISMATCH, component.id(),
                    "the stack " + stack.id() + " runs as " + stack.mode()));
        }
        StackMode described = StackMode.of(stack.mode());
        if (described == null || component.function() != described.function) {
            found.add(new CompositionDiagnostic(FUNCTION_MISMATCH, component.id(), "the stack " + stack.id()
                    + " describes " + (described == null ? "a component function this deployment does not run"
                            : "a " + described.function + " component")));
        }
        if (inStackFolder && component.id() != null && !rootOf(component.id()).equals(component.root())) {
            found.add(new CompositionDiagnostic(ROOT_MISMATCH, component.id(), "the template of the stack "
                    + stack.id() + " lives in " + rootOf(component.id()) + ", relative to the repository root"));
        }
        return found.size() == before;
    }

    /**
     * What a component must be to carry a stack of an execution mode. The stack describes the function it runs,
     * so a web service describes a BACKEND and a browser stack a FRONTEND; either one lives in the folder of the
     * component, where its template is scaffolded. A mode this deployment does not run has no row.
     */
    private enum StackMode {

        /** Console program. */
        CONSOLE(ExecutionFunction.BACKEND),

        /** Web service with a runtime contract. */
        HTTP_SERVICE(ExecutionFunction.BACKEND),

        /** Browser application served by a dev server. */
        BROWSER_DEV_SERVER(ExecutionFunction.FRONTEND);

        /** Function of the component that carries the stack. */
        private final ExecutionFunction function;

        StackMode(ExecutionFunction stackFunction) {
            this.function = stackFunction;
        }

        /**
         * Finds the row of a mode.
         * @param mode mode declared by the stack
         * @return the row, or null when this deployment does not run that mode
         */
        static StackMode of(String mode) {
            for (StackMode row : values()) {
                if (row.name().equals(mode)) {
                    return row;
                }
            }
            return null;
        }
    }

    /**
     * The root a web stack component must have.
     * @param componentId the component id
     * @return {@code components/<id>}
     */
    public static String rootOf(String componentId) {
        return COMPONENTS_FOLDER + componentId;
    }
}
