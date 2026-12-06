package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.services.OutboxRelayClusterLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * PostgreSQL advisory lock of the outbox relay (Task #14249, design KD2, KD3).
 * Each run takes a session lock with {@code pg_try_advisory_lock} on its own
 * connection, outside any transaction, so the relay keeps committing each row
 * in its own short transaction on other connections.
 *
 * <p>The lock is released with {@code pg_advisory_unlock} in {@code finally}.
 * If that fails, the connection is aborted instead of going back to the pool
 * with the lock still held: the backend goes away and PostgreSQL frees the
 * lock, as it does when an instance dies. Assumes a direct connection or a
 * pooler in session mode; a pooler in transaction mode breaks session
 * locks.</p>
 */
public class PostgresAdvisoryOutboxRelayLock implements OutboxRelayClusterLock {

    /**
     * The single advisory key of the outbox relay: GitHub #358 followed by
     * Task #14249. No other advisory lock in Mercado may use it.
     */
    public static final long RELAY_LOCK_KEY = 35_814_249L;

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(PostgresAdvisoryOutboxRelayLock.class);

    /**
     * Statement that tries the lock without waiting.
     */
    private static final String TRY_LOCK = "select pg_try_advisory_lock(?)";

    /**
     * Statement that releases the lock.
     */
    private static final String UNLOCK = "select pg_advisory_unlock(?)";

    /**
     * Pool the dedicated lock connection is borrowed from.
     */
    private final DataSource dataSource;

    /**
     * Builds the lock on the application's data source.
     *
     * @param source the PostgreSQL data source
     */
    public PostgresAdvisoryOutboxRelayLock(DataSource source) {
        this.dataSource = source;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    // close() and release() close or abort it on every path.
    @SuppressWarnings("PMD.CloseResource")
    public boolean runExclusively(Runnable run) {
        Connection connection = open();
        boolean locked;
        try {
            locked = query(connection, TRY_LOCK);
        } catch (SQLException ex) {
            close(connection);
            throw new IllegalStateException("Could not try the outbox relay lock: " + ex.getMessage(), ex);
        }
        if (!locked) {
            close(connection);
            return false;
        }
        try {
            run.run();
            return true;
        } finally {
            release(connection);
        }
    }

    /**
     * Borrows the dedicated connection of one run.
     *
     * @return an open connection
     */
    private Connection open() {
        try {
            return dataSource.getConnection();
        } catch (SQLException ex) {
            throw new IllegalStateException("Could not open the outbox relay lock connection: "
                    + ex.getMessage(), ex);
        }
    }

    /**
     * Runs one of the two lock statements with {@link #RELAY_LOCK_KEY}.
     *
     * @param connection the lock connection
     * @param sql {@link #TRY_LOCK} or {@link #UNLOCK}
     * @return the boolean PostgreSQL returned
     * @throws SQLException when the statement fails
     */
    private static boolean query(Connection connection, String sql) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setLong(1, RELAY_LOCK_KEY);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getBoolean(1);
            }
        }
    }

    /**
     * Releases the lock and returns the connection to the pool, or aborts the
     * connection when the lock could not be released.
     *
     * @param connection the connection holding the lock
     */
    private static void release(Connection connection) {
        boolean released;
        try {
            released = query(connection, UNLOCK);
        } catch (SQLException ex) {
            LOGGER.warn("Outbox relay lock release failed: {}", ex.getMessage(), ex);
            released = false;
        }
        if (released) {
            close(connection);
            return;
        }
        LOGGER.warn("Outbox relay lock not released; aborting its connection so PostgreSQL frees it");
        // Hikari only evicts an aborted proxy when it is closed. Without
        // this, the borrowed slot stays marked as in use until restart.
        try (connection) {
            connection.abort(Runnable::run);
        } catch (SQLException ex) {
            LOGGER.error("Could not abort or close the outbox relay lock connection: {}", ex.getMessage(), ex);
        }
    }

    /**
     * Returns the connection to the pool, logging a failure.
     *
     * @param connection the connection to close
     */
    private static void close(Connection connection) {
        try {
            connection.close();
        } catch (SQLException ex) {
            LOGGER.warn("Could not close the outbox relay lock connection: {}", ex.getMessage(), ex);
        }
    }
}
