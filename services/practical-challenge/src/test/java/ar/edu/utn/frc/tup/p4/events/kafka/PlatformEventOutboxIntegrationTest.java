package ar.edu.utn.frc.tup.p4.events.kafka;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.flyway.enabled=false"})
@Import({PlatformEventOutboxService.class, PlatformEventBusProperties.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class PlatformEventOutboxIntegrationTest {

    @Autowired
    private PlatformEventOutboxService outbox;
    @Autowired
    private PlatformEventBusProperties properties;
    @Autowired
    private PlatformEventOutboxRepository repository;
    @Autowired
    private PlatformTransactionManager transactions;

    @Test
    void aRollbackCannotLeaveAnEventForMotorAndDisabledBusStillRetainsCommittedEvents() {
        String attempt = UUID.randomUUID().toString();
        String challenge = UUID.randomUUID().toString();
        TransactionTemplate transaction = new TransactionTemplate(transactions);
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
            outbox.enqueue(properties.getAttemptFinalizedEventType(), attempt,
                    PlatformEventAggregateType.ATTEMPT, organization(),
                    new AttemptFinalizedPayload(attempt, Instant.now()));
            throw new IllegalStateException("freeze rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(repository.findPending(Instant.now(), PageRequest.of(0, 50)))
                .noneMatch(row -> row.getMessageKey().equals(attempt));

        transaction.executeWithoutResult(status -> {
            outbox.enqueue(properties.getPracticalContentPersistedEventType(), challenge,
                    PlatformEventAggregateType.CHALLENGE, organization(),
                    new PracticalContentPersistedPayload(challenge, "sha-1"));
            outbox.enqueue(properties.getAttemptFinalizedEventType(), attempt,
                    PlatformEventAggregateType.ATTEMPT, organization(), new AttemptFinalizedPayload(attempt, null));
            outbox.enqueue(properties.getChallengeCorrectedEventType(), attempt,
                    PlatformEventAggregateType.ATTEMPT, organization(),
                    new ChallengeCorrectedPayload(attempt, null, "ERROR"));
        });

        var committed = repository.findAll().stream()
                .filter(row -> row.getMessageKey().equals(attempt) || row.getMessageKey().equals(challenge)).toList();
        assertThat(committed).hasSize(3);
        assertThat(committed).allSatisfy(row -> assertThat(row.getPublishedAt()).isNull());
        assertThat(committed).extracting(PlatformEventOutboxEntity::getOrganizationId)
                .containsOnly(organization());
        assertThat(committed).allSatisfy(row -> assertThat(row.getEventBody())
                .contains("\"organization_id\":\"" + organization() + "\""));
        assertThat(committed).extracting(PlatformEventOutboxEntity::getEventBody).anySatisfy(body ->
                assertThat(body).contains("\"event_type\":\"PRACTICAL_CONTENT_PERSISTED\"",
                        "\"challenge_id\":\"" + challenge + "\""));
        assertThat(committed).extracting(PlatformEventOutboxEntity::getEventBody).anySatisfy(body ->
                assertThat(body).contains("\"event_type\":\"ATTEMPT_FINALIZED\"", "\"event_version\":1",
                        "\"producer\":\"tema-05-practical-challenge-service\""));
        assertThat(committed).extracting(PlatformEventOutboxEntity::getEventBody).anySatisfy(body ->
                assertThat(body).contains("\"event_type\":\"CHALLENGE_CORRECTED\"", "\"quality\":null"));
    }

    @Test
    void hasEventTellsWhetherAnEventOfThatTypeWasEnqueuedForTheKey() {
        String announced = UUID.randomUUID().toString();
        String other = UUID.randomUUID().toString();
        outbox.enqueue(properties.getPracticalContentPersistedEventType(), announced,
                PlatformEventAggregateType.CHALLENGE, organization(),
                new PracticalContentPersistedPayload(announced, "sha-1"));
        outbox.enqueue(properties.getAttemptFinalizedEventType(), other, PlatformEventAggregateType.ATTEMPT,
                organization(), new AttemptFinalizedPayload(other, Instant.now()));

        assertThat(outbox.hasEvent(properties.getPracticalContentPersistedEventType(), announced)).isTrue();
        // Another key, and another event type under the same key, do not count.
        assertThat(outbox.hasEvent(properties.getPracticalContentPersistedEventType(), other)).isFalse();
        assertThat(outbox.hasEvent(properties.getAttemptFinalizedEventType(), announced)).isFalse();
    }

    @Test
    void aFailedOlderEventCannotBeOvertakenByANewerEventOfTheSameEntity() {
        String attempt = UUID.randomUUID().toString();
        outbox.enqueue(properties.getChallengeCorrectedEventType(), attempt, PlatformEventAggregateType.ATTEMPT,
                organization(), new ChallengeCorrectedPayload(attempt, BigDecimal.TEN, "COMPLETED"));
        outbox.enqueue(properties.getChallengeCorrectedEventType(), attempt, PlatformEventAggregateType.ATTEMPT,
                organization(), new ChallengeCorrectedPayload(attempt, BigDecimal.valueOf(80), "COMPLETED"));

        var first = repository.findPending(Instant.now(), PageRequest.of(0, 50)).stream()
                .filter(row -> row.getMessageKey().equals(attempt)).toList();
        assertThat(first).hasSize(1);
        assertThat(first.get(0).getEventBody()).contains("\"quality\":10");
        repository.markPublished(first.get(0).getId(), Instant.now());

        var second = repository.findPending(Instant.now(), PageRequest.of(0, 50)).stream()
                .filter(row -> row.getMessageKey().equals(attempt)).toList();
        assertThat(second).hasSize(1);
        assertThat(second.get(0).getEventBody()).contains("\"quality\":80");
    }

    @Test
    void aWaitingEventIsNotSentYetAndStillBlocksTheNewerEventsOfItsEntity() {
        String attempt = UUID.randomUUID().toString();
        enqueueCorrection(attempt, BigDecimal.TEN);
        enqueueCorrection(attempt, BigDecimal.valueOf(80));
        Instant now = Instant.now();
        var first = repository.findPending(now, PageRequest.of(0, 50)).stream()
                .filter(row -> row.getMessageKey().equals(attempt)).findFirst().orElseThrow();

        repository.markFailed(first.getId(), 3, now.plusSeconds(60));

        assertThat(repository.findPending(now, PageRequest.of(0, 50)))
                .noneMatch(row -> row.getMessageKey().equals(attempt));
        var due = repository.findPending(now.plusSeconds(61), PageRequest.of(0, 50)).stream()
                .filter(row -> row.getMessageKey().equals(attempt)).toList();
        assertThat(due).hasSize(1);
        assertThat(due.get(0).getId()).isEqualTo(first.getId());
        assertThat(due.get(0).getAttempts()).isEqualTo(3);
        assertThat(due.get(0).getEventBody()).isEqualTo(first.getEventBody());
    }

    @Test
    void aNewEventHasNoFailuresAndIsDueRightAway() {
        String attempt = UUID.randomUUID().toString();
        outbox.enqueue(properties.getAttemptFinalizedEventType(), attempt, PlatformEventAggregateType.ATTEMPT,
                organization(), new AttemptFinalizedPayload(attempt, null));

        var row = repository.findPending(Instant.now(), PageRequest.of(0, 50)).stream()
                .filter(pending -> pending.getMessageKey().equals(attempt)).findFirst().orElseThrow();

        assertThat(row.getAttempts()).isZero();
        assertThat(row.getNextAttemptAt()).isNull();
    }

    @Test
    void anEventWithoutOrganizationIsRejectedUnlessItIsAGlobalCatalogEvent() {
        String attempt = UUID.randomUUID().toString();
        long before = repository.count();

        for (PlatformEventAggregateType type : new PlatformEventAggregateType[] {
                PlatformEventAggregateType.ATTEMPT, PlatformEventAggregateType.CHALLENGE}) {
            assertThatThrownBy(() -> outbox.enqueue(properties.getAttemptFinalizedEventType(), attempt, type, null,
                    new AttemptFinalizedPayload(attempt, null)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("without an organization");
        }
        assertThat(repository.count()).isEqualTo(before);

        outbox.enqueue(properties.getParameterCatalogDeclaredEventType(), "T05_PRACTICES",
                PlatformEventAggregateType.CATALOG, null, new AttemptFinalizedPayload(attempt, null));

        assertThat(repository.count()).isEqualTo(before + 1);
        assertThat(repository.findPending(Instant.now(), PageRequest.of(0, 50)).stream()
                .filter(pending -> pending.getMessageKey().equals("T05_PRACTICES")).findFirst().orElseThrow()
                .getOrganizationId()).isNull();
        assertThat(repository.findAll().stream().filter(row -> row.getMessageKey().equals("T05_PRACTICES")))
                .allSatisfy(row -> assertThat(row.getEventBody()).contains("\"organization_id\":null"));
    }

    private void enqueueCorrection(String attempt, BigDecimal quality) {
        outbox.enqueue(properties.getChallengeCorrectedEventType(), attempt, PlatformEventAggregateType.ATTEMPT,
                organization(), new ChallengeCorrectedPayload(attempt, quality, "COMPLETED"));
    }

    private UUID organization() {
        return UUID.fromString("9c4e2557-86bd-4a89-9676-24e581a9605b");
    }
}
