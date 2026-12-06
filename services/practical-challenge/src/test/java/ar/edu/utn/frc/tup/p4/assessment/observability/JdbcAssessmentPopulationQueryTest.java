package ar.edu.utn.frc.tup.p4.assessment.observability;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.assertThat;

class JdbcAssessmentPopulationQueryTest {
    /** Deterministic observation time and age reference. */
    private static final Instant NOW = Instant.parse("2026-10-14T12:00:00Z");
    /** Isolated database handle. */
    private JdbcTemplate jdbc;
    /** Read-only aggregate adapter under test. */
    private JdbcAssessmentPopulationQuery query;

    @BeforeEach
    void database() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1", "sa", ""));
        jdbc.execute("CREATE TABLE assessment_sessions (state VARCHAR, liveness VARCHAR, "
                + "last_signal_at TIMESTAMP WITH TIME ZONE, created_at TIMESTAMP WITH TIME ZONE)");
        jdbc.execute("CREATE TABLE attempts (dispatch_pending BOOLEAN, submitted_sha VARCHAR, "
                + "submission_datetime TIMESTAMP WITH TIME ZONE, frozen_recorded_at TIMESTAMP WITH TIME ZONE)");
        query = new JdbcAssessmentPopulationQuery(jdbc);
    }

    @Test
    void countsOnlyActiveOnlineAndAllSilentIncludingOfflineAndNeverSignalled() {
        session("ACTIVE", "ONLINE", NOW.minusSeconds(10), NOW.minusSeconds(120));
        session("ACTIVE", "ONLINE", NOW.minusSeconds(61), NOW.minusSeconds(120));
        session("ACTIVE", "OFFLINE", NOW.minusSeconds(61), NOW.minusSeconds(120));
        session("ACTIVE", "OFFLINE", null, NOW.minusSeconds(61));
        session("ACTIVE", "ONLINE", null, NOW.minusSeconds(10));
        session("ACTIVE", "ONLINE", NOW.minusSeconds(60), NOW.minusSeconds(120));
        session("ENDED", "ONLINE", NOW.minusSeconds(120), NOW.minusSeconds(120));
        session("REVOKED", "ONLINE", null, NOW.minusSeconds(120));
        AssessmentPopulationSnapshot sample = read();
        assertThat(sample.active()).isEqualTo(6);
        assertThat(sample.online()).isEqualTo(4);
        assertThat(sample.silent()).isEqualTo(3);
        assertThat(sample.pending()).isZero();
        assertThat(sample.oldestAgeSeconds()).isZero();
        assertThat(sample.lastSuccessSeconds()).isEqualTo(NOW.getEpochSecond());
    }

    @Test
    void countsEveryPendingIncludingOldIncompleteInvalidAndFutureMetadata() {
        pending(true, "a".repeat(40), NOW.minusSeconds(3600));
        pending(true, "b".repeat(40), NOW.minusSeconds(600));
        pending(true, "C".repeat(40), NOW.minusSeconds(10));
        pending(true, null, NOW.minusSeconds(7200));
        pending(true, "", NOW.minusSeconds(7200));
        pending(true, "a".repeat(40), null);
        pending(true, "g".repeat(40), NOW.minusSeconds(7200));
        pending(true, "a".repeat(40), NOW.plusSeconds(10));
        pending(false, "a".repeat(40), NOW.minusSeconds(7200));
        AssessmentPopulationSnapshot sample = read();
        assertThat(sample.pending()).isEqualTo(8);
        assertThat(sample.invalidMetadata()).isEqualTo(5);
        assertThat(sample.overdue()).isEqualTo(1);
        assertThat(sample.oldestAgeSeconds()).isEqualTo(3600);
    }

    @Test
    void distinguishesEmptyBacklogFromBacklogWithNoValidAge() {
        assertThat(read().oldestAgeSeconds()).isZero();
        pending(true, null, null);
        AssessmentPopulationSnapshot sample = read();
        assertThat(sample.pending()).isEqualTo(1);
        assertThat(sample.invalidMetadata()).isEqualTo(1);
        assertThat(sample.oldestAgeSeconds()).isNaN();
        assertThat(sample.overdue()).isZero();
    }

    @Test
    void aDeadlineFreezeMadeLateIsAgedFromTheInstantItWasMadeNotFromItsSubmission() {
        jdbc.update("INSERT INTO attempts VALUES (?, ?, ?, ?)", true, "a".repeat(40),
                timestamp(NOW.minusSeconds(7200)), timestamp(NOW.minusSeconds(30)));
        AssessmentPopulationSnapshot sample = read();
        assertThat(sample.overdue()).isZero();
        assertThat(sample.oldestAgeSeconds()).isEqualTo(30);
    }

    private AssessmentPopulationSnapshot read() {
        return query.read(NOW, NOW.minusSeconds(60), NOW.minusSeconds(600));
    }

    private void session(String state, String liveness, Instant signal, Instant created) {
        jdbc.update("INSERT INTO assessment_sessions VALUES (?, ?, ?, ?)", state, liveness, timestamp(signal), timestamp(created));
    }

    private void pending(boolean pending, String sha, Instant frozen) {
        jdbc.update("INSERT INTO attempts VALUES (?, ?, ?, NULL)", pending, sha, timestamp(frozen));
    }

    private Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }
}
