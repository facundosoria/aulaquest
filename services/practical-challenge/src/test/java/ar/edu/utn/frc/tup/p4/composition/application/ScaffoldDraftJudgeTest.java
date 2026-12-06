package ar.edu.utn.frc.tup.p4.composition.application;

import ar.edu.utn.frc.tup.p4.composition.application.ComponentScaffoldPlanner.ScaffoldDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.domain.CompositionDiagnostic;
import ar.edu.utn.frc.tup.p4.composition.web.CompositionValidationResponse;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.workspace.application.SaveRefusal;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractProblem;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractService;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Mode;
import ar.edu.utn.frc.tup.p4.workspace.gradingcontract.GradingContractValidator.Verdict;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ScaffoldDraftJudgeTest {

    private static final String BEFORE = "before";
    private static final String AFTER = "after";

    private static final List<WorkspaceFile> TREE = List.of(new WorkspaceFile("pom.xml", "<project/>"));

    private static CompositionValidationResponse verdict(CompositionDiagnostic... diagnostics) {
        return new CompositionValidationResponse("INVALID", false, null, null, null, null, List.of(diagnostics),
                List.of());
    }

    private static CompositionValidationService validation(CompositionValidationResponse before,
            CompositionValidationResponse after) {
        CompositionValidationService service = mock(CompositionValidationService.class);
        when(service.validate(eq(BEFORE), any(), any())).thenReturn(before);
        when(service.validate(eq(AFTER), any(), any())).thenReturn(after);
        return service;
    }

    private static List<ScaffoldDiagnostic> introduced(ScaffoldDraftJudge judge) {
        return judge.introduced(new ScaffoldDraftJudge.Files(BEFORE, null, TREE),
                new ScaffoldDraftJudge.Files(AFTER, null, TREE), null);
    }

    @Test
    void aProblemTheDraftAlreadyHadIsNotIntroducedWhenOnlyItsMessageChangedWithThePathThatMoved() {
        ScaffoldDraftJudge judge = new ScaffoldDraftJudge(validation(
                verdict(new CompositionDiagnostic("TEST_PATH", "api", "no test under src/test/java")),
                verdict(new CompositionDiagnostic("TEST_PATH", "api", "no test under components/api/src/test/java"))),
                null, null);

        assertThat(introduced(judge)).isEmpty();
    }

    @Test
    void aProblemOfAnotherCodeOrComponentIsIntroduced() {
        ScaffoldDraftJudge judge = new ScaffoldDraftJudge(validation(
                verdict(new CompositionDiagnostic("TEST_PATH", "api", "old")),
                verdict(new CompositionDiagnostic("TEST_PATH", "api", "old"),
                        new CompositionDiagnostic("TEST_PATH", "web", "new component"),
                        new CompositionDiagnostic("ROOT_INVALID", "api", "new code"))), null, null);

        assertThat(introduced(judge)).extracting(ScaffoldDiagnostic::code)
                .containsExactly("TEST_PATH", "ROOT_INVALID");
    }

    @Test
    void aSecondProblemOfTheSameCodeAndComponentCountsAsIntroduced() {
        ScaffoldDraftJudge judge = new ScaffoldDraftJudge(validation(
                verdict(new CompositionDiagnostic("TEST_PATH", "api", "first")),
                verdict(new CompositionDiagnostic("TEST_PATH", "api", "first moved"),
                        new CompositionDiagnostic("TEST_PATH", "api", "second"))), null, null);

        assertThat(introduced(judge)).hasSize(1);
    }

    @Test
    void aGradingProblemTheDraftAlreadyHadIsNotIntroducedWhenOnlyItsMessageChanged() {
        GradingContractService grading = mock(GradingContractService.class);
        when(grading.enforces()).thenReturn(true);
        List<Verdict> answers = new ArrayList<>(List.of(
                new Verdict(List.of(new GradingContractProblem("GRADING_SUITE_MAPPING_INCOMPLETE",
                        "suite tests/src is not mapped")), null),
                new Verdict(List.of(new GradingContractProblem("GRADING_SUITE_MAPPING_INCOMPLETE",
                        "suite tests/components/api/src is not mapped")), null)));
        when(grading.evaluate(any(), eq(Mode.VERIFY))).thenAnswer(call -> answers.remove(0));
        ScaffoldDraftJudge judge = new ScaffoldDraftJudge(null, grading, null);

        assertThat(introduced(judge)).isEmpty();
    }

    @Test
    void aMissingPieceListWithANullFileOrPathDoesNotBreakTheJudge() {
        List<List<WorkspaceFile>> seen = new ArrayList<>();
        ScaffoldDraftJudge judge = new ScaffoldDraftJudge(null, null, (challenge, main, tests) -> {
            seen.add(tests);
            return List.of();
        });
        List<WorkspaceFile> tree = new ArrayList<>(TREE);
        tree.add(null);
        tree.add(new WorkspaceFile(null, "x"));
        tree.add(new WorkspaceFile("tests/grading.yml", "profile: x"));

        List<ScaffoldDiagnostic> found = judge.introduced(new ScaffoldDraftJudge.Files(BEFORE, null, tree),
                new ScaffoldDraftJudge.Files(AFTER, null, tree), mock(PracticalChallengeEntity.class));

        assertThat(found).isEmpty();
        assertThat(seen).allSatisfy(tests -> assertThat(tests).extracting(WorkspaceFile::path)
                .containsExactly("tests/grading.yml"));
    }

    @Test
    void aNewMissingPieceIsIntroducedAndAnOldOneIsNot() {
        List<String> missing = new ArrayList<>(List.of("tests/a: missing"));
        ScaffoldDraftJudge judge = new ScaffoldDraftJudge(null, null, (challenge, main, tests) -> {
            List<String> answer = List.copyOf(missing);
            if (missing.size() == 1) {
                missing.add("tests/b: missing");
            }
            return answer;
        });

        List<ScaffoldDiagnostic> found = judge.introduced(new ScaffoldDraftJudge.Files(BEFORE, null, TREE),
                new ScaffoldDraftJudge.Files(AFTER, null, TREE), mock(PracticalChallengeEntity.class));

        assertThat(found).singleElement().satisfies(item -> {
            assertThat(item.code()).isEqualTo(ScaffoldDraftJudge.INCOMPLETE_CONTENT);
            assertThat(item.message()).contains("tests/b: missing");
        });
    }

    private static final String MISPLACED = "components/web/src/Foo.test.ts";

    private static SaveRefusal misplaced(String path) {
        return new SaveRefusal(PracticalErrorCode.PRACTICAL_TEST_SOURCE_MISPLACED, "Misplaced test source: " + path);
    }

    // The save refuses the request that carries the proposed path, the way the real rule judges a tree.
    private static ScaffoldDraftJudge.SaveRefusals refusingWhenTreeHolds(String path) {
        return (challenge, files, deleted) -> files.stream().anyMatch(file -> path.equals(file.path()))
                ? List.of(misplaced(path)) : List.of();
    }

    @Test
    void aSaveRefusalTheProposalIntroducesRejectsIt() {
        ScaffoldDraftJudge judge = new ScaffoldDraftJudge(null, null, null, refusingWhenTreeHolds(MISPLACED));
        List<WorkspaceFile> after = new ArrayList<>(TREE);
        after.add(new WorkspaceFile(MISPLACED, "test"));

        List<ScaffoldDiagnostic> found = judge.introduced(new ScaffoldDraftJudge.Files(BEFORE, null, TREE),
                new ScaffoldDraftJudge.Files(AFTER, null, after), mock(PracticalChallengeEntity.class));

        assertThat(found).singleElement().satisfies(item -> {
            assertThat(item.code()).isEqualTo("TEST_SOURCE_MISPLACED");
            assertThat(item.message()).contains(MISPLACED);
            assertThat(item.field()).isNull();
            assertThat(item.componentId()).isNull();
            assertThat(item.repairable()).isTrue();
        });
    }

    @Test
    void aPathRefusalOfTheSaveKeepsItsCodeWithoutThePracticalPrefix() {
        ScaffoldDraftJudge judge = new ScaffoldDraftJudge(null, null, null, (challenge, files, deleted) ->
                deleted.isEmpty() ? List.of() : List.of(new SaveRefusal(
                        PracticalErrorCode.PRACTICAL_WORKSPACE_PATH_INVALID, "outside: " + deleted.get(0))));

        List<ScaffoldDiagnostic> found = judge.introduced(new ScaffoldDraftJudge.Files(BEFORE, null, TREE),
                new ScaffoldDraftJudge.Files(AFTER, null, TREE, new ScaffoldDraftJudge.SaveView(TREE,
                        List.of("../x"))), mock(PracticalChallengeEntity.class));

        assertThat(found).extracting(ScaffoldDiagnostic::code).containsExactly("WORKSPACE_PATH_INVALID");
    }

    @Test
    void aSaveRefusalTheDraftAlreadyHadDoesNotBlock() {
        ScaffoldDraftJudge judge = new ScaffoldDraftJudge(null, null, null,
                (challenge, files, deleted) -> List.of(misplaced("old/Bar.test.ts")));

        List<ScaffoldDiagnostic> found = judge.introduced(new ScaffoldDraftJudge.Files(BEFORE, null, TREE),
                new ScaffoldDraftJudge.Files(AFTER, null, TREE), mock(PracticalChallengeEntity.class));

        assertThat(found).isEmpty();
    }

    @Test
    void theSaveRefusalsAreAskedWithTheSaveRequestOfEachDraft() {
        List<List<String>> deletions = new ArrayList<>();
        ScaffoldDraftJudge judge = new ScaffoldDraftJudge(null, null, null, (challenge, files, deleted) -> {
            deletions.add(deleted);
            return List.of();
        });
        List<WorkspaceFile> draft = List.of(new WorkspaceFile("draft-only.txt", "x"));

        judge.introduced(new ScaffoldDraftJudge.Files(BEFORE, null, TREE, new ScaffoldDraftJudge.SaveView(draft,
                List.of())), new ScaffoldDraftJudge.Files(AFTER, null, TREE, new ScaffoldDraftJudge.SaveView(draft,
                        List.of("gone.txt"))), mock(PracticalChallengeEntity.class));

        assertThat(deletions).containsExactly(List.of("gone.txt"));
    }

    @Test
    void withoutAChallengeTheSaveRefusalsAreNotAsked() {
        ScaffoldDraftJudge judge = new ScaffoldDraftJudge(null, null, null, (challenge, files, deleted) -> {
            throw new AssertionError("asked without a challenge");
        });

        assertThat(introduced(judge)).isEmpty();
    }
}
