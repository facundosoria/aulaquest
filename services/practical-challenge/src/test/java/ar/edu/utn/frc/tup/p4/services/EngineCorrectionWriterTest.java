package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ExecutionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.TestExecutionJpaRepository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EngineCorrectionWriterTest {

    private static final String ATTEMPT_ID = "attempt-1";

    @Mock
    private AttemptJpaRepository attempts;
    @Mock
    private ExecutionJpaRepository executions;
    @Mock
    private TestExecutionJpaRepository testExecutions;
    @Mock
    private EngineCorrectionJpaRepository corrections;
    @Mock
    private CorrectionDimensionJpaRepository dimensions;
    @Mock
    private EvaluationProfileJpaRepository profiles;
    @Mock
    private EngineCorrectionMapper correctionMapper;
    @Mock
    private ExecutionMapper executionMapper;

    private EngineCorrectionWriter writer() {
        return new EngineCorrectionWriter(attempts, executions, testExecutions, corrections, dimensions, profiles,
                correctionMapper, executionMapper);
    }

    @Test
    void theInFlightCorrectionIsReadAfterTheAttemptRowIsLocked() {
        EngineCorrectionEntity waiting = EngineCorrectionEntity.builder().id(UUID.randomUUID()).build();
        when(attempts.findByIdForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(mock(AttemptEntity.class)));
        when(corrections.findFirstByAttemptIdAndStatusOrderByCreationDatetimeDesc(ATTEMPT_ID,
                EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.of(waiting));

        Optional<EngineCorrectionEntity> found = writer().lockAndFindInFlight(ATTEMPT_ID);

        assertEquals(waiting, found.orElseThrow());
        InOrder order = inOrder(attempts, corrections);
        order.verify(attempts).findByIdForUpdate(ATTEMPT_ID);
        order.verify(corrections).findFirstByAttemptIdAndStatusOrderByCreationDatetimeDesc(ATTEMPT_ID,
                EngineCorrectionStatus.PARTIAL);
    }

    @Test
    void withoutAWaitingCorrectionTheCallerStoresItsOwn() {
        when(corrections.findFirstByAttemptIdAndStatusOrderByCreationDatetimeDesc(ATTEMPT_ID,
                EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.empty());

        assertTrue(writer().lockAndFindInFlight(ATTEMPT_ID).isEmpty());
    }
}
