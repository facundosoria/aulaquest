package ar.edu.utn.frc.tup.p4.llm.motor;

import ar.edu.utn.frc.tup.p4.support.AttemptFixture;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the durable eligibility query: a technical correction of a
 * permission-denied attempt is dispatched without an AI announcement, while an
 * allowed attempt still waits for its delivered announcement.
 */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:motor-dispatcher;DB_CLOSE_DELAY=-1",
        "spring.jpa.show-sql=false", "app.assessment.mock.enabled=true", "eureka.client.enabled=false",
        "app.assessment.deadline-freeze.enabled=false", "app.llm.outbox-recovery.enabled=false",
        "app.llm.motor.enabled=false"})
class MotorDeliveryDispatcherTest {

    private static final String TRACEPARENT =
            "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01";

    @Autowired
    private ApplicationContext context;

    @Autowired
    private MotorDeliveryRepository repository;

    @Autowired
    private JdbcTemplate jdbc;

    private AttemptFixture fixture;

    @BeforeEach
    void clearsNotifications() {
        repository.deleteAll();
        fixture = new AttemptFixture(context);
    }

    @Test
    void aDisabledCorrectionIsEligibleWithoutAnAnnouncement() {
        String attemptId = fixture.createAttempt("student-1").getId();
        denyLlm(attemptId);
        MotorDeliveryEntity correction = save(attemptId, "CORRECTION");

        assertThat(ready()).contains(correction.getId());
    }

    @Test
    void anEnabledCorrectionWithoutADeliveredAnnouncementIsNotEligible() {
        String attemptId = fixture.createAttempt("student-2").getId();
        MotorDeliveryEntity correction = save(attemptId, "CORRECTION");
        save(attemptId, "ANNOUNCEMENT");

        assertThat(ready()).doesNotContain(correction.getId());
    }

    @Test
    void anEnabledCorrectionBecomesEligibleAfterTheAnnouncementIsDelivered() {
        String attemptId = fixture.createAttempt("student-3").getId();
        MotorDeliveryEntity correction = save(attemptId, "CORRECTION");
        MotorDeliveryEntity announcement = save(attemptId, "ANNOUNCEMENT");
        assertThat(ready()).doesNotContain(correction.getId());

        announcement.delivered();
        repository.saveAndFlush(announcement);

        assertThat(ready()).contains(correction.getId());
    }

    private void denyLlm(String attemptId) {
        jdbc.update("UPDATE attempts SET llm_allowed = false WHERE attempt_id = ?", attemptId);
    }

    // The eligibility query only matches a notification stamped with its attempt's organization.
    private UUID organizationOf(String attemptId) {
        return jdbc.queryForObject("SELECT organization_id FROM attempts WHERE attempt_id = ?", UUID.class, attemptId);
    }

    private MotorDeliveryEntity save(String attemptId, String kind) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now().minusSeconds(1);
        return repository.saveAndFlush(MotorDeliveryEntity.builder()
                .id(id)
                .attemptId(attemptId)
                .organizationId(organizationOf(attemptId))
                .identityKey(kind)
                .kind(kind)
                .body("{}")
                .traceparent(TRACEPARENT)
                .requestId("request-1")
                .status("PENDING")
                .createdAt(now)
                .nextAttemptAt(now)
                .build());
    }

    private List<UUID> ready() {
        return repository.findReady(Instant.now(), PageRequest.of(0, 50)).stream()
                .map(MotorDeliveryEntity::getId).toList();
    }
}
