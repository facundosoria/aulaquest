package ar.edu.utn.frc.tup.p4.llm.outbox;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;

class TutorEvaluationDeliveryServiceTest {
    private final LlmOutboxRepository repository = mock(LlmOutboxRepository.class);

    @Test
    void retainsAndLaterReleasesExactlyTheSameEventWithoutResettingBrokerAttempts() {
        var event = LlmOutboxEventEntity.builder().id(UUID.randomUUID()).status(LlmOutboxStatus.PENDING)
                .eventBody("{\"payload\":{\"transcript\":[]}}")
                .createdAt(Instant.EPOCH).nextAttemptAt(Instant.EPOCH).attempts(2)
                .traceparent("trace").requestId("request").build();
        when(repository.findByIdForUpdate(event.getId())).thenReturn(Optional.of(event));
        String body = event.getEventBody();
        assertThat(service(false).prepare(event.getId())).isEmpty();
        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.HELD);
        assertThat(event.getLastError()).isEqualTo("NO_USABLE_EVIDENCE");
        assertThat(event.getNextAttemptAt()).isAfter(Instant.now());
        assertThat(service(true).prepare(event.getId())).isEmpty();
        org.springframework.test.util.ReflectionTestUtils.setField(event, "nextAttemptAt", Instant.EPOCH);
        assertThat(service(true).prepare(event.getId())).contains(event);
        assertThat(event.getStatus()).isEqualTo(LlmOutboxStatus.PENDING);
        assertThat(event.getLastError()).isEqualTo("NO_USABLE_EVIDENCE");
        assertThat(event.getEventBody()).isEqualTo(body);
        assertThat(event.getAttempts()).isEqualTo(2);
        assertThat(event.getCreatedAt()).isEqualTo(Instant.EPOCH);
        assertThat(event.getRequestId()).isEqualTo("request");
        assertThat(event.getTraceparent()).isEqualTo("trace");
    }

    @Test
    void neverReopensPublishedOrExhaustedRows() {
        var policy = mock(TutorEvaluationDeliveryPolicy.class);
        var service = new TutorEvaluationDeliveryService(repository, policy);
        for (var status : new LlmOutboxStatus[]{LlmOutboxStatus.PUBLISHED, LlmOutboxStatus.FAILED}) {
            var event = LlmOutboxEventEntity.builder().id(UUID.randomUUID()).status(status).build();
            when(repository.findByIdForUpdate(event.getId())).thenReturn(Optional.of(event));
            assertThat(service.prepare(event.getId())).isEmpty();
            assertThat(event.getStatus()).isEqualTo(status);
        }
        verifyNoInteractions(policy);
        assertThat(service.prepare(UUID.randomUUID())).isEmpty();
    }

    private TutorEvaluationDeliveryService service(boolean ready) {
        var policy = new TutorEvaluationDeliveryPolicy(new ObjectMapper(),
                new TutorEvaluationSnapshotProperties(true), new TutorEvaluationDeliveryProperties(ready));
        return new TutorEvaluationDeliveryService(repository, policy);
    }
}
