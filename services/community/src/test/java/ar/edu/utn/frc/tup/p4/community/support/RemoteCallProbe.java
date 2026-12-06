package ar.edu.utn.frc.tup.p4.community.support;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import javax.sql.DataSource;
import org.mockito.stubbing.Answer;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Records, for the calls a test stubs with it, whether the request held a
 * database transaction (or, in the lock variant, a row lock) when the call was
 * made. A remote call made at that moment keeps the pooled connection and the
 * row locks for as long as the remote service takes to answer.
 */
public final class RemoteCallProbe {

    /** Tells whether the calling thread holds what the probe looks for. */
    private final BooleanSupplier holding;

    /** Names of the calls that ran while the request held it. */
    private final List<String> insideTransaction = new CopyOnWriteArrayList<>();

    /** Number of probed calls. */
    private final AtomicInteger calls = new AtomicInteger();

    /** Probe that flags the calls made with a transaction open on the calling thread. */
    public RemoteCallProbe() {
        this(TransactionSynchronizationManager::isActualTransactionActive);
    }

    private RemoteCallProbe(final BooleanSupplier holding) {
        this.holding = holding;
    }

    /**
     * Probe that flags the calls made while a row is locked by another connection. The check asks
     * for the row with {@code FOR UPDATE NOWAIT} on its own connection, so it fails only while the
     * request holds the row lock.
     * @param dataSource data source the request uses; the check opens its own connection
     * @param table table of the row
     * @param id identifier of the row
     * @return the probe
     */
    public static RemoteCallProbe holdingRowLock(final DataSource dataSource, final String table, final UUID id) {
        return new RemoteCallProbe(() -> {
            // A raw connection: JdbcTemplate would reuse the one bound to the transaction of the request.
            try (Connection connection = dataSource.getConnection();
                    PreparedStatement lock = connection.prepareStatement(
                            "SELECT 1 FROM " + table + " WHERE id = ? FOR UPDATE NOWAIT")) {
                lock.setObject(1, id);
                lock.execute();
                return false;
            } catch (SQLException locked) {
                return true;
            }
        });
    }

    /**
     * Builds an answer that records the transaction state and returns a fixed value.
     * @param name label of the probed call, reported when it ran inside a transaction
     * @param value value the stubbed call returns
     * @param <T> type of the stubbed call
     * @return the answer to pass to {@code thenAnswer}
     */
    public <T> Answer<T> returning(final String name, final T value) {
        return invocation -> {
            record(name);
            return value;
        };
    }

    /**
     * Builds an answer for {@code CohortMembershipPort.findRole} that records the
     * transaction state and returns the role of the asked user.
     * @param roles role by user id; users that are absent have no membership
     * @return the answer to pass to {@code thenAnswer}
     */
    public Answer<Optional<String>> membership(final Map<UUID, String> roles) {
        return invocation -> {
            record("findRole");
            return Optional.ofNullable(roles.get(invocation.<UUID>getArgument(1)));
        };
    }

    /**
     * Number of probed calls made so far.
     * @return the call count
     */
    public int calls() {
        return calls.get();
    }

    /**
     * Calls made while the request held a transaction or a lock.
     * @return the labels of those calls, empty when there were none
     */
    public List<String> insideTransaction() {
        return List.copyOf(insideTransaction);
    }

    private void record(final String name) {
        calls.incrementAndGet();
        if (holding.getAsBoolean()) {
            insideTransaction.add(name);
        }
    }
}
