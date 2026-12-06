package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AttemptStackLanguage;
import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDocument;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.workspace.application.SaveRefusal;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProblem;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService.Subject;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Mode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

/**
 * Judges the draft that results from applying a proposal with the verdicts the save and the publication use, so a
 * preview never proposes what they would refuse: {@link CompositionValidationService} (structure, capabilities,
 * stacks, evaluation, publication blockers) and, where the deployment enforces it, the
 * {@link GradingContractService} in the same verify mode the save runs. Only the problems the proposal introduces
 * count; those the draft already had are not the proposal's doing and never block it.
 */
@SuppressWarnings("PMD.CommentSize")
final class ScaffoldDraftJudge {

    /** Code of a piece the template would lack. */
    static final String INCOMPLETE_CONTENT = "TEMPLATE_CONTENT_INCOMPLETE";

    /** Descriptor of the grading suites, on the private branch. */
    private static final String GRADING_PATH = "tests/grading.yml";

    /** The stateless composition verdict, null when this deployment wires none. */
    private final CompositionValidationService validation;

    /** The grading contract, null when this deployment wires none. */
    private final GradingContractService grading;

    /** The completeness rule the save applies to a template, null when this deployment wires none. */
    private final Completeness completeness;

    /** The save-time refusals on the request alone, null when this deployment wires none. */
    private final SaveRefusals saveRefusals;

    /** The completeness rule of the save: the pieces a template lacks, from the files of both branches. */
    @FunctionalInterface
    interface Completeness {

        /**
         * Lists the pieces a template lacks.
         * @param challenge the challenge
         * @param main the public files
         * @param tests the private files
         * @return the missing pieces, empty when the content is complete
         */
        List<String> missing(PracticalChallengeEntity challenge, List<WorkspaceFile> main, List<WorkspaceFile> tests);
    }

    /** The refusals the save raises before any write, judged over the files the save would receive. */
    @FunctionalInterface
    interface SaveRefusals {

        /**
         * Lists what the save would refuse for a draft, without saving it.
         * @param challenge the challenge
         * @param files the files the save would write
         * @param deletedPaths the repository paths the save would remove
         * @return the refusals, empty when the save would accept the draft
         */
        List<SaveRefusal> of(PracticalChallengeEntity challenge, List<WorkspaceFile> files,
                List<String> deletedPaths);
    }

    /**
     * Creates the judge.
     * @param validationService the verdict of the composition files, may be null
     * @param gradingContract the grading contract, may be null
     * @param completenessRule the completeness rule of the save, may be null
     */
    ScaffoldDraftJudge(CompositionValidationService validationService, GradingContractService gradingContract,
            Completeness completenessRule) {
        this(validationService, gradingContract, completenessRule, null);
    }

    /**
     * Creates the judge.
     * @param validationService the verdict of the composition files, may be null
     * @param gradingContract the grading contract, may be null
     * @param completenessRule the completeness rule of the save, may be null
     * @param saveRefusalsRule the save-time refusals, may be null
     */
    ScaffoldDraftJudge(CompositionValidationService validationService, GradingContractService gradingContract,
            Completeness completenessRule, SaveRefusals saveRefusalsRule) {
        this.validation = validationService;
        this.grading = gradingContract;
        this.completeness = completenessRule;
        this.saveRefusals = saveRefusalsRule;
    }

    /**
     * A draft: its two composition files and the repository files around them.
     * @param composition the composition text, null when the draft has none
     * @param evaluation the private evaluation text, null when the draft has none
     * @param tree the files of the draft, whose private tests carry the grading descriptor
     * @param save what the save would receive for this draft, null to judge the tree with no deletion
     */
    record Files(String composition, String evaluation, List<WorkspaceFile> tree, SaveView save) {

        /**
         * Creates a draft whose save request is its tree.
         * @param compositionText the composition text, null when the draft has none
         * @param evaluationText the private evaluation text, null when the draft has none
         * @param files the files of the draft
         */
        Files(String compositionText, String evaluationText, List<WorkspaceFile> files) {
            this(compositionText, evaluationText, files, null);
        }
    }

    /**
     * The request the save would receive for a draft.
     * @param files the files the save writes: the draft tree, with the composition it carries
     * @param deleted the repository paths the save removes: the saved ones the draft no longer has
     */
    record SaveView(List<WorkspaceFile> files, List<String> deleted) {
    }

    /**
     * The problems the proposal introduces.
     * @param before the draft as it is
     * @param after the draft with the proposal applied
     * @param challenge the challenge, null when unknown
     * @return the introduced problems, empty when the proposal is as acceptable as the draft was
     */
    List<ScaffoldDiagnostic> introduced(Files before, Files after, PracticalChallengeEntity challenge) {
        List<ScaffoldDiagnostic> found = new ArrayList<>(compositionProblems(before, after));
        if (found.isEmpty()) {
            found.addAll(gradingProblems(before, after, challenge));
        }
        if (found.isEmpty()) {
            found.addAll(incompleteness(before, after, challenge));
        }
        if (found.isEmpty()) {
            found.addAll(saveRefusalProblems(before, after, challenge));
        }
        return found;
    }

