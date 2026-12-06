package ar.edu.utn.frc.tup.p4.assessment.review.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.review.domain.exception.ReviewCodeInvalidException;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The review code lifecycle and the archive row against the real schema. */
@DataJpaTest
@Import({ReviewSessionStore.class, ReviewSessionStoreTest.ClockConfig.class})
class ReviewSessionStoreTest {

    private static final String ATTEMPT = "attempt-1";
    private static final String TEACHER = "professor-1";
    private static final Instant NOW = Instant.parse("2026-10-21T12:00:00Z");

    @Autowired
    private ReviewSessionStore store;

    @Autowired
    private ReviewSessionJpaRepository sessions;

    @Autowired
    private ReviewArchiveJpaRepository archiveRows;

    @Autowired
    private ReviewArchiveRefJpaRepository archiveRefs;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void issuesOneLiveCodePerAttemptAndConsumesItOnce() {
        ReviewSessionEntity first = store.issue(ATTEMPT, TEACHER, "hash-one", NOW.plusSeconds(3600));
        ReviewSessionEntity second = store.issue(ATTEMPT, TEACHER, "hash-two", NOW.plusSeconds(3600));

        assertThat(store.isCodeLive("hash-one")).isFalse();
        assertThat(store.isCodeLive("hash-two")).isTrue();
        assertThat(first.getLiveAttemptId()).isNull();
        assertThat(second.getLiveAttemptId()).isEqualTo(ATTEMPT);
        assertThat(store.findLiveByCodeHash("hash-two")).contains(second);

        ReviewSessionEntity consumed = store.consumeWithArchive("hash-two", "token-hash", NOW.plusSeconds(7200),
                new ReviewSessionStore.ArchiveRow(ATTEMPT, "a".repeat(40), 2, new byte[] {1, 2, 3},
                        "f".repeat(64)));

        assertThat(consumed.getConsumedAt()).isEqualTo(NOW);
        assertThat(consumed.getTokenHash()).isEqualTo("token-hash");
        assertThat(store.isCodeLive("hash-two")).isFalse();
        assertThat(store.findLiveByCodeHash("hash-two")).isEmpty();
        assertThat(store.findByTokenHash("token-hash")).isPresent();
    }

    @Test
    void refusesAnExpiredOrUnknownCode() {
        store.issue(ATTEMPT, TEACHER, "expired", NOW.minusSeconds(1));

        assertThatThrownBy(() -> store.consumeWithArchive("expired", "token", NOW.plusSeconds(3600),
                new ReviewSessionStore.ArchiveRow(ATTEMPT, "a".repeat(40), 2, new byte[] {1}, "f".repeat(64))))
                .isInstanceOf(ReviewCodeInvalidException.class);
        assertThatThrownBy(() -> store.consumeWithArchive("unknown", "token", NOW.plusSeconds(3600),
                new ReviewSessionStore.ArchiveRow(ATTEMPT, "a".repeat(40), 2, new byte[] {1}, "f".repeat(64))))
                .isInstanceOf(ReviewCodeInvalidException.class);
        assertThat(store.findLiveByCodeHash("expired")).isEmpty();
    }

    @Test
    void storesTheArchiveWithTheConsumedCode() {
        ReviewSessionEntity session = store.issue(ATTEMPT, TEACHER, "hash", NOW.plusSeconds(3600));
        store.consumeWithArchive("hash", "token-hash", NOW.plusSeconds(7200),
                new ReviewSessionStore.ArchiveRow(ATTEMPT, "a".repeat(40), 2, new byte[] {1, 2, 3},
                        "f".repeat(64)));

        Optional<ReviewArchiveEntity> archive = store.archiveOf(session.getId());

        assertThat(archive).isPresent();
        assertThat(archive.orElseThrow().getArchive()).containsExactly(1, 2, 3);
        assertThat(archive.orElseThrow().getByteLength()).isEqualTo(3);
    }

    @Test
    void referencesAStoredArchiveInsteadOfCopyingItsBytes() {
        ReviewSessionEntity source = store.issue(ATTEMPT, TEACHER, "hash-source", NOW.plusSeconds(3600));
        store.consumeWithArchive("hash-source", "token-source", NOW.plusSeconds(7200),
                new ReviewSessionStore.ArchiveRow(ATTEMPT, "a".repeat(40), 3, new byte[] {1, 2, 3},
                        "f".repeat(64)));
        UUID sourceId = source.getId();
        // The stored ZIP is close to the retention cutoff; reusing it must move it forward.
        jdbc.update("update assessment_review_archives set created_at = ? where review_id = ?",
                java.sql.Timestamp.from(NOW.minusSeconds(13 * 24 * 3600)), sourceId);

        ReviewSessionEntity reused = store.issue(ATTEMPT, TEACHER, "hash-reused", NOW.plusSeconds(3600));
        store.consumeWithArchive("hash-reused", "token-reused", NOW.plusSeconds(7200),
                new ReviewSessionStore.ArchiveRow(ATTEMPT, "a".repeat(40), 3, new byte[] {1, 2, 3},
                        "f".repeat(64), sourceId));

        assertThat(archiveRows.count()).isEqualTo(1);
        assertThat(archiveRefs.count()).isEqualTo(1);
        assertThat(store.archiveOf(reused.getId())).isPresent();
        assertThat(store.archiveOf(reused.getId()).orElseThrow().getReviewId()).isEqualTo(sourceId);
        assertThat(archiveRows.findById(sourceId).orElseThrow().getCreatedAt()).isEqualTo(NOW);
    }

    @TestConfiguration
    static class ClockConfig {

        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }
}
