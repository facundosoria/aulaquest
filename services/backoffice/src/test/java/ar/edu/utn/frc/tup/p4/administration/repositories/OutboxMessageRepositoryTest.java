package ar.edu.utn.frc.tup.p4.administration.repositories;

import ar.edu.utn.frc.tup.p4.administration.entities.OutboxMessage;
import ar.edu.utn.frc.tup.p4.administration.entities.OutboxStatus;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.TestConstructor;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that the ready-to-publish query keeps the strict order per
 * partition key (HT06, 06B-T1).
 */
@DataJpaTest
@Tag("unit")
@TestConstructor(autowireMode = TestConstructor.AutowireMode.ALL)
class OutboxMessageRepositoryTest {

    private static final String KEY_A = "PAR-01";
    private static final String KEY_B = "PAR-02";
    private static final OffsetDateTime BASE = OffsetDateTime.of(2026, 10, 1, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final int BATCH_SIZE = 100;

    private final OutboxMessageRepository repository;

    OutboxMessageRepositoryTest(OutboxMessageRepository repository) {
        this.repository = repository;
    }

    private OutboxMessage row(String paramKey, OutboxStatus status, int minutesAfterBase) {
        OutboxMessage message = new OutboxMessage();
        message.setAggregateType("GlobalParameter");
        message.setAggregateId(paramKey);
        message.setParamKey(paramKey);
        message.setEventType("GLOBAL-CONFIGURATION-CHANGED");
        message.setPayload("{}");
        message.setStatus(status);
        message.setRetryCount(0);
        message.setCreatedAt(BASE.plusMinutes(minutesAfterBase));
        return repository.saveAndFlush(message);
    }

    private List<UUID> readyIds(OffsetDateTime now) {
        return repository.findReadyToPublish(OutboxStatus.PENDING, now, PageRequest.of(0, BATCH_SIZE))
                .stream()
                .map(OutboxMessage::getId)
                .toList();
    }

    /**
     * Orders UUIDs like the database does (unsigned). UUID.compareTo in Java
     * compares signed values, so it disagrees with the query for half of the ids.
     */
    private static int compareAsDatabase(UUID left, UUID right) {
        int byHighBits = Long.compareUnsigned(left.getMostSignificantBits(), right.getMostSignificantBits());
        return byHighBits != 0
                ? byHighBits
                : Long.compareUnsigned(left.getLeastSignificantBits(), right.getLeastSignificantBits());
    }

    @Test
    @DisplayName("Without older pending rows of the same key every ready row is returned oldest first")
    void findReadyToPublish_independentKeys_returnsAllRowsOldestFirst() {
        // GIVEN
        OutboxMessage a1 = row(KEY_A, OutboxStatus.PENDING, 1);
        OutboxMessage b1 = row(KEY_B, OutboxStatus.PENDING, 2);

        // WHEN
        List<UUID> ready = readyIds(BASE.plusHours(1));

        // THEN
        assertThat(ready).containsExactly(a1.getId(), b1.getId());
    }

    @Test
    @DisplayName("Multiple ready pending rows of the same key are returned in creation order")
    void findReadyToPublish_multiplePendingOfSameKey_returnsAllRowsInCreationOrder() {
        // GIVEN
        OutboxMessage olderOfKey = row(KEY_A, OutboxStatus.PENDING, 1);
        OutboxMessage newerOfKey = row(KEY_A, OutboxStatus.PENDING, 2);

        // WHEN
        List<UUID> ready = readyIds(BASE.plusHours(1));

        // THEN
        assertThat(ready).containsExactly(olderOfKey.getId(), newerOfKey.getId());
    }

    @Test
    @DisplayName("An older row waiting for its backoff still blocks the newer row of its key")
    void findReadyToPublish_olderRowInBackoff_hidesTheNewerRowOfSameKey() {
        // GIVEN
        OutboxMessage olderInBackoff = row(KEY_A, OutboxStatus.PENDING, 1);
        olderInBackoff.setNextAttemptAt(BASE.plusHours(2));
        repository.saveAndFlush(olderInBackoff);
        row(KEY_A, OutboxStatus.PENDING, 2);

        // WHEN
        List<UUID> ready = readyIds(BASE.plusHours(1));

        // THEN
        assertThat(ready).isEmpty();
    }

    @Test
    @DisplayName("An older DEAD_LETTER row does not block the newer row of its key")
    void findReadyToPublish_olderDeadLetterOfSameKey_returnsTheNewerRow() {
        // GIVEN
        row(KEY_A, OutboxStatus.DEAD_LETTER, 1);
        OutboxMessage newerOfKey = row(KEY_A, OutboxStatus.PENDING, 2);

        // WHEN
        List<UUID> ready = readyIds(BASE.plusHours(1));

        // THEN
        assertThat(ready).containsExactly(newerOfKey.getId());
    }

    @Test
    @DisplayName("An older PUBLISHED row does not block the newer row of its key")
    void findReadyToPublish_olderPublishedOfSameKey_returnsTheNewerRow() {
        // GIVEN
        row(KEY_A, OutboxStatus.PUBLISHED, 1);
        OutboxMessage newerOfKey = row(KEY_A, OutboxStatus.PENDING, 2);

        // WHEN
        List<UUID> ready = readyIds(BASE.plusHours(1));

        // THEN
        assertThat(ready).containsExactly(newerOfKey.getId());
    }

    @Test
    @DisplayName("An older pending row of another key never blocks")
    void findReadyToPublish_olderPendingOfOtherKey_returnsBothRows() {
        // GIVEN
        OutboxMessage olderOfKeyA = row(KEY_A, OutboxStatus.PENDING, 1);
        OutboxMessage newerOfKeyB = row(KEY_B, OutboxStatus.PENDING, 2);

        // WHEN
        List<UUID> ready = readyIds(BASE.plusHours(1));

        // THEN
        assertThat(ready).containsExactly(olderOfKeyA.getId(), newerOfKeyB.getId());
    }

    @Test
    @DisplayName("Two ready rows of the same key created at the same instant are both returned ordered by id")
    void findReadyToPublish_sameKeySameInstant_returnsBothRowsOrderedById() {
        // GIVEN
        OutboxMessage first = row(KEY_A, OutboxStatus.PENDING, 1);
        OutboxMessage second = row(KEY_A, OutboxStatus.PENDING, 1);
        List<UUID> expected = compareAsDatabase(first.getId(), second.getId()) < 0
                ? List.of(first.getId(), second.getId())
                : List.of(second.getId(), first.getId());

        // WHEN
        List<UUID> ready = readyIds(BASE.plusHours(1));

        // THEN
        assertThat(ready).containsExactlyElementsOf(expected);
    }

    @Test
    @DisplayName("When two rows have the same instant and the older by id is in backoff, the newer is blocked")
    void findReadyToPublish_sameInstantOlderInBackoff_blocksNewerRow() {
        // GIVEN
        OutboxMessage first = row(KEY_A, OutboxStatus.PENDING, 1);
        OutboxMessage second = row(KEY_A, OutboxStatus.PENDING, 1);
        OutboxMessage older = compareAsDatabase(first.getId(), second.getId()) < 0 ? first : second;
        older.setNextAttemptAt(BASE.plusHours(2));
        repository.saveAndFlush(older);

        // WHEN
        List<UUID> ready = readyIds(BASE.plusHours(1));

        // THEN
        assertThat(ready).isEmpty();
    }

    @Test
    @DisplayName("An older row in backoff of one organization does not block a row of the same key for another organization")
    void findReadyToPublish_olderInBackoffForDifferentOrganization_doesNotBlockOtherOrganization() {
        // GIVEN
        UUID orgA = UUID.randomUUID();
        UUID orgB = UUID.randomUUID();
        OutboxMessage olderOrgA = row(KEY_A, OutboxStatus.PENDING, 1);
        olderOrgA.setOrganizationId(orgA);
        olderOrgA.setNextAttemptAt(BASE.plusHours(2));
        repository.saveAndFlush(olderOrgA);

        OutboxMessage newerOrgB = row(KEY_A, OutboxStatus.PENDING, 2);
        newerOrgB.setOrganizationId(orgB);
        repository.saveAndFlush(newerOrgB);

        // WHEN
        List<UUID> ready = readyIds(BASE.plusHours(1));

        // THEN
        assertThat(ready).containsExactly(newerOrgB.getId());
    }
}
