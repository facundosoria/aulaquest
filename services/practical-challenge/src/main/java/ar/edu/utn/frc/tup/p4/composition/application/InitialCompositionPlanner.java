package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldProposal;
import ar.edu.utn.frc.tup.p4.composition.domain.ComponentGradability;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Task;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.ExecutionMode;
import ar.edu.utn.frc.tup.p4.composition.domain.V1Projection;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.Function;

/**
 * Plans the first composition of a new draft. It only describes the project the template already holds, so the
 * only proposed file is the composition document: nothing is scaffolded, overwritten or deleted. The proposal is
 * made only when the document validates and its version 1 projection is exactly the stack of the challenge.
 */
@SuppressWarnings("PMD.CommentSize")
public final class InitialCompositionPlanner {

    /** Code of a draft that already has a composition. */
    static final String ALREADY_PRESENT = "COMPOSITION_ALREADY_PRESENT";

    /** Code of a stack that version 1 cannot express. */
    static final String NOT_REPRESENTABLE = "STACK_NOT_REPRESENTABLE";

    /** Code of a stack requested for a challenge that does not have exactly one BACKEND component. */
    static final String SINGLE_COMPONENT = "STACK_ID_REQUIRES_SINGLE_COMPONENT";

    /** Field of the diagnostics that names the stack. */
    private static final String STACK_FIELD = "stack_id";

    /** Field of the diagnostics that names the technology. */
    private static final String TECHNOLOGY_FIELD = "technology_id";

    /** Limits of a composition. */
    private final CompositionLimits limits;

    /**
     * Creates the planner.
     * @param executionLimits the composition limits
     */
    public InitialCompositionPlanner(CompositionLimits executionLimits) {
        this.limits = executionLimits;
    }

    /**
     * The web stack chosen in the creation screen.
     * @param stackId the web stack id chosen, null for the legacy console component
     * @param stackCheck problems of the stack ids of a document; empty when all are usable
     * @param draftFile reads a file of the draft, so a frontend can be wired to its backend; empty when absent
     * @param httpPorts the port an HTTP service backend listens on; null when unknown, which leaves the frontend
     *        as the draft holds it
     */
    public record StackChoice(String stackId, Function<CompositionDocument, List<CompositionDiagnostic>> stackCheck,
            Function<String, Optional<String>> draftFile, Function<Component, OptionalInt> httpPorts) {

        /**
         * Creates a choice that wires no frontend to its backend.
         * @param chosenStackId the web stack id chosen, null for the legacy console component
         * @param problemsOf problems of the stack ids of a document
         */
        public StackChoice(String chosenStackId,
                Function<CompositionDocument, List<CompositionDiagnostic>> problemsOf) {
            this(chosenStackId, problemsOf, path -> Optional.empty(), null);
        }
    }

    /**
     * The stack a challenge was created with.
     * @param language backend language
     * @param frontendKind selected frontend
     * @param executionFunction declared function of a standalone JavaScript challenge, may be null
     */
    public record Stack(ProgrammingLanguage language, FrontendKind frontendKind, ExecutionFunction executionFunction) {
    }

    /**
     * One component the template already holds.
     * @param id component id
     * @param technologyId catalog technology
     * @param function logical function
     * @param mode how it runs
     * @param root repository directory
     */
    public record Part(String id, String technologyId, ExecutionFunction function, ExecutionMode mode, String root) {
    }

    /**
     * Plans the initial composition.
     * @param stack the stack of the challenge
     * @param catalogVersion catalog version to write
     * @param chooser the approved runtime of a part, empty when it cannot run in this deployment
     * @param draftComposition composition text of the draft, null when absent
     * @param draftPaths every path of the draft
     * @param layouts the files each toolchain requires
     * @return the proposal or the reasons it was refused
     */
    @SuppressWarnings("PMD.ExcessiveParameterList")
    public ScaffoldProposal plan(Stack stack, int catalogVersion, Function<Part, Optional<Chosen>> chooser,
            String draftComposition, Set<String> draftPaths, ComponentLayouts layouts) {
        return plan(stack, catalogVersion, chooser, draftComposition, draftPaths, layouts,
                new StackChoice(null, document -> List.of()));
    }

