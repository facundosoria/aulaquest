package ar.edu.utn.frc.tup.p4.llm.motor;

import ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:motor-ai-outbox;DB_CLOSE_DELAY=-1",
        "spring.jpa.show-sql=false", "eureka.client.enabled=false", "app.assessment.deadline-freeze.enabled=false"})
class MotorDeliveryIntegrationTest {
    @Autowired private MotorDeliveryStore store;
    @Autowired private MotorDeliveryRepository repository;
    @Autowired private MotorAiProperties properties;
    @Autowired private ApplicationContext context;
    @Autowired private AttemptJpaRepository attempts;
    @Autowired private PlatformTransactionManager transactions;

    @BeforeEach
    void setup() {
        repository.deleteAll();
        properties.setEnabled(true);
    }

    @Test
    void rollbackDoesNotLeaveAnAnnouncementOrCorrection() {
        String attempt = attempt();
        var tx = new TransactionTemplate(transactions);
        assertThatThrownBy(() -> tx.executeWithoutResult(status -> {
            store.correction(new ChallengeCorrectedPayload(attempt, BigDecimal.TEN, "COMPLETED"));
            throw new IllegalStateException("rollback");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(repository.count()).isZero();
    }

    @Test
    void correctionIsEligibleOnlyAfterDurableAnnouncementAcknowledgement() {
        String attempt = attempt();
        store.correction(new ChallengeCorrectedPayload(attempt, BigDecimal.TEN, "COMPLETED"));
        var page = PageRequest.of(0, 50);
        Instant cutoff = repository.findByAttemptIdAndIdentityKey(attempt, "CORRECTION")
                .orElseThrow().getNextAttemptAt();
        assertThat(repository.findReady(cutoff, page)).extracting(MotorDeliveryEntity::getKind)
                .containsExactly("ANNOUNCEMENT");
        var announcement = repository.findByAttemptIdAndIdentityKey(attempt, "ANNOUNCEMENT").orElseThrow();
        store.delivered(announcement.getId());
        assertThat(repository.findReady(cutoff, page)).extracting(MotorDeliveryEntity::getKind)
                .containsExactly("CORRECTION");
    }

    @Test
    void replayDoesNotCreateAnotherLogicalCorrectionOrAnnouncement() {
        String attempt = attempt();
        store.correction(new ChallengeCorrectedPayload(attempt, BigDecimal.TEN, "COMPLETED"));
        store.correction(new ChallengeCorrectedPayload(attempt, BigDecimal.TEN, "COMPLETED"));
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    void dispatchQueryIgnoresNotificationsWithAStaleOrganization() {
        String attempt = attempt();
        store.correction(new ChallengeCorrectedPayload(attempt, BigDecimal.TEN, "COMPLETED"));
        var announcement = repository.findByAttemptIdAndIdentityKey(attempt, "ANNOUNCEMENT").orElseThrow();
        org.springframework.test.util.ReflectionTestUtils.setField(announcement, "organizationId", UUID.randomUUID());
        repository.saveAndFlush(announcement);

        assertThat(repository.findReady(Instant.now().plus(1, ChronoUnit.DAYS), PageRequest.of(0, 50))).isEmpty();
    }

    @Test
    void concurrentCorrectionWritersPreserveOneLogicalEvent() throws Exception {
        String attempt = attempt();
        var payload = new ChallengeCorrectedPayload(attempt, BigDecimal.TEN, "COMPLETED");
        try (var executor = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> store.correction(payload));
            var second = executor.submit(() -> store.correction(payload));
            assertThat(first.get(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            assertThat(second.get(10, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        }
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    void blockedAnnouncementsCannotStarveUnrelatedReadyAnnouncements() {
        var page = PageRequest.of(0, 50);
        for (int i = 0; i < 55; i++) {
            String attempt = attempt();
            store.correction(new ChallengeCorrectedPayload(attempt, BigDecimal.TEN, "COMPLETED"));
            var announcement = repository.findByAttemptIdAndIdentityKey(attempt, "ANNOUNCEMENT").orElseThrow();
            store.failed(announcement.getId(), "HTTP_403", true, Instant.now());
        }
        String ready = attempt();
        store.correction(new ChallengeCorrectedPayload(ready, BigDecimal.TEN, "COMPLETED"));
        // Use persisted precision: the database can round a timestamp beyond an immediate clock reading.
        Instant cutoff = repository.findByAttemptIdAndIdentityKey(ready, "ANNOUNCEMENT")
                .orElseThrow().getNextAttemptAt();
        assertThat(repository.findReady(cutoff.minus(1, ChronoUnit.MICROS), page)).isEmpty();
        assertThat(repository.findReady(cutoff, page)).extracting(MotorDeliveryEntity::getAttemptId)
                .containsExactly(ready);
    }

    private String attempt() {
        var attempt = new AttemptFixture(context).createAttempt(UUID.randomUUID().toString());
        org.springframework.test.util.ReflectionTestUtils.setField(attempt, "courseCohortId", UUID.randomUUID().toString());
        org.springframework.test.util.ReflectionTestUtils.setField(attempt, "submissionDatetime", Instant.now());
        attempts.saveAndFlush(attempt);
        return attempt.getId();
    }
}
