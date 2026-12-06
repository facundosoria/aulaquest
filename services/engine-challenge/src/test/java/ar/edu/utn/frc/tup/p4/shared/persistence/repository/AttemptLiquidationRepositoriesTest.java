package ar.edu.utn.frc.tup.p4.shared.persistence.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationConfirmationEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptLiquidationRejectionEntity;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

/** Integration tests for Accounting liquidation confirmation and rejection JPA repositories. */
@SpringBootTest
@Transactional
@SuppressWarnings("PMD.CommentSize")
class AttemptLiquidationRepositoriesTest {

    private static final UUID ATTEMPT_A = UUID.randomUUID();
    private static final UUID ATTEMPT_B = UUID.randomUUID();
    private static final UUID ATTEMPT_C = UUID.randomUUID();

    @Autowired
    private AttemptLiquidationConfirmationRepository confirmationRepository;

    @Autowired
    private AttemptLiquidationRejectionRepository rejectionRepository;

    @BeforeEach
    void cleanRepositories() {
        confirmationRepository.deleteAll();
        rejectionRepository.deleteAll();
    }

    @Test
    @DisplayName("Confirmation repository saves and finds by attemptId ordered descending by receivedAt")
    void confirmationRepositoryOrdersByReceivedAtDesc() {
        UUID event1 = UUID.randomUUID();
        UUID event2 = UUID.randomUUID();
        UUID eventOther = UUID.randomUUID();
        Instant older = Instant.parse("2026-10-14T01:00:00Z");
        Instant newer = Instant.parse("2026-10-14T02:00:00Z");

        confirmationRepository.saveAndFlush(new AttemptLiquidationConfirmationEntity(
                event1, UUID.randomUUID(), ATTEMPT_A, older));
        confirmationRepository.saveAndFlush(new AttemptLiquidationConfirmationEntity(
                event2, UUID.randomUUID(), ATTEMPT_A, newer));
        confirmationRepository.saveAndFlush(new AttemptLiquidationConfirmationEntity(
                eventOther, UUID.randomUUID(), ATTEMPT_B, newer));

        List<AttemptLiquidationConfirmationEntity> results =
                confirmationRepository.findByAttemptIdOrderByReceivedAtDesc(ATTEMPT_A);

        assertThat(results)
                .hasSize(2)
                .extracting(AttemptLiquidationConfirmationEntity::getEventId)
                .containsExactly(event2, event1);
    }

    @Test
    @DisplayName("Confirmation repository finds entities by attemptId batch in single query")
    void confirmationRepositoryFindByAttemptIdIn() {
        UUID eventA = UUID.randomUUID();
        UUID eventB = UUID.randomUUID();
        UUID eventC = UUID.randomUUID();
        Instant now = Instant.now();

        confirmationRepository.saveAndFlush(new AttemptLiquidationConfirmationEntity(
                eventA, UUID.randomUUID(), ATTEMPT_A, now));
        confirmationRepository.saveAndFlush(new AttemptLiquidationConfirmationEntity(
                eventB, UUID.randomUUID(), ATTEMPT_B, now));
        confirmationRepository.saveAndFlush(new AttemptLiquidationConfirmationEntity(
                eventC, UUID.randomUUID(), ATTEMPT_C, now));

        List<AttemptLiquidationConfirmationEntity> batch =
                confirmationRepository.findByAttemptIdIn(List.of(ATTEMPT_A, ATTEMPT_B));

        assertThat(batch)
                .hasSize(2)
                .extracting(AttemptLiquidationConfirmationEntity::getAttemptId)
                .containsExactlyInAnyOrder(ATTEMPT_A, ATTEMPT_B);
    }

    @Test
    @DisplayName("Confirmation repository merges and updates record when saved with existing eventId")
    void confirmationRepositoryMergesDuplicateEventId() {
        UUID eventId = UUID.randomUUID();
        Instant now = Instant.now();

        confirmationRepository.saveAndFlush(new AttemptLiquidationConfirmationEntity(
                eventId, UUID.randomUUID(), ATTEMPT_A, now));

        AttemptLiquidationConfirmationEntity duplicate = new AttemptLiquidationConfirmationEntity(
                eventId, UUID.randomUUID(), ATTEMPT_B, now);

        confirmationRepository.saveAndFlush(duplicate);

        assertThat(confirmationRepository.count()).isEqualTo(1);
        assertThat(confirmationRepository.findById(eventId))
                .isPresent()
                .hasValueSatisfying(entity -> assertThat(entity.getAttemptId()).isEqualTo(ATTEMPT_B));
    }

