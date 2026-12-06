package ar.edu.utn.frc.tup.p4.support;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Assertions about statements PostgreSQL must reject, for tests that run inside one transaction. */
public final class PostgresRejections {

    private PostgresRejections() {
    }

    /**
     * Proves a statement is rejected by the named unique index. PostgreSQL aborts the whole transaction after a
     * failed statement, so the statement runs under a savepoint that is rolled back, keeping the transaction usable
     * for the next assertion. The failure must name the index, so another constraint cannot pass for it.
     *
     * @param jdbc template bound to the test transaction
     * @param index name of the unique index that must reject the statement
     * @param statement the statement expected to violate it
     */
    public static void assertRejectedBy(JdbcTemplate jdbc, String index, Runnable statement) {
        jdbc.execute("savepoint expected_rejection");
        assertThatThrownBy(statement::run).isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(ex -> assertThat(((Throwable) ex).getCause().getMessage()).contains("\"" + index + "\""));
        jdbc.execute("rollback to savepoint expected_rejection");
    }
}
