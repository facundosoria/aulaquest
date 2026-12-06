package ar.edu.utn.frc.tup.p4.reporting.consumers;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.reporting.dtos.events.EventEnvelope;
import ar.edu.utn.frc.tup.p4.reporting.repositories.OrganizationStatusRepository;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class KafkaOrganizationResolverTest {

    @Mock
    private OrganizationStatusRepository repository;

    @Test
    void resolve_activeOrganization_returnsEnvelopeOrganization() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        when(repository.isActive(organizationId)).thenReturn(true);
        KafkaOrganizationResolver resolver = new KafkaOrganizationResolver(repository);

        // WHEN
        UUID resolved = resolver.resolve(envelope(organizationId), record());

        // THEN
        assertEquals(organizationId, resolved);
    }

    @Test
    void resolve_unknownOrganization_rejectsEvent() {
        // GIVEN
        UUID organizationId = UUID.randomUUID();
        KafkaOrganizationResolver resolver = new KafkaOrganizationResolver(repository);

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(envelope(organizationId), record()));
    }

    @Test
    void resolve_missingOrganization_rejectsEventWithoutAskingTheStatus() {
        // GIVEN
        KafkaOrganizationResolver resolver = new KafkaOrganizationResolver(repository);

        // WHEN / THEN
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve(envelope(null), record()));
        verifyNoInteractions(repository);
    }

    private EventEnvelope<Object> envelope(UUID organizationId) {
        return new EventEnvelope<>(UUID.randomUUID(), "TEST", 1, Instant.now(), "test", organizationId, null);
    }

    private ConsumerRecord<String, String> record() {
        return new ConsumerRecord<>("test.events", 0, 1L, "key", "value");
    }
}
