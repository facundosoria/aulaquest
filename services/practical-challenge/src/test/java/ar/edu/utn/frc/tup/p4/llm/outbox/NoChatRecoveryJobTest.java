package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.llm.motor.MotorAiProperties;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NoChatRecoveryJobTest {
    @Test
    void retriesAFailedResultAfterTheScanWraps() {
        var outbox = mock(LlmOutboxRepository.class);
        var recovery = mock(NoChatRecoveryService.class);
        var properties = new MotorAiProperties();
        properties.setEnabled(true);
        properties.setNoChatTerminalEnabled(true);
        var job = new NoChatRecoveryJob(outbox, recovery, properties);
        var id = UUID.randomUUID();
        var event = LlmOutboxEventEntity.builder().id(id).aggregateId("attempt").build();
        when(outbox.findByEventTypeAndAggregateIdGreaterThanOrderByAggregateIdAsc(
                AttemptClosedOutboxService.EVENT_TYPE, "", PageRequest.of(0, 50))).thenReturn(List.of(event));
        when(outbox.findByEventTypeAndAggregateIdGreaterThanOrderByAggregateIdAsc(
                AttemptClosedOutboxService.EVENT_TYPE, "attempt", PageRequest.of(0, 50))).thenReturn(List.of());
        doThrow(new IllegalStateException("transient")).doNothing().when(recovery).recover(id);

        job.recover();
        job.recover();
        job.recover();

        verify(recovery, times(2)).recover(id);
    }

    @Test
    void doesNothingWhenTheGateIsClosed() {
        var outbox = mock(LlmOutboxRepository.class);
        var recovery = mock(NoChatRecoveryService.class);
        new NoChatRecoveryJob(outbox, recovery, new MotorAiProperties()).recover();
        verifyNoInteractions(outbox, recovery);
    }
}
