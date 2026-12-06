package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.Component;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument.VisibleTest;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionValidator;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.ComponentEvaluation;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.HiddenTest;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/** The two documents that name the folder of a component, rewritten for the folder the root project moves to. */
@SuppressWarnings("PMD.CommentSize")
final class RootMoveDocuments {

    private RootMoveDocuments() {
    }

    /**
     * The composition with the component in its new folder.
     * @param document the composition the proposal produced
     * @param root the component that sat in the repository root
     * @param target its new folder
     * @return the document, with the visible test paths of the component rebased
     */
    static CompositionDocument relocated(CompositionDocument document, Component root, String target) {
        List<Component> all = new ArrayList<>();
        for (Component component : document.components()) {
            all.add(root.id().equals(component.id()) ? new Component(root.id(), root.technologyId(), root.runtimeRef(),
                    root.function(), root.mode(), target, root.tasks(), root.dependsOn(), rebased(root.tests(), target),
                    root.stackId(), root.displayName()) : component);
        }
        return new CompositionDocument(document.compositionVersion(), document.catalogVersion(), all);
    }

    // A visible test path must stay inside the root of its component.
    private static List<VisibleTest> rebased(List<VisibleTest> tests, String target) {
        if (tests == null) {
            return List.of();
        }
        return tests.stream().map(test -> test == null || test.path() == null ? test
                : new VisibleTest(test.id(), test.task(), target + "/" + test.path())).toList();
    }

    /**
     * The evaluation naming the new folder as the {@code source_root} of the component.
     * @param evaluationJson the evaluation text, may be null
     * @param componentId the component that moved
     * @param target its new folder
     * @param hiddenPath the new path of a hidden test file that moves with the project, null when the file stays
     * @return the new text, empty when the evaluation does not change
     */
    static Optional<String> evaluationWith(String evaluationJson, String componentId, String target,
            Function<String, String> hiddenPath) {
        if (evaluationJson == null || evaluationJson.isBlank()) {
            return Optional.empty();
        }
        EvaluationDocument document;
        try {
            document = CompositionParser.parseEvaluation(evaluationJson.getBytes(StandardCharsets.UTF_8)).document();
        } catch (InvalidCompositionException unreadable) {
            return Optional.empty();
        }
        if (document.components() == null) {
            return Optional.empty();
        }
        boolean changed = false;
        List<ComponentEvaluation> entries = new ArrayList<>();
        for (ComponentEvaluation entry : document.components()) {
            ComponentEvaluation rewritten = entry != null && Objects.equals(componentId, entry.componentId())
                    ? rebased(entry, target, hiddenPath) : entry;
            changed |= !Objects.equals(rewritten, entry);
            entries.add(rewritten);
        }
        return changed ? Optional.of(EvaluationDocumentWriter.write(new EvaluationDocument(
                document.compositionVersion(), document.selectedComponents(), entries))) : Optional.empty();
    }

// The source root and the hidden test paths of the component that moved.
private static ComponentEvaluation rebased(ComponentEvaluation entry, String target,
        Function<String, String> hiddenPath) {
    String root = CompositionValidator.LEGACY_ROOT.equals(entry.sourceRoot()) ? target : entry.sourceRoot();
    List<HiddenTest> tests = entry.hiddenTests() == null ? null : rebasedHidden(entry.hiddenTests(), hiddenPath);
    return new ComponentEvaluation(entry.componentId(), root, tests);
}

// A hidden test names its file by repository path, so it follows the file when the file moves.
    private static List<HiddenTest> rebasedHidden(List<HiddenTest> tests, Function<String, String> hiddenPath) {
        return tests.stream().map(test -> {
            String moved = test == null || test.path() == null ? null : hiddenPath.apply(test.path());
            return moved == null ? test : new HiddenTest(test.id(), test.task(), moved);
        }).toList();
    }
}
