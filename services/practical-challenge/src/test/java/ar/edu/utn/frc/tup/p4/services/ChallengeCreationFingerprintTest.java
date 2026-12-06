package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.FrontendKind;
import ar.edu.utn.frc.tup.p4.dtos.PracticalChallengeRequest;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.Difficulty;
import ar.edu.utn.frc.tup.p4.enums.ExecutionFunction;
import ar.edu.utn.frc.tup.p4.enums.PersistenceKind;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/** The idempotency fingerprint of a challenge creation: stable for equal content, sensitive to every field. */
class ChallengeCreationFingerprintTest {

    @Test
    void isAStableLowerCaseSha256HexDigest() {
        String first = ChallengeCreationFingerprint.of(full());

        assertThat(first).matches("[0-9a-f]{64}").isEqualTo(ChallengeCreationFingerprint.of(full()));
    }

    @Test
    void changesWhenAnyOneFieldChanges() {
        String base = ChallengeCreationFingerprint.of(full());
        List<Consumer<PracticalChallengeRequest>> edits = List.of(
                request -> request.setTitle("Other title"),
                request -> request.setStatement("Other statement"),
                request -> request.setDifficulty(Difficulty.MEDIUM),
                request -> request.setType(ChallengeType.BUG_FIXING),
                request -> request.setLanguage(ProgrammingLanguage.TYPESCRIPT),
                request -> request.setFrontendKind(FrontendKind.STATIC),
                request -> request.setCourseId("course-2"),
                request -> request.setCourseCohortId("cohort-2"),
                request -> request.setCompositionVersion(3),
                request -> request.setExecutionFunction(ExecutionFunction.FRONTEND),
                request -> request.setTechnologies(List.of("java", "angular")),
                request -> request.setPersistenceKind(null),
                request -> request.setStackId("stack-2"));

        for (int index = 0; index < edits.size(); index++) {
            PracticalChallengeRequest changed = full();
            edits.get(index).accept(changed);
            assertThat(ChallengeCreationFingerprint.of(changed)).as("field #" + index).isNotEqualTo(base);
        }
    }

    @Test
    void ignoresSurroundingWhitespaceAndWindowsLineEndingsInTextFields() {
        PracticalChallengeRequest tidy = full();
        PracticalChallengeRequest messy = full();
        messy.setTitle("  Title \r\n");
        messy.setStatement("Line one\r\nline two  ");
        tidy.setStatement("Line one\nline two");

        assertThat(ChallengeCreationFingerprint.of(messy)).isEqualTo(ChallengeCreationFingerprint.of(tidy));
    }

    @Test
    void treatsABlankTextLikeAMissingOne() {
        PracticalChallengeRequest blank = full();
        PracticalChallengeRequest missing = full();
        blank.setCourseId("   ");
        missing.setCourseId(null);

        assertThat(ChallengeCreationFingerprint.of(blank)).isEqualTo(ChallengeCreationFingerprint.of(missing));
        assertThat(ChallengeCreationFingerprint.of(blank)).isNotEqualTo(ChallengeCreationFingerprint.of(full()));
    }

    @Test
    void sortsAndCleansTheTechnologiesButKeepsAMissingListApartFromAnEmptyOne() {
        PracticalChallengeRequest ordered = full();
        PracticalChallengeRequest shuffled = full();
        ordered.setTechnologies(List.of("angular", "java"));
        shuffled.setTechnologies(Arrays.asList(" java ", null, "angular"));

        assertThat(ChallengeCreationFingerprint.of(shuffled)).isEqualTo(ChallengeCreationFingerprint.of(ordered));

        PracticalChallengeRequest none = full();
        none.setTechnologies(null);
        PracticalChallengeRequest empty = full();
        empty.setTechnologies(List.of());
        assertThat(ChallengeCreationFingerprint.of(none)).isNotEqualTo(ChallengeCreationFingerprint.of(empty));
    }

    @Test
    void keepsTwoAdjacentFieldsApartEvenWhenTheirTextsWouldConcatenateEqually() {
        PracticalChallengeRequest first = full();
        PracticalChallengeRequest second = full();
        first.setTitle("ab");
        first.setStatement("c");
        second.setTitle("a");
        second.setStatement("bc");

        assertThat(ChallengeCreationFingerprint.of(first)).isNotEqualTo(ChallengeCreationFingerprint.of(second));
    }

    @Test
    void tellsAMissingFieldFromAnEmptyOneInTheEnums() {
        PracticalChallengeRequest withValue = full();
        PracticalChallengeRequest without = full();
        without.setDifficulty(null);

        assertThat(ChallengeCreationFingerprint.of(withValue)).isNotEqualTo(ChallengeCreationFingerprint.of(without));
    }

    @Test
    void carriesChallengeDataWhenTheTitleTheStatementOrTheDifficultyIsPresent() {
        assertThat(ChallengeCreationFingerprint.carriesChallengeData(
                PracticalChallengeRequest.builder().title("t").build())).isTrue();
        assertThat(ChallengeCreationFingerprint.carriesChallengeData(
                PracticalChallengeRequest.builder().statement("s").build())).isTrue();
        assertThat(ChallengeCreationFingerprint.carriesChallengeData(
                PracticalChallengeRequest.builder().difficulty(Difficulty.BASIC).build())).isTrue();
        assertThat(ChallengeCreationFingerprint.carriesChallengeData(
                PracticalChallengeRequest.builder().courseId("c").stackId("s").build())).isFalse();
        assertThat(ChallengeCreationFingerprint.carriesChallengeData(new PracticalChallengeRequest())).isFalse();
    }

    private static PracticalChallengeRequest full() {
        return PracticalChallengeRequest.builder()
                .title("Title")
                .statement("Statement")
                .difficulty(Difficulty.BASIC)
                .type(ChallengeType.ALGORITHMS_WITH_AUTOMATIC_TESTS)
                .language(ProgrammingLanguage.JAVA)
                .frontendKind(FrontendKind.NONE)
                .courseId("course-1")
                .courseCohortId("cohort-1")
                .compositionVersion(2)
                .executionFunction(ExecutionFunction.BACKEND)
                .technologies(List.of("java"))
                .persistenceKind(PersistenceKind.H2)
                .stackId("stack-1")
                .build();
    }
}
