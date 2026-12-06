package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.DimensionEvidence;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.entities.CorrectionDimensionEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionStatus;
import ar.edu.utn.frc.tup.p4.enums.ExecutionType;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class StoredGradingExecutionEvidenceTest {

    private static final String ATTEMPT = "attempt-1";

    private ExecutionJpaRepository executions;
    private EngineCorrectionJpaRepository corrections;
    private CorrectionDimensionJpaRepository dimensions;
    private EngineCorrectionMapper mapper;
    private StoredGradingExecutionEvidence reader;
    private EngineCorrectionEntity correction;

    @BeforeEach
    void setUp() {
        executions = mock(ExecutionJpaRepository.class);
        corrections = mock(EngineCorrectionJpaRepository.class);
        dimensions = mock(CorrectionDimensionJpaRepository.class);
        mapper = mock(EngineCorrectionMapper.class);
        reader = new StoredGradingExecutionEvidence(executions, corrections, dimensions, mapper);
        correction = EngineCorrectionEntity.builder().id(UUID.randomUUID()).status(EngineCorrectionStatus.COMPLETED).build();
        when(executions.findFirstByAttemptIdAndTypeAndStatusOrderByCreationDatetimeDesc(
                ATTEMPT, ExecutionType.SUBMIT, ExecutionStatus.DONE)).thenReturn(Optional.of(
                ExecutionEntity.builder().sandboxExecutionId("sandbox-1").build()));
        when(corrections.findByExecutionId(any())).thenReturn(Optional.of(correction));
        when(dimensions.findAllByEngineCorrectionId(correction.getId())).thenReturn(List.of(
                CorrectionDimensionEntity.builder().dimension("CORRECTNESS").evidence("{}").build()));
    }

    @Test
    void readsTheAggregateFactsOfTheTrustedStoredRun() {
        when(mapper.readEvidence(any())).thenReturn(Optional.of(evidence(2, 3, 1)));

        var facts = reader.read(ATTEMPT);

        assertThat(facts.sandboxExecutionId()).isEqualTo("sandbox-1");
        assertThat(facts.testsTotal()).isEqualTo(3);
        assertThat(facts.caseOutcomesPassed()).isEqualTo(2);
        assertThat(facts.caseOutcomesTimedOut()).isEqualTo(1);
    }

    @Test
    void missingExecutionOrEvidenceFailsClosedInsteadOfInventingZeroes() {
        when(executions.findFirstByAttemptIdAndTypeAndStatusOrderByCreationDatetimeDesc(
                ATTEMPT, ExecutionType.SUBMIT, ExecutionStatus.DONE)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> reader.read(ATTEMPT)).isInstanceOf(IllegalStateException.class);

        when(executions.findFirstByAttemptIdAndTypeAndStatusOrderByCreationDatetimeDesc(
                ATTEMPT, ExecutionType.SUBMIT, ExecutionStatus.DONE)).thenReturn(Optional.of(
                ExecutionEntity.builder().sandboxExecutionId("sandbox-1").build()));
        when(mapper.readEvidence(any())).thenReturn(Optional.empty());
        assertThatThrownBy(() -> reader.read(ATTEMPT)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anAbortedRunWhoseOutcomesContradictTheTotalIsNotTurnedIntoAGrade() {
        when(mapper.readEvidence(any())).thenReturn(Optional.of(evidence(0, 0, 1)));

        assertThatThrownBy(() -> reader.read(ATTEMPT)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void correctionsThatAreNotUsableForGradingAreRejected() {
        var failed = EngineCorrectionEntity.builder().id(correction.getId())
                .status(EngineCorrectionStatus.NO_COMPILE).build();
        when(corrections.findByExecutionId(any())).thenReturn(Optional.of(failed));

        assertThatThrownBy(() -> reader.read(ATTEMPT)).isInstanceOf(IllegalStateException.class);
    }

    private static DimensionEvidence evidence(int passed, int total, int timedOut) {
        return new DimensionEvidence(List.of(), List.of(), passed, total, List.of(), null, null, timedOut,
                null, null, null, null, null, null, null);
    }
}
