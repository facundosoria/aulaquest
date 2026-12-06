package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.AttemptReviewMark;
import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewMarkValidationException;
import ar.edu.utn.frc.tup.p4.assessment.review.infrastructure.AttemptReviewMarkRepository;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.spy;

/** Real Spring transactions and V56 constraints, including forced audit failures and racing updates. */
@SpringJUnitConfig(AttemptReviewMarkPostgresTest.Config.class)
@Testcontainers(disabledWithoutDocker = true)
class AttemptReviewMarkPostgresTest {

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(AttemptReviewMarkPostgresTest.class);

    @Autowired
    private AttemptReviewMarkService service;
    @Autowired
    private AttemptReviewMarkRepository repository;
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clearRaceHook() {
        reset(repository);
    }

    @Test
    void anAuditInsertFailureRollsBackCreation() {
        String attempt = UUID.randomUUID().toString();

        assertThatThrownBy(() -> service.create(attempt, command(false), "reject-audit"))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(service.list(attempt)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM attempt_review_mark_events WHERE actor_id = ?",
                Long.class, "reject-audit")).isZero();
    }

    @Test
    void anAuditInsertFailureRollsBackStateAndConfirmationTime() {
        AttemptReviewMark mark = create(false);

        assertThatThrownBy(() -> service.changeState(mark.attemptId(), mark.markId(), "CONFIRMED",
                "reject-audit", "Forced database failure"))
                .isInstanceOf(DataIntegrityViolationException.class);

        AttemptReviewMark stored = repository.find(mark.attemptId(), mark.markId()).orElseThrow();
        assertThat(stored.state()).isEqualTo(AttemptReviewMark.State.OPEN);
        assertThat(stored.confirmedAt()).isNull();
        assertThat(stored.updatedAt()).isEqualTo(stored.createdAt());
        assertThat(trail(mark)).containsExactly("OPEN");
    }

    @Test
    void simultaneousTransitionsCommitOnlyOneStateAndOneMatchingAuditEvent() throws Exception {
        AttemptReviewMark mark = create(false);
        CyclicBarrier bothReadOpen = new CyclicBarrier(2);
        doAnswer(invocation -> {
            Object result = invocation.callRealMethod();
            bothReadOpen.await(10, TimeUnit.SECONDS);
            return result;
        }).when(repository).find(anyString(), any(UUID.class));

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> confirmation = executor.submit(() -> transition(mark, "CONFIRMED"));
            Future<Boolean> dismissal = executor.submit(() -> transition(mark, "DISMISSED"));
            assertThat(List.of(confirmation.get(15, TimeUnit.SECONDS), dismissal.get(15, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        } finally {
            executor.shutdownNow();
            reset(repository);
        }

        AttemptReviewMark stored = repository.find(mark.attemptId(), mark.markId()).orElseThrow();
        assertThat(trail(mark)).containsExactly("OPEN", stored.state().name());
        assertThat(jdbc.queryForObject("SELECT from_state FROM attempt_review_mark_events"
                + " WHERE mark_id = ? AND from_state IS NOT NULL", String.class, mark.markId())).isEqualTo("OPEN");
        assertThat(stored.confirmedAt() != null).isEqualTo(stored.state() == AttemptReviewMark.State.CONFIRMED);
    }

    @Test
    void studentVisibilityAndFirstConfirmationSurviveRoundTrips() {
        AttemptReviewMark mark = create(false);
        assertThat(service.visibleToStudent(mark.attemptId())).isEmpty();
        service.changeState(mark.attemptId(), mark.markId(), "CONFIRMED", "professor", null);
        Instant first = service.visibleToStudent(mark.attemptId()).orElseThrow().confirmedAt();
        service.changeState(mark.attemptId(), mark.markId(), "APPEALED", "professor", "Student contested the mark");
        assertThat(service.visibleToStudent(mark.attemptId()).orElseThrow().state())
                .isEqualTo(AttemptReviewMark.State.APPEALED);
        service.changeState(mark.attemptId(), mark.markId(), "CONFIRMED", "professor", null);
        assertThat(service.visibleToStudent(mark.attemptId()).orElseThrow().confirmedAt()).isEqualTo(first);
        service.changeState(mark.attemptId(), mark.markId(), "DISMISSED", "professor", null);
        assertThat(service.visibleToStudent(mark.attemptId())).isEmpty();
        assertThat(trail(mark)).containsExactly("OPEN", "CONFIRMED", "APPEALED", "CONFIRMED", "DISMISSED");
    }

    @Test
    void auditTrailRejectsUpdatesAndDeletes() {
        AttemptReviewMark mark = create(true);
        assertThatThrownBy(() -> jdbc.update("UPDATE attempt_review_mark_events SET note = 'changed'"
                + " WHERE mark_id = ?", mark.markId())).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.update("DELETE FROM attempt_review_mark_events WHERE mark_id = ?",
                mark.markId())).isInstanceOf(RuntimeException.class);
        assertThat(trail(mark)).containsExactly("CONFIRMED");
    }

    private boolean transition(AttemptReviewMark mark, String target) {
        try {
            service.changeState(mark.attemptId(), mark.markId(), target, "professor", null);
            return true;
        } catch (ReviewMarkValidationException stale) {
            assertThat(stale).hasMessageContaining("Reload");
            return false;
        }
    }

    private AttemptReviewMark create(boolean confirm) {
        return service.create(UUID.randomUUID().toString(), command(confirm), "professor");
    }

    private AttemptReviewMarkService.CreateCommand command(boolean confirm) {
        return new AttemptReviewMarkService.CreateCommand("OTHER", "OBSERVATION",
                "The evidence needs a professor's explicit review.", List.of(), confirm);
    }

    private List<String> trail(AttemptReviewMark mark) {
        return jdbc.queryForList("SELECT to_state FROM attempt_review_mark_events WHERE mark_id = ?"
                + " ORDER BY event_id", String.class, mark.markId());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement
    static class Config {
        @Bean
        DataSource dataSource() {
            DriverManagerDataSource source = new DriverManagerDataSource(
                    POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
            Flyway.configure().dataSource(source).locations("classpath:db/migration").load().migrate();
            new JdbcTemplate(source).execute("ALTER TABLE attempt_review_mark_events ADD CONSTRAINT"
                    + " test_audit_failure CHECK (actor_id <> 'reject-audit')");
            return source;
        }

        @Bean
        JdbcTemplate jdbcTemplate(DataSource source) {
            return new JdbcTemplate(source);
        }

        @Bean
        DataSourceTransactionManager transactionManager(DataSource source) {
            return new DataSourceTransactionManager(source);
        }

        @Bean
        AttemptReviewMarkRepository repository(JdbcTemplate template) {
            return spy(new AttemptReviewMarkRepository(template));
        }

        @Bean
        AttemptReviewMarkService service(AttemptReviewMarkRepository marks) {
            return new AttemptReviewMarkService(marks);
        }
    }
}