    @Test
    @DisplayName("Rejection repository saves and finds by attemptId ordered descending by receivedAt")
    void rejectionRepositoryOrdersByReceivedAtDesc() {
        UUID event1 = UUID.randomUUID();
        UUID event2 = UUID.randomUUID();
        Instant older = Instant.parse("2026-10-14T01:30:00Z");
        Instant newer = Instant.parse("2026-10-14T02:30:00Z");

        rejectionRepository.saveAndFlush(new AttemptLiquidationRejectionEntity(
                event1, UUID.randomUUID(), ATTEMPT_A, "INSUFFICIENT_FUNDS", null, older));
        rejectionRepository.saveAndFlush(new AttemptLiquidationRejectionEntity(
                event2, UUID.randomUUID(), ATTEMPT_A, "INVALID_HOLD", "[\"hold_id\"]", newer));

        List<AttemptLiquidationRejectionEntity> results =
                rejectionRepository.findByAttemptIdOrderByReceivedAtDesc(ATTEMPT_A);

        assertThat(results)
                .hasSize(2)
                .extracting(AttemptLiquidationRejectionEntity::getEventId)
                .containsExactly(event2, event1);

        assertThat(results.get(0).getInvalidFields()).isEqualTo("[\"hold_id\"]");
    }

    @Test
    @DisplayName("Rejection repository finds entities by attemptId batch in single query")
    void rejectionRepositoryFindByAttemptIdIn() {
        UUID eventA = UUID.randomUUID();
        UUID eventB = UUID.randomUUID();
        Instant now = Instant.now();

        rejectionRepository.saveAndFlush(new AttemptLiquidationRejectionEntity(
                eventA, UUID.randomUUID(), ATTEMPT_A, "REASON_A", null, now));
        rejectionRepository.saveAndFlush(new AttemptLiquidationRejectionEntity(
                eventB, UUID.randomUUID(), ATTEMPT_B, "REASON_B", null, now));

        List<AttemptLiquidationRejectionEntity> batch =
                rejectionRepository.findByAttemptIdIn(List.of(ATTEMPT_A, ATTEMPT_C));

        assertThat(batch)
                .hasSize(1)
                .extracting(AttemptLiquidationRejectionEntity::getAttemptId)
                .containsExactly(ATTEMPT_A);
    }

    @Test
    @DisplayName("Rejection repository merges and updates record when saved with existing eventId")
    void rejectionRepositoryMergesDuplicateEventId() {
        UUID eventId = UUID.randomUUID();
        Instant now = Instant.now();

        rejectionRepository.saveAndFlush(new AttemptLiquidationRejectionEntity(
                eventId, UUID.randomUUID(), ATTEMPT_A, "INITIAL_REJECTION", null, now));

        AttemptLiquidationRejectionEntity duplicate = new AttemptLiquidationRejectionEntity(
                eventId, UUID.randomUUID(), ATTEMPT_B, "DUPLICATE_REJECTION", null, now);

        rejectionRepository.saveAndFlush(duplicate);

        assertThat(rejectionRepository.count()).isEqualTo(1);
        assertThat(rejectionRepository.findById(eventId))
                .isPresent()
                .hasValueSatisfying(entity -> {
                    assertThat(entity.getAttemptId()).isEqualTo(ATTEMPT_B);
                    assertThat(entity.getReason()).isEqualTo("DUPLICATE_REJECTION");
                });
    }

    @Test
    @DisplayName("Rejection repository enforces non-null constraint on reason")
    void rejectionRepositoryRejectsNullReason() {
        AttemptLiquidationRejectionEntity invalid = new AttemptLiquidationRejectionEntity(
                UUID.randomUUID(), UUID.randomUUID(), ATTEMPT_A, null, null, Instant.now());

        assertThatThrownBy(() -> rejectionRepository.saveAndFlush(invalid))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
