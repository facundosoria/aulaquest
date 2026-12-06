package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CorrectnessFeedbackDetailTest {

    private static DimensionEvidence evidence(Integer passed, Integer total, List<String> failed, List<String> hidden,
            Boolean hideCounts) {
        return new DimensionEvidence(null, null, passed, total, failed, null, null, null, hidden, hideCounts, null, null, null, null, null);
    }

    @Test
    void sayHowManyTestsPassedAndWhichVisibleOnesFailed() {
        String detail = CorrectnessFeedbackDetail.of(evidence(3, 5, List.of("sumsTwoNumbers", "handlesEmpty"), null,
                null));

        assertThat(detail).isEqualTo(" Pasaste 3 de 5 tests. Tests que fallaron: sumsTwoNumbers, handlesEmpty.");
    }

    @Test
    void aHiddenTestIsNeverNamedBecauseTheStudentViewAlreadyDroppedIt() {
        DimensionEvidence stored = evidence(2, 4, List.of("visibleCase", "secretCase"), List.of("secretCase"), null);

        String detail = CorrectnessFeedbackDetail.of(stored.forStudent(DimensionType.CORRECTNESS));

        assertThat(detail).contains("visibleCase").doesNotContain("secretCase");
    }

    @Test
    void aSuiteThatAskedForTheScoreAloneHidesTheCountsToo() {
        DimensionEvidence stored = evidence(1, 4, List.of("secretCase"), List.of("secretCase"), true);

        assertThat(CorrectnessFeedbackDetail.of(stored.forStudent(DimensionType.CORRECTNESS))).isEmpty();
    }

    @Test
    void namesAreBoundedInNumberAndLengthAndLoseControlCharacters() {
        String longName = "x".repeat(CorrectnessFeedbackDetail.MAX_NAME_LENGTH + 20);
        List<String> many = List.of("a", "b", "c", "d", "e", "f", "g");

        String detail = CorrectnessFeedbackDetail.of(evidence(0, 7, many, null, null));
        String truncated = CorrectnessFeedbackDetail.of(evidence(0, 1, List.of(longName + "\nsecond line"), null,
                null));

        assertThat(detail).contains("a, b, c, d, e").contains("y 2 más.").doesNotContain("f,");
        assertThat(truncated).doesNotContain("\n")
                .contains("x".repeat(CorrectnessFeedbackDetail.MAX_NAME_LENGTH - 3) + "...")
                .doesNotContain("x".repeat(CorrectnessFeedbackDetail.MAX_NAME_LENGTH - 2));
    }

    @Test
    void noEvidenceOrNothingReadableLeavesTheFeedbackUnchanged() {
        assertThat(CorrectnessFeedbackDetail.of(null)).isEmpty();
        assertThat(CorrectnessFeedbackDetail.of(evidence(null, null, List.of(), null, null))).isEmpty();
        assertThat(CorrectnessFeedbackDetail.of(evidence(0, 0, null, null, null))).isEmpty();
    }
}
