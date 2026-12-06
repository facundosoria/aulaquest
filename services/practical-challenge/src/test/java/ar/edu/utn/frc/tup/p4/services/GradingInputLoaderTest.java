package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingExecutionEvidenceReader;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceSourcePolicy;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInputTooLargeException;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.ShippedGradingInput;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingSourceReader;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GradingInputLoaderTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String CHALLENGE = "challenge-1";
    private static final String SHA = "a".repeat(40);

    private AttemptJpaRepository attempts;
    private LlmGradingVersionService versions;
    private GradingSourceReader sources;
    private GradingExecutionEvidenceReader evidence;
    private EngineCorrectionJpaRepository corrections;
    private GradingInputLoader loader;
    private PracticalChallengeEntity challenge;
    private GradingRubricVersion rubric;

    @BeforeEach
    void setUp() {
        attempts = mock(AttemptJpaRepository.class);
        versions = mock(LlmGradingVersionService.class);
        sources = mock(GradingSourceReader.class);
        evidence = mock(GradingExecutionEvidenceReader.class);
        corrections = mock(EngineCorrectionJpaRepository.class);
        loader = new GradingInputLoader(attempts, versions, provider(sources), provider(evidence), corrections,
                ShippedGradingInput.policy());
        challenge = PracticalChallengeEntity.builder().id(CHALLENGE).build();
        rubric = new GradingRubricVersion(UUID.randomUUID(), CHALLENGE, 1,
                DefaultGradingRubric.PROMPT_TEMPLATE_VERSION, DefaultGradingRubric.create());
        when(versions.forAttempt(ATTEMPT)).thenReturn(Optional.of(rubric));
        when(sources.read(ATTEMPT, SHA)).thenReturn(List.of(SourceFile.builder()
                .path("src/Main.java").content("class Main {}").build()));
        when(evidence.read(ATTEMPT)).thenReturn(
                new GradingInferenceRequest.ExecutionEvidence("sandbox-1", 2, 2, 1, 0));
    }

    @Test
    void buildsTheInputFromFrozenProvenanceInsteadOfCurrentAuthoring() {
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(GradingEvaluator.LLM, true)));

        var request = loader.load(ATTEMPT, UUID.randomUUID());

        assertThat(request.selection().mode()).isEqualTo(RepositoryGradingSelection.Mode.LLM);
        assertThat(request.selection().rubric()).isEqualTo(rubric);
        assertThat(request.submission().submittedSha()).isEqualTo(SHA);
        assertThat(request.submission().statement()).isEqualTo("Frozen requirement");
        assertThat(request.submission().language()).isEqualTo(ProgrammingLanguage.JAVA);
        assertThat(request.submission().files()).hasSize(1);
        assertThat(request.execution().sandboxExecutionId()).isEqualTo("sandbox-1");
    }

    @Test
    void aStatementlessAttemptIsBuiltWithTheEmptyFrozenStatement() {
        when(attempts.findByIdWithChallenge(ATTEMPT))
                .thenReturn(Optional.of(attempt(GradingEvaluator.LLM, "", "JAVA")));

        var request = loader.load(ATTEMPT, UUID.randomUUID());

        assertThat(request.submission().statement()).isEmpty();
        assertThat(request.payloadHash()).matches("[a-f0-9]{64}");
    }

    @Test
    void aPlanItemAlsoBuildsTheInputOfAStatementlessAttempt() {
        when(attempts.findByIdWithChallenge(ATTEMPT))
                .thenReturn(Optional.of(attempt(GradingEvaluator.LLM, "", "JAVA")));

        var request = loader.loadForItem(ATTEMPT, UUID.randomUUID(), rubric);

        assertThat(request.submission().statement()).isEmpty();
        assertThat(request.selection().rubric()).isEqualTo(rubric);
    }

    @Test
    void aWhitespaceOnlyFrozenStatementIsKeptVerbatim() {
        when(attempts.findByIdWithChallenge(ATTEMPT))
                .thenReturn(Optional.of(attempt(GradingEvaluator.LLM, "   ", "JAVA")));

        var request = loader.load(ATTEMPT, UUID.randomUUID());

        assertThat(request.submission().statement()).isEqualTo("   ");
    }

    @Test
    void aMissingFrozenStatementStillFailsClosedAsMissingProvenance() {
        when(attempts.findByIdWithChallenge(ATTEMPT))
                .thenReturn(Optional.of(attempt(GradingEvaluator.LLM, null, "JAVA")));

        assertThatThrownBy(() -> loader.load(ATTEMPT, UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("frozen requirements");
    }

    @Test
    void refactoringInputCarriesTheDeterministicEvidence() {
        when(attempts.findByIdWithChallenge(ATTEMPT))
                .thenReturn(Optional.of(attempt(GradingEvaluator.LLM, true, "java-refactoring-v1")));
        when(corrections.findFirstByAttemptIdAndEvidenceOnlyTrueOrderByCreationDatetimeDesc(ATTEMPT))
                .thenReturn(Optional.of(EngineCorrectionEntity.builder()
                        .id(UUID.randomUUID())
                        .evidenceOnly(true)
                        .refactoringEvidence("{\"behavior\":{\"preserved\":true}}")
                        .build()));

        var request = loader.load(ATTEMPT, UUID.randomUUID());

        assertThat(request.refactoringEvidence()).isEqualTo("{\"behavior\":{\"preserved\":true}}");
    }

    @Test
    void refactoringWithoutEvidenceFailsClosed() {
        when(attempts.findByIdWithChallenge(ATTEMPT))
                .thenReturn(Optional.of(attempt(GradingEvaluator.LLM, true, "java-refactoring-v1")));

        assertThatThrownBy(() -> loader.load(ATTEMPT, UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anInternalAttemptIsNeverSentToInference() {
        when(attempts.findByIdWithChallenge(ATTEMPT))
                .thenReturn(Optional.of(attempt(GradingEvaluator.INTERNAL, true)));

        assertThatThrownBy(() -> loader.load(ATTEMPT, UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aLegacyAttemptWithoutFrozenRequirementsFailsClosedInsteadOfUsingCurrentText() {
        when(attempts.findByIdWithChallenge(ATTEMPT))
                .thenReturn(Optional.of(attempt(GradingEvaluator.LLM, false)));

        assertThatThrownBy(() -> loader.load(ATTEMPT, UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anOversizedFileIsBoundedToTheInferenceBudgetInsteadOfBeingSentWhole() {
        var big = "x".repeat(600 * 1024);
        when(sources.read(ATTEMPT, SHA)).thenReturn(List.of(SourceFile.builder()
                .path("src/Main.java").content(big).build()));
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(GradingEvaluator.LLM, true)));

        var request = loader.load(ATTEMPT, UUID.randomUUID());

        assertThat(request.submission().files()).hasSize(1);
        assertThat(request.submission().files().getFirst().getContent())
                .hasSize(ShippedGradingInput.properties().maxFileChars())
                .endsWith(GradingInferenceSourcePolicy.TRUNCATED_MARKER);
    }

    @Test
    void dependencyLockfilesNeverReachTheInference() {
        when(sources.read(ATTEMPT, SHA)).thenReturn(List.of(
                SourceFile.builder().path("frontend/package-lock.json").content("{}".repeat(5_000)).build(),
                SourceFile.builder().path("src/Main.java").content("class Main {}").build()));
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(GradingEvaluator.LLM, true)));

        var request = loader.load(ATTEMPT, UUID.randomUUID());

        assertThat(request.submission().files()).extracting(SourceFile::getPath).containsExactly("src/Main.java");
    }

    @Test
    void aPromptAboveTheDocumentedMaximumIsRefusedInsteadOfBeingSentOrShortened() {
        int max = ShippedGradingInput.properties().maxPromptChars();
        int fileChars = ShippedGradingInput.properties().maxFileChars() / 2;
        var many = java.util.stream.IntStream.range(0, max / fileChars + 1)
                .mapToObj(index -> SourceFile.builder().path("src/File" + index + ".java")
                        .content("y".repeat(fileChars)).build())
                .toList();
        when(sources.read(ATTEMPT, SHA)).thenReturn(many);
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(GradingEvaluator.LLM, true)));

        assertThatThrownBy(() -> loader.load(ATTEMPT, UUID.randomUUID()))
                .isInstanceOf(GradingInputTooLargeException.class)
                .satisfies(failure -> assertThat(((GradingInputTooLargeException) failure).getPromptChars())
                        .isGreaterThan(max));
    }

    @Test
    void aFileThatRepeatsTheFrozenStatementIsNotSentTwice() {
        when(sources.read(ATTEMPT, SHA)).thenReturn(List.of(
                SourceFile.builder().path("README.md").content("Frozen requirement\n").build(),
                SourceFile.builder().path("src/Main.java").content("class Main {}").build()));
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(GradingEvaluator.LLM, true)));

        var request = loader.load(ATTEMPT, UUID.randomUUID());

        assertThat(request.submission().files()).extracting(SourceFile::getPath).containsExactly("src/Main.java");
    }

    @Test
    void aDeliveryWithNothingGradableStillFailsClosed() {
        when(sources.read(ATTEMPT, SHA)).thenReturn(List.of(SourceFile.builder()
                .path("package-lock.json").content("{}").build()));
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(GradingEvaluator.LLM, true)));

        assertThatThrownBy(() -> loader.load(ATTEMPT, UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void absentReadersNeverProduceZeroExecutionFacts() {
        var withoutReaders = new GradingInputLoader(attempts, versions, provider(null), provider(null), corrections,
                ShippedGradingInput.policy());
        when(attempts.findByIdWithChallenge(ATTEMPT)).thenReturn(Optional.of(attempt(GradingEvaluator.LLM, true)));

        assertThatThrownBy(() -> withoutReaders.load(ATTEMPT, UUID.randomUUID()))
                .isInstanceOf(IllegalStateException.class);
    }

    private AttemptEntity attempt(GradingEvaluator evaluator, boolean frozenRequirements) {
        return attempt(evaluator, frozenRequirements, null);
    }

    private AttemptEntity attempt(GradingEvaluator evaluator, String statement, String language) {
        return AttemptEntity.builder().id(ATTEMPT).practicalChallenge(challenge)
                .creationDatetime(Instant.now()).courseCohortId("cohort-1")
                .submittedSha(SHA).submissionDatetime(Instant.now())
                .gradingEvaluator(evaluator)
                .frozenStatement(statement).frozenLanguage(language)
                .build();
    }

    private AttemptEntity attempt(GradingEvaluator evaluator, boolean frozenRequirements, String challengeType) {
        PracticalChallengeEntity owner = challengeType == null ? challenge
                : PracticalChallengeEntity.builder().id(CHALLENGE)
                        .challengeType(ChallengeTypeEntity.builder().id(challengeType).build())
                        .build();
        var builder = AttemptEntity.builder().id(ATTEMPT).practicalChallenge(owner)
                .creationDatetime(Instant.now()).courseCohortId("cohort-1")
                .submittedSha(SHA).submissionDatetime(Instant.now())
                .gradingEvaluator(evaluator);
        if (frozenRequirements) {
            builder.frozenStatement("Frozen requirement").frozenLanguage("JAVA");
        }
        return builder.build();
    }

    @SuppressWarnings("unchecked")
    private static <T> ObjectProvider<T> provider(T value) {
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
