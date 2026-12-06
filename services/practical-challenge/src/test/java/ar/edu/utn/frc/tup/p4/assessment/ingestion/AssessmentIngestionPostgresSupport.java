package ar.edu.utn.frc.tup.p4.assessment.ingestion;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import ar.edu.utn.frc.tup.p4.assessment.contract.AssessmentEventHasher;
import ar.edu.utn.frc.tup.p4.support.DeviceKeyFixture;
import ar.edu.utn.frc.tup.p4.testsupport.SharedPostgresTestDatabase;

/**
 * Reusable PostgreSQL harness for the ingestion tests: migrate the real schema, expose the JDBC and
 * transaction handles, seed a paired session and reset the append-only evidence between tests.
 */
final class AssessmentIngestionPostgresSupport {

    /** UTC instant after the sessions created by the harness expire, in the far future. */
    private static final Instant TOKEN_EXPIRY = Instant.parse("2027-10-05T10:00:00Z");

    private AssessmentIngestionPostgresSupport() {
    }

    /**
     * Migrates the container with the real Flyway migrations.
     *
     * @param postgres running PostgreSQL container
     * @return the JDBC and transaction handles over its schema
     */
    static Harness migrate(SharedPostgresTestDatabase postgres) {
        DataSource dataSource = new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        return new Harness(new JdbcTemplate(dataSource),
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)));
    }

    /**
     * Inserts an ACTIVE session paired with the given device key.
     *
     * @param jdbc JDBC handle over the migrated schema
     * @param key device key the session is paired with
     * @return the new session id
     */
    static UUID pairedSession(JdbcTemplate jdbc, DeviceKeyFixture key) {
        UUID sessionId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO assessment_sessions (
                    session_id, attempt_id, student_id, device_key_id, device_public_key, install_id,
                    app_version, os, token_expires_at, scopes, state, liveness,
                    created_at, version, last_client_seq, last_client_hash, last_server_hash)
                VALUES (?, ?, ?, ?, ?, ?, '1.0', 'test', ?, 'INGEST', 'ACTIVE', 'ONLINE',
                    now(), 0, 0, ?, ?)
                """, sessionId, UUID.randomUUID().toString(), "student-" + sessionId, key.keyId(),
                key.spkiPublicKeyBase64(), UUID.randomUUID(), Timestamp.from(TOKEN_EXPIRY),
                AssessmentEventHasher.genesisHash(), AssessmentEventHasher.genesisHash());
        return sessionId;
    }

    /**
     * Empties the append-only evidence without firing the immutability triggers.
     *
     * @param jdbc JDBC handle over the migrated schema
     */
    static void truncateEvidence(JdbcTemplate jdbc) {
        jdbc.execute("TRUNCATE TABLE assessment_events, assessment_batches, assessment_sessions CASCADE");
    }

    /**
     * JDBC and transaction handles over a migrated container.
     *
     * @param jdbc JDBC operations
     * @param transactions transaction boundary
     */
    record Harness(JdbcTemplate jdbc, TransactionTemplate transactions) {
    }
}
