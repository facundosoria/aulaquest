package ar.edu.utn.frc.tup.p4.repositories;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Applies all migrations to an empty database and checks required tenant columns have no defaults.
 * Volumes start empty, so the organization migrations do not need to copy or transform old rows.
 * {@code disabledWithoutDocker = true}: skipped, not failed, without a Docker daemon.
 */
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("organization migrations on an empty database")
class OrganizationMigrationPostgresTest {

    private static final String[] ORGANIZATION_TABLES = {"course_catalog_offers", "orders", "auctions",
        "auction_bids", "goal", "goal_contribution", "goal_contribution_request", "goal_notification",
        "outbox_events", "chests", "chest_rewards", "auction_bid_attempts", "auction_bid_revisions",
        "auction_bid_exclusions", "auction_winner_resolutions", "auction_winner_candidates",
        "auction_settlement_steps", "auction_hold_release_observations", "auction_settlement_admin_actions",
        "chest_order_draws", "auction_notices"};

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrateEmptyDatabase() {
        POSTGRES.start();
        jdbc = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword()));
        Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .load()
                .migrate();
    }

    @Test
    @DisplayName("V31 and V32 are applied to an empty schema")
    void organizationMigrationsAreApplied() {
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version in ('31', '32') and success", Integer.class))
                .isEqualTo(2);
        for (String table : ORGANIZATION_TABLES) {
            assertThat(jdbc.queryForObject("select count(*) from " + table, Integer.class)).as(table).isZero();
        }
        assertThat(jdbc.queryForObject("select count(*) from processed_events", Integer.class)).isZero();
    }

    @Test
    @DisplayName("tenant organization columns are born NOT NULL without defaults")
    void organizationColumnsAreRequiredAndHaveNoDefault() {
        for (String table : ORGANIZATION_TABLES) {
            String columnState = jdbc.queryForObject("""
                    select data_type || ':' || is_nullable || ':' || coalesce(column_default, 'none')
                    from information_schema.columns
                    where table_schema = 'public' and table_name = ? and column_name = 'organization_id'
                    """, String.class, table);
            assertThat(columnState).as(table).isEqualTo(
                    "outbox_events".equals(table) ? "uuid:YES:none" : "uuid:NO:none");
        }
        for (String column : new String[] {"organization_id", "consumer"}) {
            assertThat(jdbc.queryForObject("""
                    select is_nullable || ':' || coalesce(column_default, 'none')
                    from information_schema.columns
                    where table_schema = 'public' and table_name = 'processed_events' and column_name = ?
                    """, String.class, column)).as(column).isEqualTo("NO:none");
        }
    }

    @Test
    @DisplayName("rows cannot be inserted without an organization")
    void tenantInsertWithoutOrganizationFails() {
        assertThatThrownBy(() -> jdbc.update("""
                insert into course_catalog_offers (course_id, template_id, item_type, custom_name, coin_price,
                    active, deleted, created_at, updated_at)
                values ('pg-course', 'tpl-shield-base', 'SHIELD', 'No org', 100, true, false, now(), now())
                """))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("only a parameter catalog outbox row can omit its organization")
    void globalOutboxRowIsRestrictedToParameterCatalog() {
        String insert = """
                insert into outbox_events (id, aggregate_type, aggregate_id, topic, event_type, payload,
                    created_at, processed)
                values (?, ?, 0, 'market.events', 'PARAMETER_CATALOG_DECLARED', '{}', now(), false)
                """;
        assertThatThrownBy(() -> jdbc.update(insert, UUID.randomUUID(), "ORDER"))
                .isInstanceOf(DataIntegrityViolationException.class);
        UUID globalEventId = UUID.randomUUID();
        try {
            assertThat(jdbc.update(insert, globalEventId, "PARAMETER_CATALOG")).isEqualTo(1);
        } finally {
            // The schema is shared by every test of this class; organizationMigrationsAreApplied expects it empty.
            jdbc.update("delete from outbox_events where id = ?", globalEventId);
        }
    }

    @Test
    @DisplayName("processed events require both organization and consumer")
    void processedEventInsertWithoutOrganizationOrConsumerFails() {
        UUID eventId = UUID.randomUUID();
        assertThatThrownBy(() -> jdbc.update("""
                insert into processed_events (consumer, event_id, event_type, processed_at)
                values ('accounting-events', ?, 'HOLD_CREATED', now())
                """, eventId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                insert into processed_events (organization_id, event_id, event_type, processed_at)
                values (?::uuid, ?, 'HOLD_CREATED', now())
                """, ORG_A, eventId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("platform templates remain global")
    void templatesHaveNoOrganization() {
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_schema = 'public' and table_name = 'item_base_templates'
                  and column_name = 'organization_id'
                """, Integer.class)).isZero();
    }
}
