package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.assistant.application.AssistancePolicy;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorChallengeContext;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorChallengeContext.CodeFile;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TutorChallengeContextBuilderTest {

    private static final UUID PROFILE = UUID.randomUUID();
    private static final String REFERENCE = "public int sum(int a, int b) { return a + b; }";

    private final EvaluationProfileJpaRepository profiles = mock(EvaluationProfileJpaRepository.class);
    private final AssistancePolicy policy = mock(AssistancePolicy.class);
    private final TutorChallengeContextBuilder builder = new TutorChallengeContextBuilder(profiles, policy);

    private AttemptEntity attempt(String statement, boolean withProfile) {
        PracticalChallengeEntity challenge = mock(PracticalChallengeEntity.class);
        when(challenge.getStatement()).thenReturn(statement);
        when(challenge.getEvaluationProfileId()).thenReturn(withProfile ? PROFILE : null);
        AttemptEntity attempt = mock(AttemptEntity.class);
        when(attempt.getPracticalChallenge()).thenReturn(challenge);
        EvaluationProfileEntity profile = mock(EvaluationProfileEntity.class);
        when(profile.getLanguage()).thenReturn(ProgrammingLanguage.JAVA);
        when(profiles.findById(PROFILE)).thenReturn(Optional.of(profile));
        when(policy.safePath(any())).thenAnswer(call -> !call.getArgument(0, String.class).contains(".."));
        return attempt;
    }

    @Test
    void carriesTheStatementAndTheLanguageOfTheChallenge() {
        var context = builder.build(attempt("Implement sum(int a, int b).", true), null, null);

        assertThat(context.statement()).isEqualTo("Implement sum(int a, int b).");
        assertThat(context.language()).isEqualTo("Java");
        assertThat(context.files()).isEmpty();
    }

    @Test
    void keepsTheSafeCodeAndDropsUnsafePathsBlanksAndExtraFiles() {
        List<CodeFile> attached = List.of(new CodeFile("src/Calc.java", "int sum(int a, int b) { return 0; }"),
                new CodeFile("../secret.txt", "x"), new CodeFile("src/Empty.java", "  "),
                new CodeFile("a", "1"), new CodeFile("b", "2"), new CodeFile("c", "3"), new CodeFile("d", "4"));

        var context = builder.build(attempt("s", true), attached, null);

        assertThat(context.files()).extracting(CodeFile::path).containsExactly("src/Calc.java", "a", "b", "c");
    }

    @Test
    void redactsSecretsAndAnyCopyOfTheReferenceSolutionFromTheCode() {
        var code = new CodeFile("src/Calc.java", "String api_key = \"abcdef123456\";\n" + REFERENCE);

        var context = builder.build(attempt("s", true), List.of(code), REFERENCE);

        assertThat(context.files().get(0).content()).doesNotContain("abcdef123456").doesNotContain("return a + b");
    }

    @Test
    void capsTheStatementAndEachFile() {
        var big = "x".repeat(50_000);

        var context = builder.build(attempt(big, true), List.of(new CodeFile("A.java", big)), null);

        assertThat(context.statement()).hasSize(TutorChallengeContext.MAX_STATEMENT_CHARS);
        assertThat(context.files().get(0).content()).hasSize(TutorChallengeContext.MAX_FILE_CHARS);
    }

    @Test
    void returnsNullWhenThereIsNothingToTell() {
        assertThat(builder.build(attempt(null, false), null, null)).isNull();
    }
}
