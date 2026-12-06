package ar.edu.utn.frc.tup.p4.services.messaging;

import ar.edu.utn.frc.tup.p4.repositories.ProcessedKafkaEventRepository;
import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies the common transactional Inbox claim behavior. */
class KafkaInboxExecutorTest {

    @Test
    void appliesTheEffectOnlyForTheFirstClaimOfAnEvent() {
        ProcessedKafkaEventRepository repository = mock(ProcessedKafkaEventRepository.class);
        when(repository.claim(any(), any(), any(), any())).thenReturn(1, 0);
        KafkaInboxExecutor executor = new KafkaInboxExecutor(repository);
        AtomicInteger effects = new AtomicInteger();
        UUID eventId = UUID.randomUUID();

        executor.execute(eventId, "consumer", "EVENT", effects::incrementAndGet);
        executor.execute(eventId, "consumer", "EVENT", effects::incrementAndGet);

        assertEquals(1, effects.get());
        verify(repository, org.mockito.Mockito.times(2)).claim(any(), any(), any(), any());
    }

    @Test
    void rejectsAnEventWithoutAnIdBeforeClaimingIt() {
        ProcessedKafkaEventRepository repository = mock(ProcessedKafkaEventRepository.class);
        KafkaInboxExecutor executor = new KafkaInboxExecutor(repository);

        assertThrows(IllegalArgumentException.class,
                () -> executor.execute(null, "consumer", "EVENT", () -> { }));
        verify(repository, org.mockito.Mockito.never()).claim(any(), any(), any(), any());
    }

    @Test
    void letsDifferentLogicalConsumersProcessTheSameEvent() {
        ProcessedKafkaEventRepository repository = mock(ProcessedKafkaEventRepository.class);
        when(repository.claim(any(), any(), any(), any())).thenReturn(1, 1);
        KafkaInboxExecutor executor = new KafkaInboxExecutor(repository);
        AtomicInteger effects = new AtomicInteger();
        UUID eventId = UUID.randomUUID();

        executor.execute(eventId, "first-consumer", "EVENT", effects::incrementAndGet);
        executor.execute(eventId, "second-consumer", "EVENT", effects::incrementAndGet);

        assertEquals(2, effects.get());
    }
}