    /**
     * Plans the initial composition, optionally with the web stack chosen in the creation screen. A stack goes on
     * the single BACKEND component, which then runs as an HTTP service; a challenge may also carry a FRONTEND
     * component beside it, which keeps its own root and dev server and never carries the stack. A challenge
     * without exactly one backend is refused. The stack itself (known, matching, available) is judged by
     * {@code stackCheck}, which the service layer supplies, so this planner stays pure; it also runs when no
     * stack is named, because a component without one still counts as an HTTP service when it runs as one.
     * Without a stack the output is the same as before.
     * @param stack the stack of the challenge
     * @param catalogVersion catalog version to write
     * @param chooser the approved runtime of a part, empty when it cannot run in this deployment
     * @param draftComposition composition text of the draft, null when absent
     * @param draftPaths every path of the draft
     * @param layouts the files each toolchain requires
     * @param choice the web stack chosen and the check that judges it
     * @return the proposal or the reasons it was refused
     */
    @SuppressWarnings({"PMD.ExcessiveParameterList", "PMD.CognitiveComplexity", "PMD.CyclomaticComplexity"})
    public ScaffoldProposal plan(Stack stack, int catalogVersion, Function<Part, Optional<Chosen>> chooser,
            String draftComposition, Set<String> draftPaths, ComponentLayouts layouts, StackChoice choice) {
        String stackId = choice.stackId();
        Function<CompositionDocument, List<CompositionDiagnostic>> stackCheck = choice.stackCheck();
        if (draftComposition != null && !draftComposition.isBlank() || draftPaths.contains(CompositionDocument.PATH)) {
            return refused(ALREADY_PRESENT, null, "The draft already has a composition; it is never rewritten",
                    false);
        }
        List<Part> parts = InitialParts.partsOf(stack);
        if (parts.isEmpty()) {
            return refused(NOT_REPRESENTABLE, null, "Version 1 cannot describe this stack as a composition", false);
        }
        if (stackId != null) {
            Part backend = InitialParts.backendToStack(parts);
            if (backend == null) {
                return refused(SINGLE_COMPONENT, STACK_FIELD, "A web stack describes the BACKEND component of a "
                        + "challenge; it needs exactly one component that runs as a backend", true);
            }
            parts = InitialParts.withStack(parts, backend.id());
        }
        List<Component> components = new ArrayList<>();
        for (Part part : parts) {
            // Only the backend part of a stack challenge carries the stack; its files come from the stack template.
            boolean stacked = stackId != null && part.function() == ExecutionFunction.BACKEND;
            Optional<Chosen> chosen = chooser.apply(part);
            if (chosen.isEmpty()) {
                return refused("COMPONENT_CAPABILITY_UNAVAILABLE", TECHNOLOGY_FIELD,
                        part.technologyId() + " cannot run as " + part.function() + " in this deployment", false);
            }
            // The files of a stack component come from its template, which the service checks; the draft holds none.
            // Every other component, the frontend included, still needs the files its toolchain requires.
            List<String> missing = stacked ? List.of() : InitialParts.missing(part, layouts, draftPaths);
            if (!missing.isEmpty()) {
                return refused("TEMPLATE_LAYOUT_INCOMPLETE", TECHNOLOGY_FIELD,
                        "The draft lacks required files: " + String.join(", ", missing), false);
            }
            Component built = component(part, chosen.get());
            components.add(stacked ? withStack(built, stackId) : built);
        }
        if (stackId != null) {
            components = withFrontendStacks(components, stackCheck);
        }
        CompositionDocument document = new CompositionDocument(CompositionDocument.VERSION, catalogVersion,
                components);
        if (!CompositionValidator.validate(document, limits).isEmpty() || stackId == null && !matches(document, stack)) {
            return refused("COMPOSITION_DOCUMENT_INVALID", null,
                    "The derived composition does not validate against the stack of the challenge", false);
        }
        List<CompositionDiagnostic> stackProblems = stackCheck.apply(document);
        if (!stackProblems.isEmpty()) {
            String field = stackId == null ? TECHNOLOGY_FIELD : STACK_FIELD;
            return ScaffoldProposal.rejected(stackProblems.stream().map(item -> new ScaffoldDiagnostic(item.code(),
                    field, item.componentId(), item.message(),
                    ComponentStackPolicy.isRepairable(item.code()))).toList());
        }
        return InitialWiring.wired(document, draftPaths, choice, limits);
    }

    // A JavaScript or TypeScript frontend beside a stacked backend is graded by the frontend stack of its
    // technology when the deployment runs it; it never carries a stack the deployment does not run.
    private static List<Component> withFrontendStacks(List<Component> components,
            Function<CompositionDocument, List<CompositionDiagnostic>> stackCheck) {
        List<Component> result = new ArrayList<>();
        for (Component component : components) {
            List<Component> others = InitialParts.without(components, component);
            result.add(ComponentStackPolicy.withUsableFrontendStack(component, others, stackCheck));
        }
        return result;
    }

    /**
     * Builds the component of a part: a frontend declares {@code run}, a backend declares {@code run} and
     * {@code test}, and none declares a dependency or a test.
     * @param part the part the template holds
     * @param chosen the approved runtime and mode of the part
     * @return the component
     */
    public static Component component(Part part, Chosen chosen) {
        List<Task> tasks = ComponentGradability.defaultTasks(part.function(), part.technologyId(), null);
        return new Component(part.id(), part.technologyId(), chosen.runtimeRef(), part.function(), chosen.mode(),
                part.root(), tasks, List.of(), List.of(), null, null);
    }

    private static Component withStack(Component component, String stackId) {
        return new Component(component.id(), component.technologyId(), component.runtimeRef(), component.function(),
                component.mode(), component.root(), component.tasks(), component.dependsOn(), component.tests(),
                stackId, component.displayName());
    }

    private static boolean matches(CompositionDocument document, Stack stack) {
        V1Projection projection = V1Projection.of(document);
        FrontendKind kind = stack.frontendKind() == null ? FrontendKind.NONE : stack.frontendKind();
        boolean sameFunction = stack.language() != ProgrammingLanguage.JAVASCRIPT || kind != FrontendKind.NONE
                || projection.executionFunction() == (stack.executionFunction() == null
                        ? ExecutionFunction.BACKEND : stack.executionFunction());
        return projection.compatible() && projection.language() == stack.language()
                && projection.frontendKind() == kind && sameFunction;
    }

    private static ScaffoldProposal refused(String code, String field, String message, boolean repairable) {
        return ScaffoldProposal.rejected(List.of(new ScaffoldDiagnostic(code, field, null, message, repairable)));
    }
}
