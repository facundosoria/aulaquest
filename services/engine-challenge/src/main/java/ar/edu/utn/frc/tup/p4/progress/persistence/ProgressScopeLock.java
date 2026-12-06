package ar.edu.utn.frc.tup.p4.progress.persistence;

import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.stereotype.Component;

/**
 * Serializes the writers of one progress projection (student, challenge and course): closures,
 * rectifications and query refreshes. The lock is transactional, so it needs no projection row.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ProgressScopeLock {
    /** PostgreSQL transaction-scoped advisory lock, released on commit or rollback. */
    private static final String LOCK_SQL = "SELECT 1 FROM pg_advisory_xact_lock(?1)";

    /** Current transaction's persistence context. */
    private final EntityManager entityManager;
    /** Whether advisory locks exist; resolved at startup so no transaction borrows a second connection. */
    private final boolean postgres;

    /** @param manager current transaction's persistence context
     * @param source application data source */
    public ProgressScopeLock(EntityManager manager, DataSource source) {
        entityManager = manager;
        try (Connection connection = source.getConnection()) {
            postgres = "PostgreSQL".equalsIgnoreCase(connection.getMetaData().getDatabaseProductName());
        } catch (SQLException exception) {
            throw new IllegalStateException("Cannot resolve the database product", exception);
        }
    }

    /**
     * Blocks until no other transaction holds the same projection scope. Must run inside a
     * transaction and before reading the attempt history the projection is calculated from.
     *
     * @param studentId student of the projection
     * @param challengeId challenge of the projection
     * @param courseId course of the projection
     */
    public void lock(UUID studentId, UUID challengeId, UUID courseId) {
        // shortcut: H2 has no advisory locks, so the H2 suites run unlocked; PostgreSQL suites cover races.
        if (!postgres) {
            return;
        }
        String scope = studentId + ":" + challengeId + ":" + courseId;
        long key = UUID.nameUUIDFromBytes(scope.getBytes(StandardCharsets.UTF_8)).getMostSignificantBits();
        entityManager.createNativeQuery(LOCK_SQL).setParameter(1, key).getSingleResult();
    }
}
