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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Proves that V29 gives existing offers the icon shape the frontend derives today (DEC-046 §4). */
@Testcontainers(disabledWithoutDocker = true)
class OfferIconMigrationPostgresTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void migration_should_backfillShapePerType_then_defaultNewRows_and_rejectShapeOutsideTheKit() {
        flyway("28").migrate();
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        long shieldCapped = insertOffer(jdbc, "SHIELD", 6, null, null);
        long shieldTwo = insertOffer(jdbc, "SHIELD", 2, null, null);
        long shieldMissing = insertOffer(jdbc, "SHIELD", null, null, null);
        long lifeTwo = insertOffer(jdbc, "LIFE", null, 2, null);
        long lifeCapped = insertOffer(jdbc, "LIFE", null, 5, null);
        long xpLow = insertOffer(jdbc, "BOOST_XP", null, null, new BigDecimal("1.25"));
        long xpMid = insertOffer(jdbc, "BOOST_XP", null, null, new BigDecimal("1.50"));
        long xpEdge = insertOffer(jdbc, "BOOST_XP", null, null, new BigDecimal("1.75"));
        long coinsHigh = insertOffer(jdbc, "BOOST_COINS", null, null, new BigDecimal("2.00"));
        long coinsMissing = insertOffer(jdbc, "BOOST_COINS", null, null, null);

        flyway("29").migrate();

        assertThat(shapeOf(jdbc, shieldCapped)).isEqualTo(4);
        assertThat(shapeOf(jdbc, shieldTwo)).isEqualTo(2);
        assertThat(shapeOf(jdbc, shieldMissing)).isEqualTo(1);
        assertThat(shapeOf(jdbc, lifeTwo)).isEqualTo(2);
        assertThat(shapeOf(jdbc, lifeCapped)).isEqualTo(3);
        assertThat(shapeOf(jdbc, xpLow)).isEqualTo(1);
        assertThat(shapeOf(jdbc, xpMid)).isEqualTo(2);
        assertThat(shapeOf(jdbc, xpEdge)).isEqualTo(2);
        assertThat(shapeOf(jdbc, coinsHigh)).isEqualTo(3);
        assertThat(shapeOf(jdbc, coinsMissing)).isEqualTo(1);
        assertThat(jdbc.queryForList("select distinct icon_variant from course_catalog_offers", String.class))
                .containsExactly("default");

        long id = insertOffer(jdbc, "SHIELD", 3, null, null);

        assertThat(shapeOf(jdbc, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("select icon_variant from course_catalog_offers where id = ?",
                String.class, id)).isEqualTo("default");
        assertThatThrownBy(() -> jdbc.update("update course_catalog_offers set icon_shape = 5 where id = ?", id))
                .hasStackTraceContaining("chk_offer_icon_shape_range");
    }

    private static Flyway flyway(String version) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                        POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion(version)).load();
    }

    private static long insertOffer(JdbcTemplate jdbc, String itemType, Integer charges, Integer lives,
                                    BigDecimal multiplier) {
        return jdbc.queryForObject("""
                insert into course_catalog_offers (course_id, template_id, item_type, custom_name, coin_price,
                    active, deleted, charges, lives_granted, multiplier, created_at, updated_at)
                values ('cohort-a', 'tpl', ?, 'Offer', 100, true, false, ?, ?, ?, now(), now())
                returning id
                """, Long.class, itemType, charges, lives, multiplier);
    }

    private static Integer shapeOf(JdbcTemplate jdbc, long id) {
        return jdbc.queryForObject("select icon_shape from course_catalog_offers where id = ?", Integer.class, id);
    }
}
