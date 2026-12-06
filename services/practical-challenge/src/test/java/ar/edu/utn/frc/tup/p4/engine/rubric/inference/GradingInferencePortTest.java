package ar.edu.utn.frc.tup.p4.engine.rubric.inference;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator.CriterionScore;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GradingInferencePortTest {

    private static final String SHA = "a".repeat(40);
    private static final UUID INFERENCE = UUID.fromString("04de1dfe-60c0-42a3-8128-41dc0acc521a");
    private static final UUID VERSION = UUID.fromString("1868793c-78ca-4f5b-b384-541c453310e4");
    private final GradingInferenceResponseValidator validator = new GradingInferenceResponseValidator();

    @Test
    void testDoubleSuppliesOnlyCriterionScoresAndPracticalComputesTheGrade() {
        var request = request();
        GradingInferencePort fake = input -> new GradingInferencePort.Completed(input.inferenceId(), input.payloadHash(),
                List.of(score("code_quality", "90"), score("functional_correctness", "50")), "Actionable feedback.");

        var result = validator.validate(request, (GradingInferencePort.Completed) fake.infer(request));

        assertThat(result.grade()).isEqualByComparingTo("62.00");
        assertThat(result.rubricVersionId()).isEqualTo(VERSION);
        assertThat(result.criteria()).extracting(value -> value.criterionId())
                .containsExactly("functional_correctness", "code_quality");
    }

    @Test
    void mismatchedInvocationCannotBeAcceptedEvenWhenScoresAreValid() {
        var request = request();
        var output = new GradingInferencePort.Completed(UUID.randomUUID(), request.payloadHash(), validScores(), "Summary.");

        assertThatThrownBy(() -> validator.validate(request, output)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void outputForAnOldPayloadCannotBeAcceptedWithTheSameInvocationIdentity() {
        var original = request();
        var changed = request(INFERENCE, "cohort", "b".repeat(40), "changed", DefaultGradingRubric.create());
        var output = new GradingInferencePort.Completed(INFERENCE, original.payloadHash(), validScores(), "Summary.");

        assertThatThrownBy(() -> validator.validate(changed, output)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void missingAndDuplicateCriteriaAreRejectedAfterIdentityValidation() {
        var request = request();
        for (var scores : List.of(List.of(score("functional_correctness", "50")),
                List.of(score("functional_correctness", "50"), score("functional_correctness", "50")))) {
            var output = new GradingInferencePort.Completed(INFERENCE, request.payloadHash(), scores, "Summary.");
            assertThatThrownBy(() -> validator.validate(request, output)).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "101", "50.5"})
    void fractionalAndOutOfRangeScoresAreNotPublishedOrRoundedIntoValidity(String score) {
        var request = request();
        var output = new GradingInferencePort.Completed(INFERENCE, request.payloadHash(),
                List.of(score("functional_correctness", score), score("code_quality", "50")), "Summary.");

        assertThatThrownBy(() -> validator.validate(request, output)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void absentOutputOrNullIdentityCannotYieldAnArithmeticResult() {
        var request = request();
        assertThatThrownBy(() -> validator.validate(request, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validate(null, completed(request))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validate(request,
                new GradingInferencePort.Completed(null, request.payloadHash(), validScores(), "Summary.")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validate(request,
                new GradingInferencePort.Completed(INFERENCE, null, validScores(), "Summary.")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nullScoresAndBlankSummaryAreRejected() {
        var request = request();
        assertThatThrownBy(() -> validator.validate(request,
                new GradingInferencePort.Completed(INFERENCE, request.payloadHash(), null, "Summary.")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> validator.validate(request,
                new GradingInferencePort.Completed(INFERENCE, request.payloadHash(), validScores(), " ")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void completedOutputIsDefensivelyCopiedAndLogsDoNotEchoModelText() {
        var request = request();
        var scores = new ArrayList<>(validScores());
        var completed = new GradingInferencePort.Completed(INFERENCE, request.payloadHash(), scores, "PRIVATE_MODEL_TEXT");
        scores.clear();

        assertThat(completed.scores()).hasSize(2);
        assertThatThrownBy(() -> completed.scores().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(completed.toString()).doesNotContain("PRIVATE_MODEL_TEXT", "Evidence-based feedback");
    }

    @Test
    void unknownExecutionAndConfirmedNonDispatchRemainDifferentOutcomes() {
        GradingInferencePort unknown = request -> new GradingInferencePort.Unknown();
        GradingInferencePort notDispatched = request -> new GradingInferencePort.NotDispatched();

        assertThat(unknown.infer(request())).isInstanceOf(GradingInferencePort.Unknown.class);
        assertThat(notDispatched.infer(request())).isInstanceOf(GradingInferencePort.NotDispatched.class);
    }

    @Test
    void fingerprintChangesWhenIdentityContextCommitSourceOrPrivateInstructionsChange() {
        var base = request();
        var rubric = DefaultGradingRubric.create();
        var changedInstructions = new GradingRubric(rubric.criteria(), List.of(
                new GradingRubric.InstructionSection("private", "Private", "Changed private instruction")));
        var variants = List.of(
                request(UUID.randomUUID(), "cohort", SHA, "source", rubric),
                request(INFERENCE, "another-cohort", SHA, "source", rubric),
                request(INFERENCE, "cohort", "b".repeat(40), "source", rubric),
                request(INFERENCE, "cohort", SHA, "changed-source", rubric),
                request(INFERENCE, "cohort", SHA, "source", changedInstructions));

        assertThat(variants).allSatisfy(value -> assertThat(value.payloadHash()).isNotEqualTo(base.payloadHash()));
        assertThat(variants.stream().map(GradingInferenceRequest::payloadHash)).doesNotHaveDuplicates();
    }

    @Test
    void fingerprintChangesWhenExecutionIdentityOrAggregateFactsChange() {
        var base = request();
        for (var evidence : List.of(new GradingInferenceRequest.ExecutionEvidence("other-run", 2, 2, 1, 0),
                new GradingInferenceRequest.ExecutionEvidence("execution", 3, 2, 1, 0),
                new GradingInferenceRequest.ExecutionEvidence("execution", 2, 1, 1, 0),
                new GradingInferenceRequest.ExecutionEvidence("execution", 2, 2, 0, 0),
                new GradingInferenceRequest.ExecutionEvidence("execution", 2, 2, 1, 1))) {
            var changed = new GradingInferenceRequest(INFERENCE, base.selection(), base.submission(), evidence);
            assertThat(changed.payloadHash()).isNotEqualTo(base.payloadHash());
        }
    }

    @Test
    void equivalentDecimalWeightsHaveTheSameFingerprint() {
        var base = DefaultGradingRubric.create();
        var criteria = base.criteria().stream().map(value -> new GradingRubric.Criterion(value.id(), value.label(),
                value.description(), value.weight().setScale(4))).toList();

        assertThat(request(INFERENCE, "cohort", SHA, "source", new GradingRubric(criteria, base.instructionSections())).payloadHash())
                .isEqualTo(request().payloadHash());
    }

    @Test
    void fingerprintIsDeterministicAcrossConcurrentReaders() {
        var request = request();
        assertThat(IntStream.range(0, 40).parallel().mapToObj(index -> request.payloadHash()).toList())
                .containsOnly(request.payloadHash());
    }

    @Test
    void malformedUnicodeCannotSilentlyCollideWithAReplacementCharacter() {
        var invalid = request(INFERENCE, "cohort", SHA, "\uD800", DefaultGradingRubric.create());

        assertThatThrownBy(invalid::payloadHash).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Inference input must contain well-formed Unicode text");
        assertThat(request(INFERENCE, "cohort", SHA, "?", DefaultGradingRubric.create()).payloadHash()).hasSize(64);
    }

    @Test
    void lengthPrefixesPreventAmbiguousFieldConcatenation() {
        var base = request();
        var firstSubmission = new GradingInferenceRequest.Submission("attempt", "challenge", "cohort", SHA,
                ProgrammingLanguage.JAVA, "a", List.of(SourceFile.builder().path("bc").content("d").build()));
        var secondSubmission = new GradingInferenceRequest.Submission("attempt", "challenge", "cohort", SHA,
                ProgrammingLanguage.JAVA, "ab", List.of(SourceFile.builder().path("c").content("d").build()));

        assertThat(new GradingInferenceRequest(INFERENCE, base.selection(), firstSubmission, base.execution()).payloadHash())
                .isNotEqualTo(new GradingInferenceRequest(INFERENCE, base.selection(), secondSubmission, base.execution()).payloadHash());
    }

    @Test
    void versionedEncodingMatchesAnIndependentlyCalculatedGoldenVector() {
        var base = request();
        var rubric = new GradingRubric(List.of(new GradingRubric.Criterion("behavior", "Behavior", "Meet requirements.",
                new BigDecimal("100"))), List.of());
        var selection = new RepositoryGradingSelection("attempt", "challenge", RepositoryGradingSelection.Mode.LLM,
                new GradingRubricVersion(VERSION, "challenge", 1, "template-1", rubric));
        var input = new GradingInferenceRequest(INFERENCE, selection, base.submission(), base.execution());

        assertThat(input.payloadHash()).isEqualTo("cc33d964dd9baaef28190c7c87676580ec214109bbbea86e3484278a830bcc0d");
    }

    @Test
    void fingerprintIncludesRubricIdentityNumberPromptLanguageStatementAndPaths() {
        var base = request();
        var version = base.selection().rubric();
        for (var changedVersion : List.of(
                new GradingRubricVersion(UUID.randomUUID(), "challenge", 1, version.promptTemplateVersion(), version.rubric()),
                new GradingRubricVersion(VERSION, "challenge", 2, version.promptTemplateVersion(), version.rubric()),
                new GradingRubricVersion(VERSION, "challenge", 1, "next-template", version.rubric()))) {
            var changed = new RepositoryGradingSelection("attempt", "challenge", RepositoryGradingSelection.Mode.LLM, changedVersion);
            assertThat(new GradingInferenceRequest(INFERENCE, changed, base.submission(), base.execution()).payloadHash())
                    .isNotEqualTo(base.payloadHash());
        }
        for (var changedSubmission : List.of(
                new GradingInferenceRequest.Submission("attempt", "challenge", "cohort", SHA,
                        ProgrammingLanguage.JAVASCRIPT, "statement", base.submission().files()),
                new GradingInferenceRequest.Submission("attempt", "challenge", "cohort", SHA,
                        ProgrammingLanguage.JAVA, "changed requirements", base.submission().files()),
                new GradingInferenceRequest.Submission("attempt", "challenge", "cohort", SHA,
                        ProgrammingLanguage.JAVA, "statement", List.of(SourceFile.builder().path("Other.java").content("source").build())))) {
            assertThat(new GradingInferenceRequest(INFERENCE, base.selection(), changedSubmission, base.execution()).payloadHash())
                    .isNotEqualTo(base.payloadHash());
        }
    }

    @Test
    void theSubmissionAcceptsTheEmptyStatementOfAStatementlessChallenge() {
        var submission = new GradingInferenceRequest.Submission("attempt", "challenge", "cohort", SHA,
                ProgrammingLanguage.JAVA, "", List.of(SourceFile.builder().path("Main.java").content("source").build()));

        assertThat(submission.statement()).isEmpty();
    }

    @Test
    void aWhitespaceOnlyStatementIsRetainedVerbatimInsteadOfRewritten() {
        var submission = new GradingInferenceRequest.Submission("attempt", "challenge", "cohort", SHA,
                ProgrammingLanguage.JAVA, "   ", List.of(SourceFile.builder().path("Main.java").content("source").build()));

        assertThat(submission.statement()).isEqualTo("   ");
    }

    @Test
    void aMissingStatementIsStillMissingProvenance() {
        var files = List.of(SourceFile.builder().path("Main.java").content("source").build());

        assertThatThrownBy(() -> new GradingInferenceRequest.Submission("attempt", "challenge", "cohort", SHA,
                ProgrammingLanguage.JAVA, null, files))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("requirements");
    }

    private static GradingInferenceRequest request() {
        return request(INFERENCE, "cohort", SHA, "source", DefaultGradingRubric.create());
    }

    private static GradingInferenceRequest request(UUID id, String cohort, String sha, String source, GradingRubric rubric) {
        var version = new GradingRubricVersion(VERSION, "challenge", 1, DefaultGradingRubric.PROMPT_TEMPLATE_VERSION, rubric);
        var selection = new RepositoryGradingSelection("attempt", "challenge", RepositoryGradingSelection.Mode.LLM, version);
        var submission = new GradingInferenceRequest.Submission("attempt", "challenge", cohort, sha,
                ProgrammingLanguage.JAVA, "statement", List.of(SourceFile.builder().path("Main.java").content(source).build()));
        return new GradingInferenceRequest(id, selection, submission, new GradingInferenceRequest.ExecutionEvidence("execution", 2, 2, 1, 0));
    }

    private static GradingInferencePort.Completed completed(GradingInferenceRequest request) {
        return new GradingInferencePort.Completed(request.inferenceId(), request.payloadHash(), validScores(), "Summary.");
    }

    private static List<CriterionScore> validScores() {
        return List.of(score("functional_correctness", "50"), score("code_quality", "90"));
    }

    private static CriterionScore score(String criterionId, String value) {
        return new CriterionScore(criterionId, new BigDecimal(value), "Evidence-based feedback.");
    }
}
