package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.models.enums.ItemType;
import ar.edu.utn.frc.tup.p4.models.enums.LifeCreditRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderCancellationReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderRejectionReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderReviewReason;
import ar.edu.utn.frc.tup.p4.models.enums.OrderSettlementMark;
import ar.edu.utn.frc.tup.p4.models.enums.OrderStatus;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Arrays;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every value Mercado writes to an order column guarded by a check must be accepted by the migrated schema.
 * H2 builds its schema from the entities, so only Postgres catches a check that lags behind its enum.
 */
@Testcontainers(disabledWithoutDocker = true)
class OrderEnumChecksMigrationPostgresTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static Stream<Arguments> guardedColumns() {
        return Stream.of(
                Arguments.of("orders_status_check", names(OrderStatus.values())),
                Arguments.of("orders_rejection_reason_check", names(OrderRejectionReason.values())),
                Arguments.of("orders_cancellation_reason_check", names(OrderCancellationReason.values())),
                Arguments.of("orders_item_type_check", names(ItemType.values())),
                Arguments.of("orders_uncredited_reason_check", names(LifeCreditRejectionReason.values())),
                Arguments.of("orders_review_reason_check", names(OrderReviewReason.values())),
                Arguments.of("orders_settlement_mark_check", names(OrderSettlementMark.values())));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("guardedColumns")
    void check_should_acceptEveryEnumValue(String constraint, String[] values) {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration").load().migrate();
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));

        String definition = jdbc.queryForObject(
                "select pg_get_constraintdef(oid) from pg_constraint where conname = ?", String.class, constraint);

        assertThat(definition).contains(Arrays.stream(values).map(value -> "'" + value + "'").toList());
    }

    private static String[] names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toArray(String[]::new);
    }
}
