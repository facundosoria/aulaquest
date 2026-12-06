package ar.edu.utn.frc.tup.p4.repositories;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Proves that V30 gives existing copies the icon of their source offer or their derived shape (Task #13385). */
@Testcontainers(disabledWithoutDocker = true)
class ItemIconCopiesMigrationPostgresTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final List<Object> EMERALD_TWO = Arrays.asList(2, "emerald");
    private static final List<Object> NONE = Arrays.asList(null, null);

    @Test
    void migration_should_copyOfferIcon_or_deriveIt_and_leaveCopiesWithoutItemEmpty() {
        flyway("29").migrate();
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        long offer = jdbc.queryForObject("""
                insert into course_catalog_offers (course_id, template_id, item_type, custom_name, coin_price,
                    active, deleted, charges, icon_shape, icon_variant, created_at, updated_at)
                values ('cohort-a', 'tpl', 'SHIELD', 'Offer', 100, true, false, 1, 2, 'emerald', now(), now())
                returning id
                """, Long.class);
        long chest = jdbc.queryForObject("""
                insert into chests (course_id, created_by, name, coin_price, status, created_at, updated_at)
                values ('cohort-a', 'prof', 'Chest', 50, 'PUBLISHED', now(), now()) returning id
                """, Long.class);
        long directOrder = insertOrder(jdbc, "DIRECT", offer, null);
        long chestOrder = insertOrder(jdbc, "CHEST", null, chest);
        long offerGoal = insertGoal(jdbc, "ITEM", offer, "SHIELD", "{\"charges\":1}");
        long shieldGoal = insertGoal(jdbc, "ITEM", null, "SHIELD", "{\"charges\":6,\"applicable_challenges\":\"ALL\",\"usable_in_exams\":true}");
        long xpGoal = insertGoal(jdbc, "ITEM", null, "BOOST_XP", "{\"multiplier\":1.5,\"boost_mode\":\"PER_EXAM\"}");
        long externalGoal = insertGoal(jdbc, "EXTERNAL", null, null, null);
        UUID offerAuction = insertAuction(jdbc, offer, "SHIELD", new BigDecimal("1.00"));
        UUID coinsAuction = insertAuction(jdbc, null, "BOOST_COINS", new BigDecimal("2.00"));
        UUID emptyDraft = insertAuction(jdbc, null, null, null);
        long offerPrize = insertPrize(jdbc, chest, offer, "SHIELD", null);
        long orphanPrize = insertPrize(jdbc, chest, offer + 1000, "LIFE", 2);
        long draw = jdbc.queryForObject("""
                insert into chest_order_draws (order_id, chest_id, reward_id, chest_name, reward_name, rarity,
                    item_type, item_charges, created_at, updated_at)
                values (?, ?, ?, 'Chest', 'Prize', 'COMMON', 'SHIELD', 6, now(), now()) returning id
                """, Long.class, chestOrder, chest, offerPrize);

        flyway("30").migrate();

        assertThat(icon(jdbc, "orders", directOrder)).isEqualTo(EMERALD_TWO);
        assertThat(icon(jdbc, "orders", chestOrder)).isEqualTo(NONE);
        assertThat(icon(jdbc, "goal", offerGoal)).isEqualTo(EMERALD_TWO);
        assertThat(icon(jdbc, "goal", shieldGoal)).containsExactly(4, "default");
        assertThat(icon(jdbc, "goal", xpGoal)).containsExactly(2, "default");
        assertThat(icon(jdbc, "goal", externalGoal)).isEqualTo(NONE);
        assertThat(icon(jdbc, "auctions", offerAuction)).isEqualTo(EMERALD_TWO);
        assertThat(icon(jdbc, "auctions", coinsAuction)).containsExactly(3, "default");
        assertThat(icon(jdbc, "auctions", emptyDraft)).isEqualTo(NONE);
        assertThat(icon(jdbc, "chest_rewards", offerPrize)).isEqualTo(EMERALD_TWO);
        assertThat(icon(jdbc, "chest_rewards", orphanPrize)).containsExactly(2, "default");
        assertThat(icon(jdbc, "chest_order_draws", draw)).isEqualTo(EMERALD_TWO);
        assertThatThrownBy(() -> jdbc.update("update orders set icon_shape = 5 where id = ?", directOrder))
                .hasStackTraceContaining("chk_order_icon_shape_range");
    }

    private static Flyway flyway(String version) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                        POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion(version)).load();
    }

    private static long insertOrder(JdbcTemplate jdbc, String kind, Long offer, Long chest) {
        return jdbc.queryForObject("""
                insert into orders (order_ref, student_id, course_id, order_kind, offer_id, chest_id, item_type,
                    applied_price, status, idempotency_key, deleted, created_at, updated_at)
                values (?, 'student', 'cohort-a', ?, ?, ?, 'SHIELD', 100, 'CONFIRMED', ?, false, now(), now())
                returning id
                """, Long.class, UUID.randomUUID(), kind, offer, chest, UUID.randomUUID().toString());
    }

    private static long insertGoal(JdbcTemplate jdbc, String benefit, Long offer, String itemType,
                                   String configuration) {
        return jdbc.queryForObject("""
                insert into goal (goal_ref, course_id, professor_id, title, benefit_type, source_offer_id,
                    item_type, item_configuration, target_amount, committed_amount, confirmed_amount,
                    contributors_count, contribution_mode, on_failure, closes_at, status, deleted,
                    created_at, updated_at)
                values (?, 'cohort-a', 'prof', 'Goal', ?, ?, ?, ?, 100, 0, 0, 0, 'FREE', 'REFUND',
                    now() + interval '1 day', 'OPEN', false, now(), now())
                returning id
                """, Long.class, UUID.randomUUID(), benefit, offer, itemType, configuration);
    }

    private static UUID insertAuction(JdbcTemplate jdbc, Long offer, String itemType, BigDecimal multiplier) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into auctions (id, course_id, created_by, source_offer_id, snapshot_frozen, mode, status,
                    item_type, item_multiplier, created_at, updated_at)
                values (?, 'cohort-a', 'prof', ?, false, 'VISIBLE', 'DRAFT', ?, ?, now(), now())
                """, id, offer, itemType, multiplier);
        return id;
    }

    private static long insertPrize(JdbcTemplate jdbc, long chest, long offer, String itemType, Integer lives) {
        return jdbc.queryForObject("""
                insert into chest_rewards (chest_id, reward_kind, rarity, position, source_offer_id, item_value,
                    item_name, item_type, item_charges, item_lives_granted, created_at, updated_at)
                values (?, 'ITEM', 'COMMON', 0, ?, 100, 'Prize', ?, 6, ?, now(), now()) returning id
                """, Long.class, chest, offer, itemType, lives);
    }

    private static List<Object> icon(JdbcTemplate jdbc, String table, Object id) {
        return jdbc.queryForObject("select icon_shape, icon_variant from " + table + " where id = ?",
                (row, index) -> Arrays.asList(row.getObject(1), row.getObject(2)), id);
    }
}
