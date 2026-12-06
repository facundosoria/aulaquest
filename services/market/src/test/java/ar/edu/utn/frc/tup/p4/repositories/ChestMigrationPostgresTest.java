package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.models.ChestLimits;
import ar.edu.utn.frc.tup.p4.models.ItemIcon;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Runs the chest contract on the Flyway schema (V16) with Hibernate validation only. */
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@DisplayName("Chest persistence on the production Flyway schema")
class ChestMigrationPostgresTest extends ChestRepositoryTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String INSERT_CHEST = """
            insert into chests (organization_id, course_id, created_by, name, coin_price, status, max_per_student,
                                limit_period, created_at, updated_at)
            values ('%s', 'cohort-a', 'professor-a', 'Cofre', ?, 'DRAFT', ?, ?, now(), now())
            """.formatted(TestOrganizations.ORG_A);

    private static final String INSERT_REWARD = """
            insert into chest_rewards (organization_id, chest_id, reward_kind, rarity, position, item_value, item_type,
                                       item_name, created_at, updated_at)
            values ('%s', ?, ?, 'COMMON', 0, 80, ?, 'Escudo', now(), now())
            """.formatted(TestOrganizations.ORG_A);

    private static final String INSERT_COINS_REWARD = """
            insert into chest_rewards (organization_id, chest_id, reward_kind, rarity, position, coin_amount,
                                       item_value, created_at, updated_at)
            values ('%s', ?, 'COINS', 'COMMON', 0, ?, ?, now(), now())
            """.formatted(TestOrganizations.ORG_A);

    private static final String INSERT_XP_REWARD = """
            insert into chest_rewards (organization_id, chest_id, reward_kind, rarity, position, xp_amount,
                                       item_value, coin_amount, created_at, updated_at)
            values ('%s', ?, 'XP', 'EPIC', 0, ?, ?, ?, now(), now())
            """.formatted(TestOrganizations.ORG_A);

    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Selects the production schema mechanism on an isolated PostgreSQL database.
     * @param registry test properties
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
    void migration_should_applyV16_and_createChestTables() {
        assertThat(jdbc.queryForList(
                "select version from flyway_schema_history where success order by installed_rank", String.class))
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14",
                        "15", "16", "17", "18", "19", "21", "22", "23", "26", "27", "28", "29", "30",
                        "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47",
                        "48", "49", "50", "51", "52", "53", "54", "55", "56", "57", "58", "59", "60", "61");
        assertThat(column("chests", "organization_id")).isEqualTo("uuid:NO");
        assertThat(column("chest_rewards", "organization_id")).isEqualTo("uuid:NO");
        assertThat(column("chests", "id")).isEqualTo("bigint:NO");
        assertThat(column("chests", "coin_price")).isEqualTo("integer:NO");
        assertThat(column("chests", "max_per_student")).isEqualTo("integer:YES");
        assertThat(column("chests", "show_probabilities")).isEqualTo("boolean:NO");
        assertThat(column("chests", "icon_shape")).isEqualTo("integer:NO");
        assertThat(column("chests", "icon_variant")).isEqualTo("character varying:NO");
        assertThat(column("chest_rewards", "chest_id")).isEqualTo("bigint:NO");
        assertThat(column("chest_rewards", "item_value")).isEqualTo("integer:YES");
        assertThat(column("chest_rewards", "item_multiplier")).isEqualTo("numeric:YES");
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes
                where schemaname = 'public' and tablename = 'chests' and indexname = 'idx_chest_course_status'
                """, String.class)).contains("(organization_id, course_id, status, deleted)");
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes
                where schemaname = 'public' and tablename = 'chest_rewards' and indexname = 'idx_chest_reward_chest'
                """, String.class)).contains("(chest_id, deleted, \"position\")");
    }

    @Test
    void schema_should_applyColumnDefaults_when_insertedBySql() {
        jdbc.update(INSERT_CHEST, 100, null, null);

        assertThat(jdbc.queryForMap("""
                select weight_common, weight_rare, weight_epic, weight_legendary, show_probabilities, deleted, version
                from chests
                """)).containsEntry("weight_common", 60).containsEntry("weight_rare", 25)
                .containsEntry("weight_epic", 12).containsEntry("weight_legendary", 3)
                .containsEntry("show_probabilities", true).containsEntry("deleted", false)
                .containsEntry("version", 0L);
    }

    @Test
    void schema_should_reject_limitWithoutPeriod() {
        assertThatThrownBy(() -> jdbc.update(INSERT_CHEST, 100, 3, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_limit_pair");
    }

    @Test
    void schema_should_limitTheIconShape_toTheShapesOfAChest() {
        jdbc.update(INSERT_CHEST, 100, null, null);
        assertThat(jdbc.queryForMap("select icon_shape, icon_variant from chests"))
                .containsEntry("icon_shape", ItemIcon.DEFAULT_SHAPE)
                .containsEntry("icon_variant", ItemIcon.DEFAULT_VARIANT);
        jdbc.update("update chests set icon_shape = ?", ItemIcon.CHEST_MAX_SHAPE);

        assertThatThrownBy(() -> jdbc.update("update chests set icon_shape = ?", ItemIcon.CHEST_MAX_SHAPE + 1))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_icon_shape_range");
    }

    @Test
    void schema_should_reject_nonPositivePrice() {
        assertThatThrownBy(() -> jdbc.update(INSERT_CHEST, 0, null, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_coin_price_positive");
    }

    @Test
    void schema_should_addTheCoinsColumns_inV35() {
        assertThat(column("chest_rewards", "coin_amount")).isEqualTo("integer:YES");
        assertThat(column("chest_order_draws", "reward_kind")).isEqualTo("character varying:NO");
        assertThat(column("chest_order_draws", "coin_amount")).isEqualTo("integer:YES");
    }

    @Test
    void schema_should_accept_coinsRewardWithItsAmountAsValue() {
        Long chestId = insertChest();

        jdbc.update(INSERT_COINS_REWARD, chestId, 80, 80);

        assertThat(jdbc.queryForObject("select count(*) from chest_rewards where reward_kind = 'COINS'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void schema_should_reject_coinsRewardWithoutAmount() {
        Long chestId = insertChest();

        assertThatThrownBy(() -> jdbc.update(INSERT_COINS_REWARD, chestId, null, 80))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_reward_coins_complete");
    }

    @Test
    void schema_should_reject_coinsRewardAboveTheMaximum() {
        Long chestId = insertChest();
        int above = ChestLimits.MAX_COIN_PRIZE + 1;

        assertThatThrownBy(() -> jdbc.update(INSERT_COINS_REWARD, chestId, above, above))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_reward_coins_complete");
    }

    @Test
    void schema_should_reject_coinsRewardWhoseValueIsNotItsAmount() {
        Long chestId = insertChest();

        assertThatThrownBy(() -> jdbc.update(INSERT_COINS_REWARD, chestId, 80, 50))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_reward_coins_complete");
    }

    @Test
    void schema_should_reject_itemRewardWithCoins() {
        Long chestId = insertChest();

        assertThatThrownBy(() -> jdbc.update("""
                insert into chest_rewards (organization_id, chest_id, reward_kind, rarity, position, item_value,
                                           item_type, item_name, coin_amount, created_at, updated_at)
                values ('%s', ?, 'ITEM', 'COMMON', 0, 80, 'SHIELD', 'Escudo', 80, now(), now())
                """.formatted(TestOrganizations.ORG_A), chestId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_reward_item_without_coins");
    }

    @Test
    void schema_should_addTheXpColumns_inV51() {
        assertThat(column("chest_rewards", "xp_amount")).isEqualTo("integer:YES");
        assertThat(column("chest_order_draws", "xp_amount")).isEqualTo("integer:YES");
    }

    @Test
    void schema_should_accept_xpRewardWithItsAmountAndNoValue() {
        Long chestId = insertChest();

        jdbc.update(INSERT_XP_REWARD, chestId, 150, null, null);

        assertThat(jdbc.queryForObject("select count(*) from chest_rewards where reward_kind = 'XP'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void schema_should_reject_xpRewardWithoutAmount() {
        Long chestId = insertChest();

        assertThatThrownBy(() -> jdbc.update(INSERT_XP_REWARD, chestId, null, null, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_reward_xp_complete");
    }

    @Test
    void schema_should_reject_xpRewardAboveTheMaximum() {
        Long chestId = insertChest();

        assertThatThrownBy(() -> jdbc.update(INSERT_XP_REWARD, chestId, ChestLimits.MAX_XP_PRIZE + 1, null, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_reward_xp_complete");
    }

    @Test
    void schema_should_reject_xpRewardWithAValueInCoins() {
        Long chestId = insertChest();

        assertThatThrownBy(() -> jdbc.update(INSERT_XP_REWARD, chestId, 150, 150, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_reward_xp_complete");
    }

    @Test
    void schema_should_reject_xpRewardWithCoins() {
        Long chestId = insertChest();

        assertThatThrownBy(() -> jdbc.update(INSERT_XP_REWARD, chestId, 150, null, 80))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_reward_xp_complete");
    }

    @Test
    void schema_should_reject_coinsRewardWithXp() {
        Long chestId = insertChest();

        assertThatThrownBy(() -> jdbc.update("""
                insert into chest_rewards (organization_id, chest_id, reward_kind, rarity, position, coin_amount,
                                           item_value, xp_amount, created_at, updated_at)
                values ('%s', ?, 'COINS', 'COMMON', 0, 80, 80, 50, now(), now())
                """.formatted(TestOrganizations.ORG_A), chestId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_reward_xp_only_for_xp");
    }

    @Test
    void schema_should_reject_unknownRewardKind() {
        Long chestId = insertChest();

        assertThatThrownBy(() -> jdbc.update(INSERT_REWARD, chestId, "GEMS", null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_reward_kind");
    }

    @Test
    void schema_should_reject_itemRewardWithoutType() {
        Long chestId = insertChest();

        assertThatThrownBy(() -> jdbc.update(INSERT_REWARD, chestId, "ITEM", null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_chest_reward_item_complete");
    }

    @Test
    void schema_should_reject_rewardOfMissingChest() {
        assertThatThrownBy(() -> jdbc.update(INSERT_REWARD, 999_999L, "ITEM", "SHIELD"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("fk_chest_reward_chest");
    }

    private Long insertChest() {
        jdbc.update(INSERT_CHEST, 100, null, null);
        return jdbc.queryForObject("select max(id) from chests", Long.class);
    }

    private String column(String table, String column) {
        return jdbc.queryForObject("""
                select data_type || ':' || is_nullable from information_schema.columns
                where table_schema = 'public' and table_name = ? and column_name = ?
                """, String.class, table, column);
    }
}
