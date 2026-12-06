package ar.edu.utn.frc.tup.p4.assessment.session.infrastructure;

import ar.edu.utn.frc.tup.p4.assessment.session.application.DeadlineSweepLock;

import org.springframework.stereotype.Component;

import javax.sql.DataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Holds the deadline sweep with a PostgreSQL transaction-level advisory lock, so exactly one
 * backend instance sweeps at a time (SES-016). The lock lives on a connection of its own for the
 * whole sweep and is released by the end of that transaction, so it cannot leak into the pool.
 * On any other database (H2 in dev and tests) there is a single instance, and the lock degrades
 * to an in-process one.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class DatabaseDeadlineSweepLock implements DeadlineSweepLock {

    /** Key of the advisory lock, shared by every instance of the service. */
    static final long LOCK_KEY = 0x5E5015DEAD119E00L;

    /** Name PostgreSQL reports as its product. */
    private static final String POSTGRES = "PostgreSQL";

    /** Takes the advisory lock without waiting. */
    private static final String TRY_LOCK = "SELECT pg_try_advisory_xact_lock(?)";

    /** Guards the sweep inside this instance. */
    private final ReentrantLock local = new ReentrantLock();

    /** Where the connection of the lock comes from. */
    private final DataSource dataSource;

    /**
     * Creates the lock.
     * @param source where the connection of the lock comes from
     */
    public DatabaseDeadlineSweepLock(DataSource source) {
        this.dataSource = source;
    }

    @Override
    public boolean runExclusive(Runnable work) {
        if (local.isHeldByCurrentThread() || !local.tryLock()) {
            return false;
        }
        try (Connection connection = dataSource.getConnection()) {
            return runHolding(connection, work);
        } catch (SQLException failure) {
            throw new IllegalStateException("The deadline sweep lock could not be taken", failure);
        } finally {
            local.unlock();
        }
    }

    private boolean runHolding(Connection connection, Runnable work) throws SQLException {
        if (!POSTGRES.equals(connection.getMetaData().getDatabaseProductName())) {
            work.run();
            return true;
        }
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            if (!tryAdvisoryLock(connection)) {
                return false;
            }
            work.run();
            return true;
        } finally {
            connection.rollback();
            connection.setAutoCommit(autoCommit);
        }
    }

    private static boolean tryAdvisoryLock(Connection connection) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(TRY_LOCK)) {
            statement.setLong(1, LOCK_KEY);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        }
    }
}
