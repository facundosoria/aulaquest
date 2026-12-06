package ar.edu.utn.frc.tup.p4.entities;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class EngineCorrectionRefactoringEvidenceTest {

    @Test
    void storesThePinnedBaselineAndEvidence() {
        UUID baseline = UUID.randomUUID();
        EngineCorrectionEntity correction = EngineCorrectionEntity.builder().build();

        correction.applyRefactoringEvidence(baseline, "{\"refactoring\":{}}");

        assertThat(correction.getEvaluatedRefactoringBaselineId()).isEqualTo(baseline);
        assertThat(correction.getRefactoringEvidence()).isEqualTo("{\"refactoring\":{}}");
    }
}
