package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.outbox.OutboxPublisher;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.annotation.Transactional;

/**
 * Integration tests for the failed-event summary query and the backlog aggregates.
 *
 * <p>The admin route test mocks this repository, so nothing else executes the JPQL. These
 * tests run the constructor expression, the status filters (including stale publishing
 * claims), the requested sort, the count and the backlog aggregates against the database.
 */
@SpringBootTest
@Transactional
class OutboxEventRepositoryTest {

    private static final LocalDateTime OLDER = LocalDateTime.of(2026, 9, 20, 10, 0);
    private static final LocalDateTime NEWER = LocalDateTime.of(2026, 9, 21, 10, 0);
    private static final LocalDateTime NEWEST = LocalDateTime.of(2026, 9, 22, 10, 0);
    private static final LocalDateTime STALE_BEFORE = NEWEST.plusHours(1);
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Direction.DESC, "createdAt");
    private static final int THRESHOLD = OutboxPublisher.ALERT_THRESHOLD;

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @BeforeEach
    void setUp() {
        // Rolled back with each test, so rows other test classes committed are kept.
        outboxEventRepository.deleteAll();
    }

    private OutboxEventEntity event(OutboxEventStatus status, LocalDateTime createdAt) {
        return event(status, createdAt, 5);
    }

    private OutboxEventEntity event(OutboxEventStatus status, LocalDateTime createdAt, int attempts) {
        return outboxEventRepository.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .aggregateType("Attempt")
                .aggregateId(UUID.randomUUID())
                .eventType("CHALLENGE_COMPLETED")
                .payload("{\"event_type\":\"CHALLENGE_COMPLETED\"}")
                .status(status)
                .createdBy(UUID.randomUUID())
                .createdAt(createdAt)
                .attemptCount(attempts)
                .lastError("broker unavailable")
                .build());
    }

    private OutboxEventEntity scheduled(OutboxEventStatus status, LocalDateTime createdAt,
            LocalDateTime publishAt, LocalDateTime publishingStartedAt, LocalDateTime deletedAt) {
        return outboxEventRepository.saveAndFlush(OutboxEventEntity.builder()
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .aggregateType("AttemptTimeout")
                .aggregateId(UUID.randomUUID())
                .eventType("ATTEMPT_EXPIRED")
                .payload("{}")
                .status(status)
                .createdBy(UUID.randomUUID())
                .createdAt(createdAt)
                .publishAt(publishAt)
                .publishingStartedAt(publishingStartedAt)
                .deletedAt(deletedAt)
                .attemptCount(0)
                .build());
    }

    @Test
    void pagesOnlyFailedEventsNewestFirstWithTheirTotal() {
        event(OutboxEventStatus.FAILED, OLDER);
        event(OutboxEventStatus.FAILED, NEWER);
        // The newest row is published: it would lead the page if the status filter leaked.
        event(OutboxEventStatus.PUBLISHED, NEWEST);

        Page<OutboxEventSummary> first = outboxEventRepository.findStuckSummaries(
                TestOrganizations.TEST_ORGANIZATION, THRESHOLD, STALE_BEFORE, PageRequest.of(0, 1, NEWEST_FIRST));
        Page<OutboxEventSummary> second = outboxEventRepository.findStuckSummaries(
                TestOrganizations.TEST_ORGANIZATION, THRESHOLD, STALE_BEFORE, PageRequest.of(1, 1, NEWEST_FIRST));

        assertThat(first.getTotalElements()).isEqualTo(2);
        assertThat(first.getContent()).extracting(OutboxEventSummary::createdAt).containsExactly(NEWER);
        assertThat(second.getContent()).extracting(OutboxEventSummary::createdAt).containsExactly(OLDER);
    }

    @Test
    void listsPendingEventsOnlyFromTheAlertThreshold() {
        OutboxEventEntity stuck = event(OutboxEventStatus.PENDING, OLDER, THRESHOLD);
        event(OutboxEventStatus.PENDING, NEWER, THRESHOLD - 1);

        Page<OutboxEventSummary> page = outboxEventRepository.findStuckSummaries(
                TestOrganizations.TEST_ORGANIZATION, THRESHOLD, STALE_BEFORE, PageRequest.of(0, 20, NEWEST_FIRST));

        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent()).extracting(OutboxEventSummary::id).containsExactly(stuck.getId());
    }

    @Test
    void neverListsStuckEventsOfAnotherOrganization() {
        OutboxEventEntity own = event(OutboxEventStatus.FAILED, OLDER);
        for (OutboxEventStatus status : List.of(OutboxEventStatus.FAILED, OutboxEventStatus.PENDING)) {
            outboxEventRepository.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.OTHER)
                    .id(UUID.randomUUID())
                    .aggregateType("Attempt")
                    .aggregateId(UUID.randomUUID())
                    .eventType("CHALLENGE_COMPLETED")
                    .payload("{\"event_type\":\"CHALLENGE_COMPLETED\"}")
                    .status(status)
                    .createdBy(UUID.randomUUID())
                    .createdAt(NEWER)
                    .attemptCount(THRESHOLD)
                    .lastError("broker unavailable")
                    .build());
        }

        Page<OutboxEventSummary> page = outboxEventRepository.findStuckSummaries(
                TestOrganizations.TEST_ORGANIZATION, THRESHOLD, STALE_BEFORE, PageRequest.of(0, 20, NEWEST_FIRST));

        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent()).extracting(OutboxEventSummary::id).containsExactly(own.getId());
    }

    @Test
    void summaryCarriesTheColumnsTheAdminViewShows() {
        OutboxEventEntity failed = event(OutboxEventStatus.FAILED, OLDER);

        Page<OutboxEventSummary> page = outboxEventRepository.findStuckSummaries(
                TestOrganizations.TEST_ORGANIZATION, THRESHOLD, STALE_BEFORE, PageRequest.of(0, 20, NEWEST_FIRST));

        assertThat(page.getContent()).containsExactly(new OutboxEventSummary(
                failed.getId(), failed.getAggregateId(), "CHALLENGE_COMPLETED", OutboxEventStatus.FAILED,
                5, "broker unavailable", OLDER, null, null));
    }

    @Test
    void listsPublishingClaimsPastTheStaleThresholdOnly() {
        OutboxEventEntity stale = scheduled(
                OutboxEventStatus.PUBLISHING, OLDER, null, STALE_BEFORE.minusSeconds(1), null);
        // At the threshold the claim is still in flight: the publisher reclaims strictly older ones.
        scheduled(OutboxEventStatus.PUBLISHING, OLDER, null, STALE_BEFORE, null);

        Page<OutboxEventSummary> page = outboxEventRepository.findStuckSummaries(
                TestOrganizations.TEST_ORGANIZATION, THRESHOLD, STALE_BEFORE, PageRequest.of(0, 20, NEWEST_FIRST));

        assertThat(page.getTotalElements()).isEqualTo(1);
        assertThat(page.getContent()).singleElement().satisfies(summary -> {
            assertThat(summary.id()).isEqualTo(stale.getId());
            assertThat(summary.status()).isEqualTo(OutboxEventStatus.PUBLISHING);
            assertThat(summary.publishingStartedAt()).isEqualTo(STALE_BEFORE.minusSeconds(1));
            assertThat(summary.publishAt()).isNull();
        });
    }

    @Test
    void countsOnlyPendingEventsThatAreAlreadyDue() {
        scheduled(OutboxEventStatus.PENDING, OLDER, null, null, null);
        scheduled(OutboxEventStatus.PENDING, OLDER, OLDER, null, null);
        scheduled(OutboxEventStatus.PENDING, OLDER, NEWEST.plusDays(1), null, null);
        scheduled(OutboxEventStatus.PENDING, OLDER, null, null, NEWEST);
        event(OutboxEventStatus.PUBLISHED, OLDER);

        assertThat(outboxEventRepository.countPublishable(NEWEST)).isEqualTo(2);
    }

    @Test
    void reportsTheOldestInstantThePublishableBacklogBecameDue() {
        scheduled(OutboxEventStatus.PENDING, NEWEST.minusDays(2), NEWEST.minusDays(1), null, null);
        scheduled(OutboxEventStatus.PENDING, OLDER, null, null, null);
        scheduled(OutboxEventStatus.PENDING, OLDER, NEWEST.plusDays(1), null, null);

        assertThat(outboxEventRepository.findOldestPublishableDueAt(NEWEST)).isEqualTo(OLDER);
    }

    @Test
    void reportsNoDueInstantWithoutAPublishableBacklog() {
        scheduled(OutboxEventStatus.PENDING, OLDER, NEWEST.plusDays(1), null, null);
        event(OutboxEventStatus.PUBLISHED, OLDER);

        assertThat(outboxEventRepository.findOldestPublishableDueAt(NEWEST)).isNull();
    }

    @Test
    void countsOnlyPublishingClaimsPastTheStaleThreshold() {
        scheduled(OutboxEventStatus.PUBLISHING, OLDER, null, STALE_BEFORE.minusSeconds(1), null);
        scheduled(OutboxEventStatus.PUBLISHING, OLDER, null, STALE_BEFORE, null);
        scheduled(OutboxEventStatus.PUBLISHING, OLDER, null, STALE_BEFORE.minusSeconds(1), NEWEST);
        scheduled(OutboxEventStatus.PENDING, OLDER, null, null, null);

        assertThat(outboxEventRepository.countStalePublishingClaims(STALE_BEFORE)).isEqualTo(1);
    }

    @Test
    void expeditesOnlyPendingExpirationAlarmAndLeavesItsPayloadUnchanged() {
        UUID attemptId = UUID.randomUUID();
        String payload = "{\"event_type\":\"ATTEMPT_EXPIRED\",\"payload\":{\"expired_at\":\"frozen\"}}";
        OutboxEventEntity pending = outboxEventRepository.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .aggregateType("AttemptTimeout")
                .aggregateId(attemptId)
                .eventType("ATTEMPT_EXPIRED")
                .payload(payload)
                .status(OutboxEventStatus.PENDING)
                .createdBy(UUID.randomUUID())
                .createdAt(OLDER)
                .publishAt(NEWEST)
                .attemptCount(0)
                .build());
        OutboxEventEntity claimed = outboxEventRepository.saveAndFlush(OutboxEventEntity.builder().organizationId(TestOrganizations.TEST_ORGANIZATION)
                .id(UUID.randomUUID())
                .aggregateType("AttemptTimeout")
                .aggregateId(attemptId)
                .eventType("ATTEMPT_EXPIRED")
                .payload("claimed")
                .status(OutboxEventStatus.PUBLISHING)
                .createdBy(UUID.randomUUID())
                .createdAt(OLDER)
                .publishAt(NEWEST)
                .attemptCount(0)
                .build());

        int expedited = outboxEventRepository.expeditePendingByAggregateIdAndType(
                attemptId, "ATTEMPT_EXPIRED", OutboxEventStatus.PENDING, NEWER);

        assertThat(expedited).isEqualTo(1);
        OutboxEventEntity updated = outboxEventRepository.findById(pending.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(OutboxEventStatus.PENDING);
        assertThat(updated.getPublishAt()).isEqualTo(NEWER);
        assertThat(updated.getUpdatedAt()).isEqualTo(NEWER);
        assertThat(updated.getPayload()).isEqualTo(payload);
        assertThat(outboxEventRepository.findById(claimed.getId()).orElseThrow().getPublishAt()).isEqualTo(NEWEST);
    }
}
