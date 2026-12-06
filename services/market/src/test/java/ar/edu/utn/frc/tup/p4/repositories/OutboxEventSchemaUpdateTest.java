package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.entities.OutboxEventEntity;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves that {@code ddl-auto=update} can add the retry columns of
 * {@link OutboxEventEntity} (US-5219 T06) to an {@code outbox_events} table
 * that already holds rows. It creates the table as it was before the change,
 * inserts rows, boots Hibernate with {@code hbm2ddl.auto=update} (the setting
 * of a dev stack on a persistent database; prod uses Flyway since US-9727) and reads the rows
 * and the column definitions back. It runs on the H2 of the tests; the
 * PostgreSQL of the compose stacks is not available here.
 */
class OutboxEventSchemaUpdateTest {

    private static final String URL = "jdbc:h2:mem:outbox_schema_update;DB_CLOSE_DELAY=-1";

    private static final String OLD_TABLE = "create table outbox_events ("
            + "id uuid not null primary key, "
            + "aggregate_type varchar(30) not null, "
            + "aggregate_id bigint not null, "
            + "message_key varchar(100), "
            + "topic varchar(100) not null, "
            + "event_type varchar(60) not null, "
            + "payload clob not null, "
            + "created_at timestamp(6) with time zone not null, "
            + "processed boolean not null)";

    private static final String OLD_ROW = "insert into outbox_events "
            + "(id, aggregate_type, aggregate_id, topic, event_type, payload, created_at, processed) values "
            + "('%s', 'ORDER', 1, 'accounting.events', 'HOLD_CREATE_REQUESTED', '{}', "
            + "TIMESTAMP WITH TIME ZONE '2026-10-01 12:00:00+00', %s)";

    @Test
    @DisplayName("ddl-auto=update adds attempts and failed with their defaults to a table that already has rows")
    void schemaUpdate_shouldAddRetryColumns_toTableWithExistingRows() throws Exception {
        try (Connection connection = DriverManager.getConnection(URL, "sa", "");
                Statement statement = connection.createStatement()) {
            statement.execute(OLD_TABLE);
            statement.execute(String.format(OLD_ROW, "00000000-0000-0000-0000-000000000001", "false"));
            statement.execute(String.format(OLD_ROW, "00000000-0000-0000-0000-000000000002", "true"));

            updateSchemaLikeDdlAutoUpdate();

            try (ResultSet rows = statement.executeQuery(
                    "select id, attempts, next_attempt_at, failed, processed from outbox_events order by id")) {
                assertThat(rows.next()).isTrue();
                assertRetryColumnsAtTheirDefaults(rows, false);
                assertThat(rows.next()).isTrue();
                assertRetryColumnsAtTheirDefaults(rows, true);
                assertThat(rows.next()).isFalse();
            }
            assertColumn(statement, "ATTEMPTS", "NO", "0");
            assertColumn(statement, "FAILED", "NO", "FALSE");
            assertColumn(statement, "NEXT_ATTEMPT_AT", "YES", null);
        }
    }

    private void assertRetryColumnsAtTheirDefaults(ResultSet rows, boolean processed) throws SQLException {
        assertThat(rows.getInt("attempts")).isZero();
        assertThat(rows.getObject("next_attempt_at")).isNull();
        assertThat(rows.getBoolean("failed")).isFalse();
        assertThat(rows.getBoolean("processed")).isEqualTo(processed);
    }

    private void assertColumn(Statement statement, String column, String nullable, String columnDefault)
            throws SQLException {
        try (ResultSet info = statement.executeQuery("select is_nullable, column_default "
                + "from information_schema.columns where table_name = 'OUTBOX_EVENTS' and column_name = '"
                + column + "'")) {
            assertThat(info.next()).as(column + " exists").isTrue();
            assertThat(info.getString("is_nullable")).as(column + " nullable").isEqualTo(nullable);
            assertThat(info.getString("column_default")).as(column + " default").isEqualTo(columnDefault);
        }
    }

    private void updateSchemaLikeDdlAutoUpdate() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.url", URL)
                .applySetting("hibernate.connection.username", "sa")
                .applySetting("hibernate.connection.password", "")
                .applySetting("hibernate.hbm2ddl.auto", "update")
                .build();
        try (SessionFactory sessionFactory = new MetadataSources(registry)
                .addAnnotatedClass(OutboxEventEntity.class)
                .buildMetadata()
                .buildSessionFactory()) {
            assertThat(sessionFactory.isOpen()).isTrue();
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
