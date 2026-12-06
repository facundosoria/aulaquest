package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentStarterTests.Starter;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.InvalidCompositionException;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import lombok.extern.slf4j.Slf4j;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The starter hidden test the add-component preview proposes for the
 * component it adds, so it lands in the editor draft with the rest of the
 * add: the professor sees it, can edit it, and undoes it with the add. The
 * save commits the draft and adds nothing of its own.
 *
 * <p>A selected, gradable component gets the starter of
 * {@link ComponentStarterTests}, its declaration in the private evaluation
 * ({@link StarterEvaluation}) and a suite of {@code tests/grading.yml} that
 * selects it ({@link StarterSuites}), with the {@code suite_to_component}
 * entry the folder rule derives ({@link SuiteToComponentDerivation}). The
 * grading file is the one of the draft, else the saved one. A component the
 * evaluation does not select, whose folder already holds files, or whose
 * console C# tree lacks the student project gets none. The professor is
 * told, as {@code COMPONENT_STARTER_ONLY}, that such a component scores for
 * any code until the starter or its suites change.
 */
@Slf4j
@SuppressWarnings("PMD.CommentSize")
final class ScaffoldStarter {

    /** Warning of a component only its unchanged starter scores. */
    static final String STARTER_ONLY = "COMPONENT_STARTER_ONLY";

    /** Folder of the private branch. */
    private static final String TESTS = "tests/";

    private ScaffoldStarter() {
    }

    /**
     * The proposal with the starter of the added component.
     * @param applied the proposal, the proposed composition first
     * @param addedId the id of the added component
     * @param drafted the files of the draft before the proposal
     * @param draftEvaluation the evaluation of the draft, null when it has none
     * @return the proposal with the starter files, the evaluation and grading
     *         file edits and the warning; unchanged when no starter applies
     */
    static RootComponentMove.Applied with(RootComponentMove.Applied applied, String addedId,
            List<WorkspaceFile> drafted, String draftEvaluation) {
        if (!applied.diagnostics().isEmpty() || applied.files().isEmpty() || addedId == null) {
            return applied;
        }
        List<WorkspaceFile> tree = ScaffoldDraftJudge.resulting(drafted, applied.deletedPaths(), applied.files());
        String evaluation = ScaffoldDraftJudge.textOf(applied.files(), EvaluationDocument.PATH, draftEvaluation);
        Optional<Starter> starter = starterOf(applied, addedId, tree, evaluation);
        if (starter.isEmpty()) {
            return applied;
        }
        Map<String, WorkspaceFile> proposed = byPath(applied.files());
        StarterEvaluation.declaring(evaluation, List.of(starter.get())).ifPresent(declared -> proposed.put(
                EvaluationDocument.PATH, new WorkspaceFile(EvaluationDocument.PATH, declared)));
        starter.get().files().forEach(file -> proposed.put(file.path(), file));
        List<WorkspaceFile> hidden = new ArrayList<>(ScaffoldDraftJudge.resulting(tree, List.of(),
                List.copyOf(proposed.values())).stream().filter(file -> file.path().startsWith(TESTS)).toList());
        StarterSuites.forTree(hidden, List.of(starter.get())).ifPresent(suite -> proposed.put(
                SuiteToComponentDerivation.GRADING_PATH, new WorkspaceFile(SuiteToComponentDerivation.GRADING_PATH,
                        mapped(hidden, suite))));
        List<ScaffoldDiagnostic> warnings = new ArrayList<>(applied.warnings());
        if (starterOnly(applied, proposed, hidden, addedId)) {
            warnings.add(new ScaffoldDiagnostic(STARTER_ONLY, null, addedId, "The component is scored only by"
                    + " its starter hidden test, which always passes, so it scores for any code until the starter is"
                    + " edited or another suite scores it", true));
        }
        return new RootComponentMove.Applied(List.copyOf(proposed.values()), applied.deletedPaths(),
                applied.diagnostics(), warnings);
    }

    // The starter of the added component, when the evaluation selects it and its folder can take it.
    private static Optional<Starter> starterOf(RootComponentMove.Applied applied, String addedId,
            List<WorkspaceFile> tree, String evaluation) {
        Optional<CompositionDocument> composition = composition(applied.files().get(0).content());
        if (composition.isEmpty() || !selected(evaluation, addedId)) {
            return Optional.empty();
        }
        List<WorkspaceFile> main = tree.stream().filter(file -> !file.path().startsWith(TESTS)).toList();
        List<WorkspaceFile> tests = tree.stream().filter(file -> file.path().startsWith(TESTS)).toList();
        List<Starter> starters = ComponentStarterTests.addedBy(null, composition.get(), main, tests).stream()
                .filter(starter -> addedId.equals(starter.component().id())).toList();
        if (starters.isEmpty()) {
            log.debug("No starter proposed for {}: no runner grades it, or its folder or project rules it out",
                    addedId);
        }
        return starters.stream().findFirst();
    }

    // The grading file with the map entry the folders derive for the added suite.
    private static String mapped(List<WorkspaceFile> hidden, String suite) {
        List<WorkspaceFile> withSuite = withGrading(hidden, suite);
        return SuiteToComponentDerivation.derive(withSuite).orElse(suite);
    }

    // Only the added component is warned about here; the composition verdict covers the others.
    private static boolean starterOnly(RootComponentMove.Applied applied, Map<String, WorkspaceFile> proposed,
            List<WorkspaceFile> hidden, String addedId) {
        Map<String, WorkspaceFile> tests = byPath(hidden);
        tests.putAll(proposed);
        Optional<EvaluationDocument> evaluation = parsedEvaluation(textOf(tests, EvaluationDocument.PATH));
        return composition(applied.files().get(0).content()).map(document -> StarterOnlyComponents.of(document,
                evaluation.orElse(null), textOf(tests, SuiteToComponentDerivation.GRADING_PATH),
                path -> textOf(tests, path))).map(ids -> ids.contains(addedId)).orElse(false);
    }

    private static List<WorkspaceFile> withGrading(List<WorkspaceFile> hidden, String grading) {
        List<WorkspaceFile> files = new ArrayList<>(hidden);
        files.removeIf(file -> SuiteToComponentDerivation.GRADING_PATH.equals(file.path()));
        files.add(new WorkspaceFile(SuiteToComponentDerivation.GRADING_PATH, grading));
        return files;
    }

    private static boolean selected(String evaluation, String addedId) {
        return parsedEvaluation(evaluation).map(EvaluationDocument::selectedComponents)
                .map(ids -> ids.contains(addedId)).orElse(false);
    }

    private static Optional<EvaluationDocument> parsedEvaluation(String text) {
        if (text == null || text.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(CompositionParser.parseEvaluation(text.getBytes(StandardCharsets.UTF_8)).document());
        } catch (InvalidCompositionException unreadable) {
            return Optional.empty();
        }
    }

    private static Optional<CompositionDocument> composition(String text) {
        try {
            return Optional.of(CompositionParser.parsePublic(text.getBytes(StandardCharsets.UTF_8)).document());
        } catch (InvalidCompositionException unreadable) {
            return Optional.empty();
        }
    }

    private static Map<String, WorkspaceFile> byPath(List<WorkspaceFile> files) {
        return files.stream().collect(Collectors.toMap(WorkspaceFile::path, Function.identity(),
                (first, second) -> second, java.util.LinkedHashMap::new));
    }

    private static String textOf(Map<String, WorkspaceFile> files, String path) {
        WorkspaceFile file = files.get(path);
        return file == null ? null : file.content();
    }
}
