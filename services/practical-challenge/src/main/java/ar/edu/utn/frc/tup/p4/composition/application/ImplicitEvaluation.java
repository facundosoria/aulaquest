package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.ComponentGradability;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.ComponentEvaluation;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.composition.domain.V1Projection;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingDescriptor;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.SuiteComponentMapping;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.SuiteToComponentBlock;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * What composition version 1 graded implicitly, written down. A challenge that has a composition but no private
 * evaluation is graded as a whole through its root project; the moment a component is added that version 1 cannot
 * express, the evaluation becomes the only place that says which component is graded. This builds that evaluation
 * from the composition as it is, so adding a component keeps grading exactly what was graded before.
 *
 * <p>It is only written when the root project moves ({@link RootComponentMove#needed}): the Sandbox grades every
 * component on its own once each selected one declares a source root, against the tests under
 * {@code tests/components/<id>/}, and only the move puts the legacy hidden tests there. While version 1 still
 * expresses the composition nothing moves and no evaluation is written, so grading stays the implicit one. The hidden
 * tests of each entry stay empty: the move fills the root's with the tests it relocates.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
final class ImplicitEvaluation {

    /** A composition of one component. */
    private static final int SINGLE = 1;

    private ImplicitEvaluation() {
    }

    /**
     * The evaluation version 1 implied.
     * @param current the composition of the draft
     * @return the evaluation that selects the root project and declares every component, empty when version 1 does
     *         not express the composition or no runner grades its root project
     */
    static Optional<EvaluationDocument> of(CompositionDocument current) {
        if (current == null || current.components() == null
                || !V1Projection.of(current).compatible() && !isStackedRootFrontend(current)) {
            return Optional.empty();
        }
        Optional<Component> root = current.components().stream()
                .filter(component -> CompositionValidator.LEGACY_ROOT.equals(component.root())).findFirst();
        if (root.isEmpty() || !ComponentGradability.isGradable(root.get())) {
            return Optional.empty();
        }
        List<ComponentEvaluation> entries = current.components().stream()
                .map(component -> new ComponentEvaluation(component.id(), component.root(), List.of())).toList();
        return Optional.of(new EvaluationDocument(CompositionDocument.VERSION, List.of(root.get().id()), entries));
    }

    /**
     * The evaluation version 1 implied, for a draft without one that a component is added to. It exists only when the
     * proposed composition moves the root project, the one case in which version 1 grading cannot go on implicitly.
     * @param current the composition of the draft
     * @param proposed the composition with the added component
     * @return the implied evaluation, empty when the root project stays where it is or {@link #of} gives none
     */
    static Optional<EvaluationDocument> whenTheRootMoves(CompositionDocument current, CompositionDocument proposed) {
        return RootComponentMove.needed(proposed) ? of(current) : Optional.empty();
    }

    /**
     * Gives the JavaScript or TypeScript frontend that is the only component of the draft, in the repository root and
     * without a stack, its frontend stack and its TEST task, exactly as a frontend the scaffold adds gets them
     * ({@link ComponentStackPolicy#withUsableFrontendStack}). Version 1 graded that project implicitly with the language
     * profile over {@code tests/grading.yml}; once another component joins it, a root frontend can only be selected in
     * the evaluation with its stack, which is also what keeps the same Vitest profile. Nothing else of the component
     * changes, and a draft that already has an evaluation is never touched.
     * @param compositionJson the composition of the draft
     * @param draftEvaluation the private evaluation of the draft, null or blank when it has none
     * @param stackCheck the stack problems of a document, as the service layer supplies them
     * @return the composition with the root frontend stacked, the same text when nothing applies
     */
    static String withRootFrontendStack(String compositionJson, String draftEvaluation,
            Function<CompositionDocument, List<CompositionDiagnostic>> stackCheck) {
        if (compositionJson == null || draftEvaluation != null && !draftEvaluation.isBlank()) {
            return compositionJson;
        }
        CompositionDocument document;
        try {
            document = CompositionParser.parsePublic(compositionJson.getBytes(StandardCharsets.UTF_8)).document();
        } catch (InvalidCompositionException unreadable) {
            log.debug("Unreadable composition left as it is: {}", unreadable.getMessage());
            return compositionJson;
        }
        if (document.components() == null || document.components().size() != SINGLE) {
            return compositionJson;
        }
        Component root = document.components().get(0);
        if (!CompositionValidator.LEGACY_ROOT.equals(root.root()) || root.stackId() != null) {
            return compositionJson;
        }
        Component stacked = ComponentStackPolicy.withUsableFrontendStack(root, List.of(), stackCheck);
        return stacked.equals(root) ? compositionJson : ComponentScaffoldPlanner.write(
                new CompositionDocument(document.compositionVersion(), document.catalogVersion(), List.of(stacked)));
    }

    // The only component, a frontend in the root that carries the stack of its technology: a stack is not a version 1
    // scalar, but the project is the one version 1 graded, now with the profile of its stack.
    private static boolean isStackedRootFrontend(CompositionDocument current) {
        if (current.components().size() != SINGLE) {
            return false;
        }
        Component only = current.components().get(0);
        return only != null && only.function() == ExecutionFunction.FRONTEND
                && CompositionValidator.LEGACY_ROOT.equals(only.root())
                && ComponentStackPolicy.frontendStackId(only.technologyId())
                        .filter(stack -> stack.equals(only.stackId())).isPresent();
    }

    /**
     * Completes a proposal that created the evaluation the draft lacked: every suite of the grading descriptor goes on
     * the root component, unless the descriptor already has a map (the root project move wrote it). A descriptor the
     * proposal carries, such as the one whose file selectors followed the move, is the one completed.
     * @param files the proposed files, the composition first
     * @param draftEvaluation the evaluation of the draft, null or blank when it has none
     * @param draftPaths every path of the draft
     * @param contentOf the content of a draft file, null when unknown
     * @return the proposed files, with the descriptor appended when it needs the map
     */
    static List<WorkspaceFile> withGradingMap(List<WorkspaceFile> files, String draftEvaluation,
            Set<String> draftPaths, UnaryOperator<String> contentOf) {
        boolean created = draftEvaluation == null || draftEvaluation.isBlank();
        Optional<WorkspaceFile> carried = files.stream()
                .filter(file -> GradingDescriptor.PATH.equals(file.path())).findFirst();
        Optional<EvaluationDocument> proposed = files.stream()
                .filter(file -> EvaluationDocument.PATH.equals(file.path())).findFirst()
                .map(file -> CompositionParser.parseEvaluation(file.content().getBytes(StandardCharsets.UTF_8))
                        .document());
        if (!created || proposed.isEmpty() || proposed.get().selectedComponents() == null
                || proposed.get().selectedComponents().isEmpty()
                || carried.isEmpty() && !draftPaths.contains(GradingDescriptor.PATH)) {
            return files;
        }
        String base = carried.map(WorkspaceFile::content).orElseGet(() -> contentOf.apply(GradingDescriptor.PATH));
        Optional<String> grading = gradingWith(base, proposed.get().selectedComponents().get(0));
        if (grading.isEmpty()) {
            return files;
        }
        List<WorkspaceFile> completed = new ArrayList<>(files);
        completed.removeIf(file -> GradingDescriptor.PATH.equals(file.path()));
        completed.add(new WorkspaceFile(GradingDescriptor.PATH, grading.get()));
        return completed;
    }

    /**
     * The grading descriptor with every suite on the root component, as the Sandbox requires once the evaluation
     * selects components.
     * @param gradingYaml the text of {@code tests/grading.yml}, null when the draft has none
     * @param rootId the component version 1 grades
     * @return the descriptor with the {@code suite_to_component} block; empty when there is no descriptor to read,
     *         it declares no suite or it already carries a mapping
     */
    static Optional<String> gradingWith(String gradingYaml, String rootId) {
        if (gradingYaml == null || gradingYaml.isBlank()) {
            return Optional.empty();
        }
        return GradingDescriptor.read(gradingYaml).descriptor()
                .filter(descriptor -> !descriptor.hasMapping())
                .flatMap(descriptor -> SuiteComponentMapping.determined(descriptor, List.of(rootId)))
                .map(mapping -> SuiteToComponentBlock.write(gradingYaml, mapping));
    }
}