    /**
     * What the save would refuse on the request alone, charged only when the draft did not refuse it already. The
     * proposal is asked first: a draft the save accepts costs one call, not two.
     *
     * <p>Refusals are compared by code alone, and the save stops at its first refusal, so each side yields at most
     * one. A draft already refused with a code therefore masks another path the proposal adds with that code, and any
     * refusal the save would only reach after it. That is acceptable: the save is blocked by the first one anyway.
     * @param before the draft as the editor holds it
     * @param after the draft with the proposal applied
     * @param challenge the challenge, null when unknown
     * @return the refusals the proposal introduces, empty when none
     */
    private List<ScaffoldDiagnostic> saveRefusalProblems(Files before, Files after,
            PracticalChallengeEntity challenge) {
        if (saveRefusals == null || challenge == null) {
            return List.of();
        }
        List<SaveRefusal> now = refusalsOf(after, challenge);
        if (now.isEmpty()) {
            return List.of();
        }
        return introducedOf(refusalsOf(before, challenge), now, SaveRefusal::wireCode).stream()
                .map(item -> new ScaffoldDiagnostic(item.wireCode().replaceFirst("^PRACTICAL_", ""), null, null,
                        item.message(), true)).toList();
    }

    private List<SaveRefusal> refusalsOf(Files draft, PracticalChallengeEntity challenge) {
        SaveView view = draft.save() != null ? draft.save() : new SaveView(draft.tree(), List.of());
        return saveRefusals.of(challenge, view.files(), view.deleted());
    }

    /**
     * The files a proposal leaves: the saved ones without the deleted paths and with the proposed files on top.
     * @param saved the files of the saved revision
     * @param deleted the paths the proposal deletes
     * @param proposed the files the proposal adds or replaces
     * @return the resulting files
     */
    static List<WorkspaceFile> resulting(List<WorkspaceFile> saved, List<String> deleted,
            List<WorkspaceFile> proposed) {
        Map<String, WorkspaceFile> tree = new java.util.LinkedHashMap<>();
        saved.stream().filter(file -> file != null && file.path() != null).forEach(file -> tree.put(file.path(), file));
        deleted.forEach(tree::remove);
        proposed.forEach(file -> tree.put(file.path(), file));
        return List.copyOf(tree.values());
    }

    /**
     * The files the editor holds before the proposal: the saved ones where the draft keeps their path, with the
     * content it edited, the paths it added, and its composition text, so the save is judged without reading it.
     * @param saved the files of the saved revision
     * @param draftPaths every path of the draft, null when the draft sends none
     * @param edited the content the editor sent by path
     * @param composition the composition text of the draft, null when it has none
     * @return the draft files
     */
    static List<WorkspaceFile> draftOf(List<WorkspaceFile> saved, java.util.Collection<String> draftPaths,
            Map<String, String> edited, String composition) {
        Map<String, WorkspaceFile> tree = new java.util.LinkedHashMap<>();
        java.util.Set<String> inDraft = draftPaths == null ? null : new java.util.HashSet<>(draftPaths);
        saved.stream().filter(file -> file != null && file.path() != null)
                .filter(file -> inDraft == null || inDraft.contains(file.path()))
                .forEach(file -> tree.put(file.path(), file));
        if (draftPaths != null) {
            draftPaths.stream().filter(path -> path != null && !tree.containsKey(path))
                    .forEach(path -> tree.put(path, new WorkspaceFile(path, "")));
        }
        edited.forEach((path, content) -> tree.put(path, new WorkspaceFile(path, content)));
        if (composition != null) {
            tree.put(CompositionDocument.PATH, new WorkspaceFile(CompositionDocument.PATH, composition));
        }
        return List.copyOf(tree.values());
    }

    /**
     * The request the save would receive for a tree: its files, and as deletions the saved paths it no longer has.
     * @param saved the files of the saved revision
     * @param tree the files the editor holds
     * @return the files and the deletions
     */
    static SaveView saveViewOf(List<WorkspaceFile> saved, List<WorkspaceFile> tree) {
        java.util.Set<String> kept = new java.util.HashSet<>();
        tree.forEach(file -> kept.add(file.path()));
        return new SaveView(tree, saved.stream().filter(file -> file != null && file.path() != null)
                .map(WorkspaceFile::path).filter(path -> !kept.contains(path)).distinct().toList());
    }


