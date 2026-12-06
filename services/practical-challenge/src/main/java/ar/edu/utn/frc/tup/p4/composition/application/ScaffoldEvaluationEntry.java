package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.ComponentGradability;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.ComponentEvaluation;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The entry a component the professor adds gets in the private evaluation, so the editor shows, and the save
 * commits, a component the Sandbox can grade on its own folder. Only a component a runner can grade is selected
 * ({@link ComponentGradability}); any other one is a support component with a warning that says why. It only
 * adds: an evaluation that does not exist starts from the one composition version 1 implied when the root project
 * moves ({@link ImplicitEvaluation#whenTheRootMoves}) and is not created otherwise, one that cannot be read is left
 * for the professor to repair, and an entry already written for the component is never replaced. A readable
 * evaluation is written again with the entry appended, so its content is kept but not its bytes.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
final class ScaffoldEvaluationEntry {

    /** The added component is declared but not selected for evaluation. */
    static final String NOT_SELECTED = "COMPONENT_NOT_SELECTED";

    private ScaffoldEvaluationEntry() {
    }

    /**
     * The evaluation with the added component.
     * @param evaluationJson the evaluation of the draft, null when the challenge has none
     * @param current the composition of the draft, which the implied evaluation is built from when there is none
     * @param proposed the composition with the added component, which decides whether the root project moves
     * @param added the component the scaffold adds
     * @param maxSelected most components the evaluation may select
     * @return the new evaluation, empty when its bytes must not change
     */
    static Optional<Result> adding(String evaluationJson, CompositionDocument current, CompositionDocument proposed,
            Component added, int maxSelected) {
        EvaluationDocument document;
        if (evaluationJson == null || evaluationJson.isBlank()) {
            document = ImplicitEvaluation.whenTheRootMoves(current, proposed).orElse(null);
        } else {
            try {
                document = CompositionParser.parseEvaluation(evaluationJson.getBytes(StandardCharsets.UTF_8))
                        .document();
            } catch (InvalidCompositionException unreadable) {
                log.debug("Unreadable evaluation left for the professor to repair: {}", unreadable.getMessage());
                return Optional.empty();
            }
        }
        if (document == null) {
            return Optional.empty();
        }
        List<ComponentEvaluation> entries = document.components() == null ? List.of() : document.components();
        if (entries.stream().filter(Objects::nonNull).anyMatch(entry -> added.id().equals(entry.componentId()))) {
            return Optional.empty();
        }
        List<ComponentEvaluation> withAdded = new ArrayList<>(entries);
        withAdded.add(new ComponentEvaluation(added.id(), added.root(), List.of()));
        List<String> selected = document.selectedComponents();
        String warning = null;
        List<String> selection = selected;
        Optional<String> notGradable = ComponentGradability.whyNotGradable(added);
        if (notGradable.isPresent()) {
            warning = "The component is added as a support component and is not graded: " + notGradable.get();
        } else if (selected == null) {
            warning = "The evaluation selects no component explicitly, so the component is added as a support"
                    + " component and is not graded; list it in selected_components to grade it";
        } else if (selected.size() >= maxSelected) {
            warning = "The evaluation already selects " + selected.size() + " components, the limit of"
                    + " app.composition.max-selected-components, so the component is added as a support component"
                    + " and is not graded";
        } else {
            selection = new ArrayList<>(selected);
            selection.add(added.id());
        }
        String json = EvaluationDocumentWriter.write(new EvaluationDocument(document.compositionVersion(),
                selection == null ? null : List.copyOf(selection), List.copyOf(withAdded)));
        return Optional.of(new Result(json, Optional.ofNullable(warning)));
    }

    /**
     * The new evaluation.
     * @param json its text
     * @param notSelected why the component was not selected, empty when it was
     */
    record Result(String json, Optional<String> notSelected) {
    }
}
