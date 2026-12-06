package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.entities.RepositoryNameReservationEntity;
import ar.edu.utn.frc.tup.p4.repositories.RepositoryNameReservationJpaRepository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
class AttemptNameReservationRecoveryTest {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    private static final Instant NOW = Instant.parse("2026-11-02T12:00:00Z");

    private static final Duration GRACE = Duration.ofMinutes(2);

    private static final Duration WINDOW = Duration.ofHours(24);

    @Autowired
    private RepositoryNameReservationJpaRepository reservations;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void releasesOnlyOldAttemptReservationsWhoseAttemptRowNeverMaterialized() {
        String challenge = seedChallenge();
        int ordinals = nextOrdinal();
        saveAttemptReservation("attempt-orphan", challenge, "name-orphan", ordinals);
        saveAttemptReservation("attempt-live", challenge, "name-live", ordinals + 1);
        saveTemplateReservation(challenge, "name-template");
        insertAttempt("attempt-live", challenge);
        age("attempt-orphan", Duration.ofMinutes(10));
        age("attempt-live", Duration.ofMinutes(10));
        ageTemplate("name-template", Duration.ofMinutes(10));

        int released = recovery().releaseOrphans(GRACE, WINDOW);

        assertThat(released).isEqualTo(1);
        assertThat(reservations.findById("name-orphan")).isEmpty();
        assertThat(reservations.findById("name-live")).isPresent();
        assertThat(reservations.findById("name-template")).as("a template name is never swept").isPresent();
    }

    @Test
    void keepsAnOrphanUntilTheGraceElapses() {
        String challenge = seedChallenge();
        saveAttemptReservation("attempt-young", challenge, "name-young", nextOrdinal());
        age("attempt-young", Duration.ofSeconds(29));

        assertThat(recovery().releaseOrphans(GRACE, WINDOW)).isZero();
        assertThat(reservations.findById("name-young")).isPresent();
    }

    @Test
    void keepsAnOrphanOlderThanTheWindowForAManualFollowUp() {
        String challenge = seedChallenge();
        saveAttemptReservation("attempt-ancient", challenge, "name-ancient", nextOrdinal());
        age("attempt-ancient", Duration.ofHours(30));

        assertThat(recovery().releaseOrphans(GRACE, WINDOW)).isZero();
        assertThat(reservations.findById("name-ancient")).isPresent();
    }

    @Test
    void rejectsAGraceBelowTheSafetyBound() {
        assertThatThrownBy(() -> recovery().releaseOrphans(Duration.ofSeconds(1), WINDOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PT30S");
    }

    @Test
    void rejectsANegativeGrace() {
        assertThatThrownBy(() -> recovery().releaseOrphans(Duration.ofMinutes(-1), WINDOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PT30S");
    }

    @Test
    void rejectsAWindowThatWouldReleaseNothing() {
        assertThatThrownBy(() -> recovery().releaseOrphans(GRACE, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("max age");
    }

    private AttemptNameReservationRecovery recovery() {
        return new AttemptNameReservationRecovery(reservations, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static int nextOrdinal() {
        return SEQUENCE.incrementAndGet();
    }

    private void saveAttemptReservation(String attemptId, String challenge, String name, int ordinal) {
        reservations.saveAndFlush(RepositoryNameReservationEntity.attempt(name, attemptId, challenge, "student-1",
                ordinal));
    }

    private void saveTemplateReservation(String challenge, String name) {
        reservations.saveAndFlush(RepositoryNameReservationEntity.template(name, challenge, "java-algorithms",
                "professor"));
    }

    private void insertAttempt(String attemptId, String challenge) {
        jdbc.update("insert into attempts (attempt_id, practical_challenge_id, creation_datetime, organization_id, "
                        + "provisioning_status, answer_source, grading_evaluator, llm_allowed, plan_owned, "
                        + "dispatch_pending, provisioning_attempts) "
                        + "values (?, ?, now(), '7e570000-0000-4000-8000-000000000001', 'PROVISIONING', 'GIT', "
                        + "'INTERNAL', false, false, false, 0)",
                attemptId, challenge);
    }

    private void age(String attemptId, Duration age) {
        jdbc.update("update repository_name_reservations set created_at = ? where owner_id = ?",
                Timestamp.from(NOW.minus(age)), attemptId);
    }

    private void ageTemplate(String canonicalName, Duration age) {
        jdbc.update("update repository_name_reservations set created_at = ? where canonical_repository_name = ?",
                Timestamp.from(NOW.minus(age)), canonicalName);
    }

    private String seedChallenge() {
        int sequence = SEQUENCE.incrementAndGet();
        String id = "challenge-" + sequence;
        jdbc.update("insert into languages (language_id, name) values (?, ?)", "lang-" + id, "JAVA-SVC-" + sequence);
        jdbc.update("insert into profiles (profile_id, name, language_id, version, is_active) "
                + "values (?, 'Java', ?, 1, true)", "profile-" + id, "lang-" + id);
        jdbc.update("insert into challenge_types (challenge_type_id, profile_id, modification_datetime, version, "
                        + "is_active, allow_multifile, frontend_kind) values (?, ?, now(), 1, true, false, 'NONE')",
                "type-" + id, "profile-" + id);
        jdbc.update("insert into practical_challenges (practical_challenge_id, challenge_id, challenge_type_id, "
                        + "statement, repository_url, repository_slug, user_creator_id, creation_datetime, version, "
                        + "provisioning_status, provisioning_attempts) "
                        + "values (?, ?, ?, 'statement', ?, ?, 'professor-1', now(), 1, 'READY', 0)",
                id, id, "type-" + id, "https://git.test/org/" + id, id);
        return id;
    }
}