    // The pieces the save would report missing in the resulting template; those the draft already lacked do not count.
    private List<ScaffoldDiagnostic> incompleteness(Files before, Files after, PracticalChallengeEntity challenge) {
        if (completeness == null || challenge == null) {
            return List.of();
        }
        return introducedOf(missingOf(before, challenge), missingOf(after, challenge), piece -> piece).stream()
                .map(piece -> new ScaffoldDiagnostic(INCOMPLETE_CONTENT, null, null,
                        "The template would lack " + piece + ", so the save would refuse it", true)).toList();
    }

    private List<String> missingOf(Files draft, PracticalChallengeEntity challenge) {
        List<WorkspaceFile> files = draft.tree().stream().filter(file -> file != null && file.path() != null).toList();
        List<WorkspaceFile> tests = files.stream().filter(file -> file.path().startsWith("tests/")).toList();
        List<WorkspaceFile> main = files.stream().filter(file -> !file.path().startsWith("tests/")).toList();
        return completeness.missing(challenge, main, tests);
    }

    // A problem has the identity the key gives it, never its message, which names paths the proposal may have moved.
    // The draft is charged only for the occurrences of an identity beyond those it already had.
    private static <T> List<T> introducedOf(List<T> before, List<T> after, Function<T, String> key) {
        Map<String, Integer> already = new HashMap<>();
        before.forEach(item -> already.merge(key.apply(item), 1, Integer::sum));
        List<T> found = new ArrayList<>();
        for (T item : after) {
            if (already.merge(key.apply(item), -1, Integer::sum) < 0) {
                found.add(item);
            }
        }
        return found;
    }

    private List<ScaffoldDiagnostic> compositionProblems(Files before, Files after) {
        if (validation == null) {
            return List.of();
        }
        List<CompositionDiagnostic> already = before.composition() == null ? List.of()
                : validation.validate(before.composition(), before.evaluation(),
                        GradingContractService.contentOf(before.tree(), GRADING_PATH)).diagnostics();
        List<CompositionDiagnostic> now = validation.validate(after.composition(), after.evaluation(),
                GradingContractService.contentOf(after.tree(), GRADING_PATH)).diagnostics();
        return introducedOf(already, now, item -> item.code() + "|" + item.componentId()).stream()
                .map(item -> new ScaffoldDiagnostic(item.code(), ComponentScaffoldPlanner.fieldOf(item.code()),
                        item.componentId(), item.message(), true)).toList();
    }

    // The save enforces the contract only when the mode is ON; elsewhere it logs, so a preview must not refuse.
    private List<ScaffoldDiagnostic> gradingProblems(Files before, Files after, PracticalChallengeEntity challenge) {
        if (grading == null || !grading.enforces()) {
            return List.of();
        }
        List<GradingContractProblem> already = gradingVerdict(before, challenge);
        return introducedOf(already, gradingVerdict(after, challenge), item -> item.code() + "|" + item.path())
                .stream().map(item -> new ScaffoldDiagnostic(item.code(), null, null, item.message(), true)).toList();
    }

    private List<GradingContractProblem> gradingVerdict(Files draft, PracticalChallengeEntity challenge) {
        String descriptor = GradingContractService.contentOf(draft.tree(), GRADING_PATH);
        List<WorkspaceFile> hidden = new ArrayList<>(draft.tree().stream().filter(file -> file != null
                && file.path() != null && file.path().startsWith("tests/")
                && !EvaluationDocument.PATH.equals(file.path())).toList());
        if (draft.evaluation() != null) {
            hidden.add(new WorkspaceFile(EvaluationDocument.PATH, draft.evaluation()));
        }
        Subject subject = new Subject(languageOf(challenge), challenge == null ? null : challenge.getStackId(),
                descriptor, descriptor, draft.evaluation(), draft.composition(), derivedMappingOf(hidden));
        return grading.evaluate(subject, Mode.VERIFY).problems();
    }

    private static ProgrammingLanguage languageOf(PracticalChallengeEntity challenge) {
        try {
            return AttemptStackLanguage.ofChallenge(challenge);
        } catch (RuntimeException unknown) {
            return null;
        }
    }

    // Same derivation the save gives the contract; a refusal is raised by the save itself, so here it only abstains.
    private static Map<String, String> derivedMappingOf(List<WorkspaceFile> hidden) {
        try {
            return SuiteToComponentDerivation.mapping(hidden).orElseGet(Map::of);
        } catch (GradingSuiteMappingException refused) {
            return Map.of();
        }
    }

    /**
     * Reads the composition of a proposal's files.
     * @param files the files of the proposal
     * @param path the path to find
     * @param fallback the text when the proposal does not carry the file
     * @return the content of the file in the proposal, else the fallback
     */
    static String textOf(List<WorkspaceFile> files, String path, String fallback) {
        return files.stream().filter(file -> Objects.equals(path, file.path())).map(WorkspaceFile::content)
                .findFirst().orElse(fallback);
    }
}
