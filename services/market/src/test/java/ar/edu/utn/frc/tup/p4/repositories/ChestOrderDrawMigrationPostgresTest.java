package ar.edu.utn.frc.tup.p4.repositories;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Runs chest order draw persistence tests on the production Flyway schema
 * (V23) with Hibernate schema validation enabled (US-12004 T01 / Task #12016).
 */
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DisplayName("Chest order draw persistence on the production Flyway schema")
class ChestOrderDrawMigrationPostgresTest extends ChestOrderDrawRepositoryTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Configures the production Flyway migration with Hibernate validation.
     *
     * @param registry dynamic test property registry
     */
    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        registry.add("spring.flyway.enabled", () -> "true");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.jpa.defer-datasource-initialization", () -> "false");
    }

    @Test
    void migration_should_applyV23_and_exposeNewColumns() {
        assertThat(jdbc.queryForList(
                "select version from flyway_schema_history where success order by installed_rank", String.class))
                .contains("23");

        assertThat(column("orders", "order_kind")).isEqualTo("character varying:NO");
        assertThat(column("orders", "chest_id")).isEqualTo("bigint:YES");
        assertThat(column("orders", "offer_id")).isEqualTo("bigint:YES");

        assertThat(column("chest_order_draws", "id")).isEqualTo("bigint:NO");
        assertThat(column("chest_order_draws", "order_id")).isEqualTo("bigint:NO");
        assertThat(column("chest_order_draws", "chest_id")).isEqualTo("bigint:NO");
        assertThat(column("chest_order_draws", "reward_id")).isEqualTo("bigint:NO");
        assertThat(column("chest_order_draws", "chest_name")).isEqualTo("character varying:NO");
        assertThat(column("chest_order_draws", "reward_name")).isEqualTo("character varying:NO");
        assertThat(column("chest_order_draws", "rarity")).isEqualTo("character varying:NO");
    }

    @Test
    void migration_should_createExpectedIndexes() {
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes
                where schemaname = 'public' and tablename = 'orders'
                  and indexname = 'idx_orders_chest_student_limit'
                """, String.class))
                .contains("(chest_id, student_id, status, deleted, created_at)");

        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes
                where schemaname = 'public' and tablename = 'chest_order_draws'
                  and indexname = 'idx_chest_order_draw_chest'
                """, String.class))
                .contains("(chest_id)");
    }

    @Test
    void orders_schema_should_reject_invalidOrderKind() {
        assertThatThrownBy(() -> jdbc.update("""
                insert into orders (organization_id, student_id, course_id, offer_id, applied_price, status,
                    idempotency_key, deleted, version, created_at, updated_at, order_kind)
                values (?::uuid, 'student-1', 'cohort-1', 1, 100, 'CREATED', 'k-inv', false, 0, now(), now(), 'INVALID')
                """, ORG_A))
                .isInstanceOf(DataIntegrityViolationException.class)
                .satisfies(ex -> assertThat(ex.getMessage())
                        .containsAnyOf("chk_orders_order_kind", "chk_orders_kind_consistency"));
    }

    @Test
    void orders_schema_should_enforceKindConsistency_whenDirectOrderLacksOffer() {
        assertThatThrownBy(() -> jdbc.update("""
                insert into orders (organization_id, student_id, course_id, offer_id, applied_price, status,
                    idempotency_key, deleted, version, created_at, updated_at, order_kind)
                values (?::uuid, 'student-1', 'cohort-1', null, 100, 'CREATED', 'k-dir-null', false, 0, now(), now(), 'DIRECT')
                """, ORG_A))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_orders_kind_consistency");
    }

    @Test
    void orders_schema_should_enforceKindConsistency_whenChestOrderLacksChest() {
        assertThatThrownBy(() -> jdbc.update("""
                insert into orders (organization_id, student_id, course_id, chest_id, applied_price, status,
                    idempotency_key, deleted, version, created_at, updated_at, order_kind)
                values (?::uuid, 'student-1', 'cohort-1', null, 100, 'CREATED', 'k-chest-null', false, 0, now(), now(), 'CHEST')
                """, ORG_A))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_orders_kind_consistency");
    }

    @Test
    void draw_schema_should_enforceForeignKeys_and_rarityCheck() {
        assertThatThrownBy(() -> jdbc.update("""
                insert into chest_order_draws (organization_id, order_id, chest_id, reward_id, chest_name, reward_name,
                    rarity, created_at, updated_at)
                values (?::uuid, 999999, 1, 1, 'Cofre', 'Premio', 'COMMON', now(), now())
                """, ORG_A))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_chest_order_draw_order");
    }

    private String column(String table, String column) {
        return jdbc.queryForObject("""
                select data_type || ':' || is_nullable from information_schema.columns
                where table_schema = 'public' and table_name = ? and column_name = ?
                """, String.class, table, column);
    }
}
