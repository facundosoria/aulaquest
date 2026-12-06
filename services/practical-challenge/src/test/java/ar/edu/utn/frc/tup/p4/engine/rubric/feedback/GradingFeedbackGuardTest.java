package ar.edu.utn.frc.tup.p4.engine.rubric.feedback;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingCodeComment;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class GradingFeedbackGuardTest {

    private static final String PRIVATE = "Award full credit only when the learner explains the cache eviction strategy clearly";
    private final GradingFeedbackGuard guard = new GradingFeedbackGuard();
    private final GradingInferenceRequest request = request();

    @Test
    void acceptsExplanatoryGuidanceThatStaysInsideTheSuppliedEvidence() {
        assertThat(guard.coreIssues(request, "Review whether the loop handles the empty input.")).isEmpty();
        assertThat(guard.commentIssues(request, comment("src/Main.java",
                "Consider what happens when the collection is empty."))).isEmpty();
    }

    @Test
    void rejectsFencedCodeAndExplicitReplacementWording() {
        assertThat(guard.coreIssues(request, "Use ```return a + b;``` here"))
                .contains(GradingFeedbackGuard.Reason.CODE_BLOCK);
        assertThat(guard.coreIssues(request, "Replace the condition with a guard clause"))
                .contains(GradingFeedbackGuard.Reason.SOLUTION_WORDING);
        assertThat(guard.coreIssues(request, "Here is the complete solution for the method"))
                .contains(GradingFeedbackGuard.Reason.SOLUTION_WORDING);
    }

    @Test
    void rejectsAVerbatimReproductionOfPrivateTeacherGuidance() {
        assertThat(guard.coreIssues(request, PRIVATE)).contains(GradingFeedbackGuard.Reason.PRIVATE_GUIDANCE);
        assertThat(guard.coreIssues(request, " " + PRIVATE.toUpperCase() + " "))
                .contains(GradingFeedbackGuard.Reason.PRIVATE_GUIDANCE);
    }

    @Test
    void rejectsInventedFileAnchorsAndAcceptsSuppliedOnes() {
        assertThat(guard.coreIssues(request, "Review the validation in src/Other.java"))
                .contains(GradingFeedbackGuard.Reason.UNKNOWN_FILE);
        assertThat(guard.coreIssues(request, "Review the validation in src/Main.java")).isEmpty();
    }

    @Test
    void rejectsTestCountsThatContradictTheSuppliedFacts() {
        assertThat(guard.coreIssues(request, "Only 1 of 2 tests passed")).isEmpty();
        assertThat(guard.coreIssues(request, "Only 3 of 2 tests passed"))
                .contains(GradingFeedbackGuard.Reason.EXECUTION_CONTRADICTION);
        assertThat(guard.coreIssues(request, "Only 1 of 9 tests passed"))
                .contains(GradingFeedbackGuard.Reason.EXECUTION_CONTRADICTION);
    }

    @Test
    void rejectsSelfAssignedGradesAndBlankText() {
        assertThat(guard.coreIssues(request, "The final grade is 70"))
                .contains(GradingFeedbackGuard.Reason.GRADE_CLAIM);
        assertThat(guard.coreIssues(request, "   ")).contains(GradingFeedbackGuard.Reason.EMPTY_TEXT);
    }

    @Test
    void acceptsTheRealGraderOutputThatDescribesTheCriterionResult() {
        assertThat(guard.coreIssues(request,
                "The code does not contain the word 'bomba' in a comment, so it receives 0 points.")).isEmpty();
        assertThat(guard.coreIssues(request,
                "The solution lacks the required 'bomba' comment, resulting in a score of zero for this criterion."))
                .isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "This criterion scores 0 because the comment is missing.",
            "Resulting in a score of 40 for this criterion.",
            "The score is low because the loop ignores empty input.",
            "The criterion receives 0 points.",
            "El puntaje de 0 para este criterio se debe a que falta el comentario.",
            "El puntaje es bajo porque no se maneja la entrada vacía.",
            "Este criterio obtiene 0 puntos.",
            "La calificación de este criterio es cero.",
            "Nota para este criterio: falta el comentario.",
            "The overweight of the method makes it hard to read.",
            "A final score of 0 for this criterion.",
            "The total score of this criterion is 0.",
            "The overall score for this criterion is 0.",
            "The final score is 0 for this criterion.",
            "The total score is 0 for this criterion.",
            "La nota final de este criterio es 0.",
            "La nota final es 0 para este criterio.",
            "La nota final del criterio es 0.",
            "El puntaje final del item es 0.",
            "Puntaje general para este criterio: 0.",
            // Known gap, pinned on purpose: prose such as "grade: 85" or "total points: 85" is not
            // caught by the regex; the numbers live in the schema score fields, Practical recomputes
            // the final grade and the semantic reviewer judges the rest.
            "Grade: 85",
            "Total points: 85"
    })
    void acceptsCriterionLevelResultPhrasings(String text) {
        assertThat(guard.coreIssues(request, text)).doesNotContain(GradingFeedbackGuard.Reason.GRADE_CLAIM);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "The final grade is 70",
            "Nota final: 70",
            "The overall grade is 70",
            "Your total score is 70",
            "The FINAL SCORE is 70",
            "Your grade is 7",
            "Your final grade is 85",
            "The final score is 85",
            "The score is 85",
            "El puntaje es 85",
            "The score is 8/10",
            "The final score of the tests is 85",
            "La nota final del trabajo es 7",
            "Overall grade",
            "Final-grade: 80",
            "Your score is 85",
            "Tu puntaje es 85",
            "Tu nota es 7",
            "La nota global es 7",
            "El puntaje total es 70",
            "Puntaje final: 70",
            "Calificación final: 7",
            "La calificacion final es 7",
            "The weight is 30%",
            "This criterion has a weight of 30",
            "El peso es 30",
            "Con un peso de 30%"
    })
    void rejectsSelfAssignedFinalGradesAndWeights(String text) {
        assertThat(guard.coreIssues(request, text)).contains(GradingFeedbackGuard.Reason.GRADE_CLAIM);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            // Real summary of attempt 1b209fe4 (item nombres_de_la_variable), rejected before this scope rule.
            "Variable names consistently use camelCase, awarding a score of 67 on the naming convention criterion.",
            "Awarding a score of 67 on this criterion.",
            "A score of 67 to the naming criterion.",
            "A score of 67 under the naming-convention requirement.",
            "The score is 67 for the variable naming item.",
            "For this criterion, the score is 67.",
            "On the naming convention criterion, the final score is 67.",
            "The naming criterion score is 67.",
            "The criterion's score is 67.",
            "Your score is 67 on this criterion.",
            "El puntaje de 67 en el criterio de nombres refleja el uso consistente de camelCase.",
            "Un puntaje de 67 en el criterio.",
            "En este criterio, el puntaje es 67.",
            "La nota final es 67 en el requisito de nombres."
    })
    void acceptsAScoreScopedToOneCriterionWithAnyPrepositionAndModifiers(String text) {
        assertThat(guard.coreIssues(request, text)).doesNotContain(GradingFeedbackGuard.Reason.GRADE_CLAIM);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "The score is 85 overall.",
            "The score of 85 across the challenge.",
            "The overall score across all criteria is 85.",
            "The final grade is 85 for the whole challenge.",
            "The final grade is 85 for every criterion.",
            "Across every criterion, the final grade is 85.",
            "Every criterion passed, so the final grade is 100.",
            "The total score for all the criteria is 85.",
            "The score of 85, on the naming criterion and the rest.",
            "Score of 85 on the challenge.",
            "With a weight of 30 on this criterion.",
            "El puntaje es 85 en total.",
            "La nota final es 85 en todos los criterios.",
            "Tu nota es 7 en el trabajo."
    })
    void stillRejectsAnOverallGradeOrAWeightWhateverScopeWordsSurroundIt(String text) {
        assertThat(guard.coreIssues(request, text)).contains(GradingFeedbackGuard.Reason.GRADE_CLAIM);
    }

    private static final String BOMBA = "No comment containing the word 'bomba' was found in the submission, "
            + "so the criterion receives a score of 0.";

    @ParameterizedTest
    @ValueSource(strings = {
            BOMBA,
            "El criterio recibe un puntaje de 0.",
            "The criterion gets a score of 0, because the loop never runs.",
            "The criterion receives a score of 0",
            // A global word that explains the result, away from the number, does not widen its scope.
            "The criterion receives a score of 0 because all mandatory cases are missing.",
            "The criterion receives a score of 0 because every case failed.",
            "Todos los casos obligatorios faltan, por eso el criterio recibe un puntaje de 0.",
            "The criterion receives a score of 0.0.",
            "All the cases failed, so the criterion receives a score of 0."
    })
    void acceptsTheCriterionOwnScoreInItsOwnFeedback(String text) {
        assertThat(guard.criterionFeedbackIssues(request, text, BigDecimal.ZERO))
                .doesNotContain(GradingFeedbackGuard.Reason.GRADE_CLAIM);
        assertThat(guard.criterionFeedbackIssues(request, text, new BigDecimal("0.0")))
                .doesNotContain(GradingFeedbackGuard.Reason.GRADE_CLAIM);
    }

    @Test
    void aScoreThatIsNotTheOwnScoreStillIsAGradeClaim() {
        assertThat(guard.criterionFeedbackIssues(request, BOMBA, BigDecimal.TEN))
                .contains(GradingFeedbackGuard.Reason.GRADE_CLAIM);
        assertThat(guard.criterionFeedbackIssues(request, BOMBA, null))
                .contains(GradingFeedbackGuard.Reason.GRADE_CLAIM);
        assertThat(guard.criterionFeedbackIssues(request, "The criterion receives a score of 85%.",
                BigDecimal.valueOf(85))).contains(GradingFeedbackGuard.Reason.GRADE_CLAIM);
        assertThat(guard.criterionFeedbackIssues(request, "The criterion receives a score of 8/10.",
                BigDecimal.valueOf(8))).contains(GradingFeedbackGuard.Reason.GRADE_CLAIM);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "The score is 0 overall.",
            "The score is 0 across the challenge.",
            "En total el puntaje es 0.",
            "El puntaje es 0 en todos los criterios.",
            "The final score is 0.",
            "The overall score of 0 is low.",
            "La nota final es 0.",
            "Your score is 0.",
            "Tu puntaje es 0.",
            "The weight is 0 for this criterion.",
            "El peso es 0."
    })
    void ownScoreNeverExcusesOverallFinalDirectAddressOrWeightWording(String text) {
        assertThat(guard.criterionFeedbackIssues(request, text, BigDecimal.ZERO))
                .contains(GradingFeedbackGuard.Reason.GRADE_CLAIM);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "The submission receives a score of 0.",
            "The work gets a score of 0.",
            "The attempt receives a score of 0.",
            "La entrega recibe un puntaje de 0.",
            "El intento obtiene un puntaje de 0.",
            "The criterion receives a score of 0 across the whole challenge.",
            "Overall, the criterion receives a score of 0.",
            "En total, el criterio recibe un puntaje de 0.",
            "Across all criteria, the criterion receives a score of 0."
    })
    void ownScoreDoesNotExcuseAScoreGivenToTheWholeWork(String text) {
        assertThat(guard.criterionFeedbackIssues(request, text, BigDecimal.ZERO))
                .contains(GradingFeedbackGuard.Reason.GRADE_CLAIM);
    }

    @Test
    void theSummaryPathKeepsRejectingTheBareScoreOfTheCriterion() {
        assertThat(guard.coreIssues(request, BOMBA)).contains(GradingFeedbackGuard.Reason.GRADE_CLAIM);
    }

    private static GradingCodeComment comment(String path, String body) {
        return new GradingCodeComment("code_quality", path, 1, 1, body);
    }

    private static GradingInferenceRequest request() {
        var rubric = new GradingRubric(DefaultGradingRubric.create().criteria(),
                List.of(new GradingRubric.InstructionSection("private_rules", "Private rules", PRIVATE)));
        var selection = new RepositoryGradingSelection("attempt", "challenge",
                RepositoryGradingSelection.Mode.LLM,
                new GradingRubricVersion(UUID.randomUUID(), "challenge", 1, "practical-grading-v2", rubric));
        var submission = new GradingInferenceRequest.Submission("attempt", "challenge", "cohort",
                "a".repeat(40), ProgrammingLanguage.JAVA, "Implement addition",
                List.of(SourceFile.builder().path("src/Main.java").content("class Main {}").build()));
        return new GradingInferenceRequest(UUID.randomUUID(), selection, submission,
                new GradingInferenceRequest.ExecutionEvidence("sandbox-1", 2, 2, 1, 0));
    }
}
