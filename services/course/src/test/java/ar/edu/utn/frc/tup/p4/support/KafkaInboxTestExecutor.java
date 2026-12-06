package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.repositories.ProcessedKafkaEventRepository;
import ar.edu.utn.frc.tup.p4.services.messaging.KafkaInboxExecutor;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/** Creates an Inbox executor that accepts each test event and executes its effect. */
public final class KafkaInboxTestExecutor {

    private KafkaInboxTestExecutor() {
    }

    /** @return executor that runs the accepted effect */
    public static KafkaInboxExecutor executingEffects() {
        ProcessedKafkaEventRepository repository = mock(ProcessedKafkaEventRepository.class);
        lenient().when(repository.claim(any(), any(), any(), any())).thenReturn(1);
        return new KafkaInboxExecutor(repository);
    }
}
