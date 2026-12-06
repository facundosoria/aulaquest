package ar.edu.utn.frc.tup.p4.workspace.validation.composition;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentLayouts;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.Chosen;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentStarterTests;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionCapabilityService;
import ar.edu.utn.frc.tup.p4.composition.application.CompositionParser;
import ar.edu.utn.frc.tup.p4.composition.application.EvaluationDocumentWriter;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Part;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.Stack;
import ar.edu.utn.frc.tup.p4.composition.application.InitialCompositionPlanner.StackChoice;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionLimits;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.ComponentEvaluation;
import ar.edu.utn.frc.tup.p4.composition.infrastructure.CompositionProperties;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Writes the version 2 composition of a challenge that was created with a web stack, at the moment its repository is
 * generated, so the professor does not have to add it by hand before the challenge can be published.
 *
 * <p>The stack template is laid out under the folder of its BACKEND component, so the composition is derived from the
 * same facts the layout used: the planner that proposes the first composition of a draft, the capabilities of this
 * deployment and the files the repository really has. Two files come out of it: the public topology at
 * {@value CompositionDocument#PATH} and the private evaluation at {@value EvaluationDocument#PATH}, which selects the
 * stack component as the one that is graded (a stack cannot be published without an explicit selection). The
 * evaluation is written where the sanitizer finds private files, so it ends on the {@code tests} branch.
 *
 * <p>The seed never blocks provisioning: when the planner refuses the stack, or the result would not be publishable,
 * it writes nothing and says why in the log, and the challenge stays as it was before this existed.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class StackCompositionSeed {

    /** Logger. */
    private static final Logger LOG = LoggerFactory.getLogger(StackCompositionSeed.class);

    /** Plans the first composition. */
    private final InitialCompositionPlanner planner;

    /** What may run in this deployment. */
    private final CompositionCapabilityService capabilities;

    /** Required files of a toolchain layout. */
    private final ComponentLayouts layouts;

    /** Execution budget the document must respect. */
    private final CompositionLimits limits;

    /**
     * Creates the seed.
     * @param initialPlanner plans the first composition
     * @param capabilityService what may run in this deployment
     * @param componentLayouts the files each toolchain requires
     * @param properties composition settings, source of the execution budget
     */
    public StackCompositionSeed(InitialCompositionPlanner initialPlanner,
            CompositionCapabilityService capabilityService, ComponentLayouts componentLayouts,
            CompositionProperties properties) {
        this.planner = initialPlanner;
        this.capabilities = capabilityService;
        this.layouts = componentLayouts;
        this.limits = properties.limits();
    }

    /**
     * Derives the composition files of a stack challenge: the public composition, the private evaluation (the stack
     * component plus every component with a starter, i.e. a JavaScript or TypeScript frontend) and the starters.
     * {@code tests/grading.yml} is never touched: the professor adds the suite of the frontend.
     * @param stackId the web stack the challenge was created with
     * @param language the backend language of the challenge
     * @param frontendKind the frontend next to the backend, null or NONE for none
     * @param paths every path the generated repository will have, already laid out
     * @return the files to add (the public composition first, then the private evaluation, then the starters),
     *         empty when the challenge already has a composition or none can be derived
     */
    public List<WorkspaceFile> files(String stackId, ProgrammingLanguage language, FrontendKind frontendKind,
            Collection<String> paths) {
        Set<String> draft = new HashSet<>(paths);
        if (draft.contains(CompositionDocument.PATH) || draft.contains(EvaluationDocument.PATH)) {
            return List.of();
        }
        var proposal = planner.plan(new Stack(language, frontendKind, null),
                capabilities.capabilities().catalogVersion(), this::chosenFor, null, draft, layouts,
                new StackChoice(stackId, capabilities::stackProblems));
        if (!proposal.proposed()) {
            LOG.warn("STACK_COMPOSITION_NOT_SEEDED stackId={} reasons={}", stackId,
                    proposal.diagnostics().stream().map(diagnostic -> diagnostic.code()).toList());
            return List.of();
        }
        CompositionDocument planned = CompositionParser.parsePublic(
                proposal.files().get(0).content().getBytes(StandardCharsets.UTF_8)).document();
        CompositionDocument document = new CompositionDocument(planned.compositionVersion(),
                planned.catalogVersion(), planned.components().stream()
                        .map(component -> DetectedCompositionPlanner.withVisibleTests(component, draft)).toList());
        Optional<CompositionDocument.Component> stacked = document.components().stream()
                .filter(component -> component.stackId() != null).findFirst();
        if (stacked.isEmpty()) {
            LOG.warn("STACK_COMPOSITION_NOT_SEEDED stackId={} reasons=[NO_STACK_COMPONENT]", stackId);
            return List.of();
        }
        CompositionDocument.Component evaluated = stacked.get();
        Optional<ComponentStarterTests.Starter> starter = freeStarter(evaluated, draft);
        if ((evaluated.tests() == null || evaluated.tests().isEmpty()) && starter.isEmpty()) {
            LOG.warn("STACK_COMPOSITION_NOT_SEEDED stackId={} reasons=[NO_TEST_TO_EVALUATE]", stackId);
            return List.of();
        }
        // The stack component is selected with its starter; every other component that has a starter (a JavaScript or
        // TypeScript frontend) is selected too. The frontend scores 0 (COMPONENT_NOT_SCORED) until the professor adds
        // a suite. A component without a starter stays out.
        List<ComponentStarterTests.Starter> starters = new ArrayList<>(starter.stream().toList());
        document.components().stream().filter(component -> !component.id().equals(evaluated.id()))
                .flatMap(component -> freeStarter(component, draft).stream()).forEach(starters::add);
        List<CompositionDocument.Component> graded = new ArrayList<>(List.of(evaluated));
        starters.stream().map(ComponentStarterTests.Starter::component)
                .filter(component -> !component.id().equals(evaluated.id())).forEach(graded::add);
        EvaluationDocument evaluation = new EvaluationDocument(CompositionDocument.VERSION,
                graded.stream().map(CompositionDocument.Component::id).toList(), graded.stream()
                        .map(component -> new ComponentEvaluation(component.id(), component.root(), starters.stream()
                                .filter(item -> item.component().id().equals(component.id()))
                                .map(ComponentStarterTests.Starter::entry).toList())).toList());
        List<CompositionDiagnostic> problems = new ArrayList<>(CompositionValidator.validate(document, limits));
        if (problems.isEmpty()) {
            problems.addAll(CompositionValidator.validate(document, evaluation, limits));
            problems.addAll(CompositionValidator.publicationBlockers(document, evaluation));
        }
        if (!problems.isEmpty()) {
            LOG.warn("STACK_COMPOSITION_NOT_SEEDED stackId={} reasons={}", stackId,
                    problems.stream().map(CompositionDiagnostic::code).toList());
            return List.of();
        }
        List<WorkspaceFile> files = new ArrayList<>();
        files.add(new WorkspaceFile(CompositionDocument.PATH, ComponentScaffoldPlanner.write(document)));
        files.add(new WorkspaceFile(EvaluationDocument.PATH, EvaluationDocumentWriter.write(evaluation)));
        starters.forEach(item -> files.addAll(item.files()));
        return List.copyOf(files);
    }

    private static Optional<ComponentStarterTests.Starter> freeStarter(CompositionDocument.Component component,
            Set<String> draft) {
        return ComponentStarterTests.of(component).filter(item -> !ComponentStarterTests.occupies(item, draft));
    }

    private Optional<Chosen> chosenFor(Part part) {
        return capabilities.capabilities().capabilities().stream()
                .filter(item -> item.available() && item.technologyId().equals(part.technologyId())
                        && item.function().equals(part.function().name()) && item.mode().equals(part.mode().name()))
                .findFirst().map(item -> new Chosen(item.runtimeRef(), part.mode()));
    }
}
