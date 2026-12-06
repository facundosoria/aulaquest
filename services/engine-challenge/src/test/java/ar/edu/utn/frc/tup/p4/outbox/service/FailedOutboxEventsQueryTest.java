package ar.edu.utn.frc.tup.p4.outbox.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.shared.api.outbox.FailedEventResponse;
import ar.edu.utn.frc.tup.p4.outbox.OutboxPublisher;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventSummary;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

/** Verifies the payload-free failed-event query boundary. */
@ExtendWith(MockitoExtension.class)
class FailedOutboxEventsQueryTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 14, 12, 0);
    private static final LocalDateTime STALE_BEFORE =
            NOW.minusSeconds(OutboxPublisher.STALE_CLAIM_THRESHOLD_SECONDS);

    @Mock
    private OutboxEventRepository events;

    private FailedOutboxEventsQuery query;

    @BeforeEach
    void setUp() {
        query = new FailedOutboxEventsQuery(events, Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
    }

    @Test
    void requestsPermanentFailuresAndStaleClaimsAndPreservesPageMetadata() {
        UUID id = UUID.fromString("11111111-1111-1111-1111-111111111111");
        UUID aggregateId = UUID.fromString("22222222-2222-2222-2222-222222222222");
        LocalDateTime createdAt = LocalDateTime.of(2026, 10, 14, 9, 30);
        LocalDateTime publishingStartedAt = NOW.minusMinutes(5);
        PageRequest pageable = PageRequest.of(1, 3);
        OutboxEventSummary summary = new OutboxEventSummary(
                id, aggregateId, "CHALLENGE_FAILED", OutboxEventStatus.PUBLISHING, 5,
                "broker unavailable", createdAt, null, publishingStartedAt);
        when(events.findStuckSummaries(
                TestOrganizations.TEST_ORGANIZATION, OutboxPublisher.ALERT_THRESHOLD, STALE_BEFORE, pageable))
                .thenReturn(new PageImpl<>(List.of(summary), pageable, 8));

        var result = query.findFailedEvents(TestOrganizations.TEST_ORGANIZATION, pageable);

        verify(events).findStuckSummaries(
                TestOrganizations.TEST_ORGANIZATION, OutboxPublisher.ALERT_THRESHOLD, STALE_BEFORE, pageable);
        assertThat(result.getTotalElements()).isEqualTo(8);
        assertThat(result.getNumber()).isEqualTo(1);
        assertThat(result.getContent()).containsExactly(new FailedEventResponse(
                id, aggregateId, "CHALLENGE_FAILED", "PUBLISHING", 5, "broker unavailable",
                createdAt, null, publishingStartedAt));
    }

    @Test
    void returnsAnEmptyPageWithoutSynthesizingRows() {
        PageRequest pageable = PageRequest.of(0, 20);
        when(events.findStuckSummaries(
                TestOrganizations.TEST_ORGANIZATION, OutboxPublisher.ALERT_THRESHOLD, STALE_BEFORE, pageable))
                .thenReturn(new PageImpl<>(List.of(), pageable, 0));

        assertThat(query.findFailedEvents(TestOrganizations.TEST_ORGANIZATION, pageable)).isEmpty();
    }
}
