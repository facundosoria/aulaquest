package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentStarterTests.Starter;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.ComponentEvaluation;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument.HiddenTest;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Declares the starter hidden tests in the private evaluation, next to what it
 * already says, and writes that document in the single format this module uses.
 */
@SuppressWarnings("PMD.CommentSize")
public final class StarterEvaluation {

    private StarterEvaluation() {
    }

    /**
     * Declares the starter tests in the private evaluation. Nothing is declared for a component the evaluation
     * does not select, because hidden tests on a support component are refused.
     * @param evaluationJson the evaluation as stored, null when there is none
     * @param starters the starter tests the save writes
     * @return the new content of the evaluation; empty when its bytes must not change
     */
    public static Optional<String> declaring(String evaluationJson, List<Starter> starters) {
        if (evaluationJson == null || evaluationJson.isBlank() || starters.isEmpty()) {
            return Optional.empty();
        }
        EvaluationDocument document;
        try {
            document = CompositionParser.parseEvaluation(evaluationJson.getBytes(StandardCharsets.UTF_8)).document();
        } catch (InvalidCompositionException unreadable) {
            return Optional.empty();
        }
        List<String> selected = document.selectedComponents();
        if (selected == null || selected.isEmpty()) {
            return Optional.empty();
        }
        List<ComponentEvaluation> entries = new ArrayList<>(
                document.components() == null ? List.of() : document.components());
        Set<String> claimed = claimedPaths(entries);
        boolean changed = false;
        for (Starter starter : starters) {
            changed |= declare(entries, claimed, starter, selected);
        }
        return changed ? Optional.of(evaluationJson(new EvaluationDocument(document.compositionVersion(),
                selected, List.copyOf(entries)))) : Optional.empty();
    }

    /**
     * Serializes the private evaluation, the one format this module writes it with.
     * @param document the evaluation
     * @return the JSON text, ending in a newline
     */
    public static String evaluationJson(EvaluationDocument document) {
        return EvaluationDocumentWriter.write(document);
    }

    private static boolean declare(List<ComponentEvaluation> entries, Set<String> claimed, Starter starter,
            List<String> selected) {
        String id = starter.component().id();
        if (!selected.contains(id) || claimed.contains(starter.entry().path())) {
            return false;
        }
        int index = indexOf(entries, id);
        if (index < 0) {
            entries.add(new ComponentEvaluation(id, starter.component().root(), List.of(starter.entry())));
        } else {
            entries.set(index, withHiddenTest(entries.get(index), starter.entry()));
        }
        claimed.add(starter.entry().path());
        return true;
    }

    private static ComponentEvaluation withHiddenTest(ComponentEvaluation entry, HiddenTest added) {
        List<HiddenTest> tests = new ArrayList<>(entry.hiddenTests() == null ? List.of() : entry.hiddenTests());
        tests.add(added);
        return new ComponentEvaluation(entry.componentId(), entry.sourceRoot(), List.copyOf(tests));
    }

    private static int indexOf(List<ComponentEvaluation> entries, String componentId) {
        for (int index = 0; index < entries.size(); index++) {
            ComponentEvaluation entry = entries.get(index);
            if (entry != null && componentId.equals(entry.componentId())) {
                return index;
            }
        }
        return -1;
    }

    private static Set<String> claimedPaths(List<ComponentEvaluation> entries) {
        Set<String> claimed = new HashSet<>();
        entries.stream().filter(Objects::nonNull).map(ComponentEvaluation::hiddenTests)
                .filter(Objects::nonNull).flatMap(List::stream)
                .filter(test -> test != null && test.path() != null).forEach(test -> claimed.add(test.path()));
        return claimed;
    }
}

