package ar.edu.utn.frc.tup.p4.compatibility;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.OutboxRecords;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.outbox.OutboxPublisher;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.PlatformTransactionManager;

/** Uses fixed historical JSON independently of today's encoder to characterize replay compatibility. */
class HistoricalCompatibilityTest {

    @Test
    @SuppressWarnings("unchecked")
    void publishesSavedHistoricalBytesWithTheAggregateFallbackKey() throws Exception {
        String stored = fixture("outbox-payload.json");
        var json = new ObjectMapper().readTree(stored);
        var event = OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.fromString(json.get("eventId").asText()))
                .aggregateId(UUID.fromString(json.get("payload").get("id_attempt").asText()))
                .aggregateType("Attempt").eventType("CHALLENGE_COMPLETED")
                .payload(stored).status(OutboxEventStatus.PENDING).attemptCount(0).build();
        OutboxEventRepository repository = mock(OutboxEventRepository.class);
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        when(repository.lockClaimableSkippingLocked(any(LocalDateTime.class), any(LocalDateTime.class),
                eq(OutboxPublisher.DEFAULT_BATCH_SIZE)))
                .thenReturn(List.of(event));
        when(repository.findByIdForUpdate(event.getId())).thenReturn(Optional.of(event));
        when(kafka.send(OutboxRecords.sent("challenges.events", event.getAggregateId().toString(), stored)))
                .thenReturn(CompletableFuture.<SendResult<String, String>>completedFuture(null));
        Clock clock = Clock.fixed(Instant.parse("2026-09-28T12:00:00Z"), ZoneOffset.UTC);

        new OutboxPublisher(repository, kafka, clock, mock(PlatformTransactionManager.class), "challenges.events")
                .publishPendingEvents();

        verify(kafka).send(OutboxRecords.sent("challenges.events", event.getAggregateId().toString(), stored));
        assertThat(event.getPayload()).isEqualTo(stored);
        assertThat(event.getId().toString()).isEqualTo(json.get("eventId").asText());
        assertThat(event.getStatus()).isEqualTo(OutboxEventStatus.PUBLISHED);
    }

    private static String fixture(String name) throws Exception {
        return new ClassPathResource("historical/" + name).getContentAsString(StandardCharsets.UTF_8);
    }
}
