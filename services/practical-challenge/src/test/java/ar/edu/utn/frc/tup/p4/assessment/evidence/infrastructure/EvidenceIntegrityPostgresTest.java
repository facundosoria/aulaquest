package ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure;

import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.junit.jupiter.Testcontainers;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.CursorPosition;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * TML-024, TML-023 and 6416 on real PostgreSQL: the chain verdict is derived from the stored
 * hash links (a seq jump is a gap, never a break), a 20.000-event attempt walks page by page
 * without losing or repeating an item, and the read audit only grows.
 */
@Testcontainers(disabledWithoutDocker = true)
class EvidenceIntegrityPostgresTest {

    private static final String GENESIS_HASH = "0".repeat(64);
    private static final Timestamp SERVER_TS = Timestamp.from(Instant.parse("2026-10-05T10:00:00Z"));
    private static final Timestamp CLIENT_TS = Timestamp.from(Instant.parse("2026-10-05T09:59:00Z"));
    private static final int PAGE_SIZE = 500;

    private static final SharedPostgresTestDatabase POSTGRES =
            SharedPostgresTestDatabase.forTestClass(EvidenceIntegrityPostgresTest.class);

    private static JdbcTemplate jdbc;
    private static AssessmentEventReadRepository repository;

    @BeforeAll
    static void migratePostgres() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
        repository = new AssessmentEventReadRepository(jdbc);
    }

    @Test
    void reportsOnlyTheSessionWithABrokenContiguousLink() {
        String attemptId = UUID.randomUUID().toString();
        UUID intact = pairedSession(attemptId);
        UUID broken = pairedSession(attemptId);
        UUID gapped = pairedSession(attemptId);
        seedEvents(intact, LongStream.rangeClosed(1, 3).boxed().toList(), Set.of());
        seedEvents(broken, LongStream.rangeClosed(1, 3).boxed().toList(), Set.of(2L));
        seedEvents(gapped, List.of(1L, 2L, 4L), Set.of());

        assertThat(repository.findBrokenChainLinks(attemptId)).hasSize(1)
                .allSatisfy(link -> {
                    assertThat(link.sessionId()).isEqualTo(broken);
                    assertThat(link.seq()).isEqualTo(2L);
                });
    }

    @Test
    void walksTwentyThousandEventsWithoutLosingOrRepeatingAnItem() {
        String attemptId = UUID.randomUUID().toString();
        UUID sessionId = pairedSession(attemptId);
        int total = 20_000;
        seedEvents(sessionId, LongStream.rangeClosed(1, total).boxed().toList(), Set.of());

        assertThat(repository.findBrokenChainLinks(attemptId)).isEmpty();
        assertThat(repository.findProjectionFacts(attemptId)).hasSize(total);

        Set<UUID> seen = new HashSet<>();
        List<AssessmentEventReadRepository.StoredEvent> rows = repository.findFirstPage(attemptId, null, PAGE_SIZE);
        while (!rows.isEmpty()) {
            for (AssessmentEventReadRepository.StoredEvent row : rows) {
                assertThat(seen.add(row.eventId())).isTrue();
            }
            AssessmentEventReadRepository.StoredEvent last = rows.get(rows.size() - 1);
            rows = repository.findNextPage(attemptId, null,
                    new CursorPosition(last.serverTs(), last.seq(), last.stream(), last.eventId()), PAGE_SIZE);
        }

        assertThat(seen).hasSize(total);
    }

    @Test
    void appendsEvidenceReadsAndRejectsTheirMutation() {
        EvidenceAccessAuditRepository audit = new EvidenceAccessAuditRepository(jdbc);
        String attemptId = UUID.randomUUID().toString();
        audit.append(new EvidenceAccessAuditRepository.AuditRecord(attemptId, "prof-1", "ROLE_PROFESSOR",
                "SUMMARY", "GRANTED", null, 3, Instant.parse("2026-10-05T10:00:00Z"), "10.0.0.1"));
        audit.append(new EvidenceAccessAuditRepository.AuditRecord(attemptId, "prof-1", "ROLE_PROFESSOR",
                "TUTOR_INTERACTIONS", "GRANTED", null, 1,
                Instant.parse("2026-10-05T10:01:00Z"), "10.0.0.1"));

        assertThat(jdbc.queryForList("SELECT action FROM evidence_access_audit WHERE attempt_id = ?",
                String.class, attemptId)).containsExactlyInAnyOrder("SUMMARY", "TUTOR_INTERACTIONS");
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE evidence_access_audit SET actor_id = 'x' WHERE attempt_id = ?", attemptId))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> jdbc.update(
                "DELETE FROM evidence_access_audit WHERE attempt_id = ?", attemptId))
                .isInstanceOf(RuntimeException.class);
    }

    @Test
    void readsThePayloadOfItsOwnAttemptAndNeverOfAnother() {
        String attemptId = UUID.randomUUID().toString();
        UUID sessionId = pairedSession(attemptId);
        seedEvents(sessionId, List.of(1L), Set.of());
        UUID eventId = jdbc.queryForObject("SELECT event_id FROM assessment_events WHERE session_id = ?",
                UUID.class, sessionId);

        assertThat(repository.findPayloadByEvent(attemptId, eventId)).contains("{}");
        assertThat(repository.findPayloadByEvent(UUID.randomUUID().toString(), eventId)).isEmpty();
    }

    private UUID pairedSession(String attemptId) {
        UUID sessionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO assessment_sessions (
                    session_id, attempt_id, student_id, device_key_id, device_public_key, install_id,
                    app_version, os, token_expires_at, scopes, state, liveness,
                    created_at, version, last_client_seq, last_client_hash, last_server_hash)
                VALUES (?, ?, ?, ?, ?, ?, '1.0', 'test', ?, 'INGEST', 'ACTIVE', 'ONLINE',
                    now(), 0, 0, ?, ?)
                """, sessionId, attemptId, "student-" + sessionId, "key-" + sessionId,
                "F23uIo1343BJobdLoxZnqqO0TMrJOiF1lpNjQCf4zqk=", UUID.randomUUID(),
                Timestamp.from(Instant.parse("2027-10-05T10:00:00Z")),
                GENESIS_HASH, GENESIS_HASH);
        return sessionId;
    }

    private void seedEvents(UUID sessionId, List<Long> seqs, Set<Long> brokenLinks) {
        List<Object[]> batch = new ArrayList<>();
        for (long seq : seqs) {
            String hash = hashOf(seq);
            String prevHash = brokenLinks.contains(seq) ? "f".repeat(64)
                    : (seq == 1L ? GENESIS_HASH : hashOf(seq - 1));
            batch.add(new Object[] {UUID.randomUUID(), sessionId, seq, CLIENT_TS, SERVER_TS,
                    hash, prevHash, hash});
        }
        jdbc.batchUpdate("""
                INSERT INTO assessment_events (event_id, session_id, stream, seq, client_ts, server_ts,
                    event_type, type_version, payload, payload_canonical, payload_hash, prev_hash,
                    event_hash, source, confidence)
                VALUES (?, ?, 'CLIENT', ?, ?, ?, 'HEARTBEAT', 1, '{}'::jsonb, '{}', ?, ?, ?, 'AGENT',
                    'CLIENT_REPORTED')
                """, batch);
    }

    private String hashOf(long seq) {
        return String.format("%064x", seq);
    }
}
