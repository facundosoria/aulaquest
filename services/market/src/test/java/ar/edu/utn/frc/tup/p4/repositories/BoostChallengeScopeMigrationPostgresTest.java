package ar.edu.utn.frc.tup.p4.repositories;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves that V46 gives existing boosts the scope and exam eligibility they
 * were delivered with (ALL, usable in exams) and leaves shields untouched.
 */
@Testcontainers(disabledWithoutDocker = true)
class BoostChallengeScopeMigrationPostgresTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void migration_should_giveBoostsAllChallengesAndExams_and_leaveShieldsUntouched() throws Exception {
        flyway("45").migrate();
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        long xpOffer = insertOffer(jdbc, "BOOST_XP", null, false);
        long coinsOffer = insertOffer(jdbc, "BOOST_COINS", null, false);
        long shieldOffer = insertOffer(jdbc, "SHIELD", "PRACTICAL_ONLY", false);
        long xpTemplate = insertTemplate(jdbc, "tpl-xp", "BOOST_XP", null);
        long shieldTemplate = insertTemplate(jdbc, "tpl-shield", "SHIELD", "THEORETICAL_ONLY");
        long boostGoal = insertGoal(jdbc, "BOOST_COINS",
                "{\"multiplier\":2.0,\"boost_mode\":\"PER_EXAM\",\"attempts\":3}");
        String shieldJson = "{\"charges\":2,\"applicable_challenges\":\"PRACTICAL_ONLY\",\"usable_in_exams\":false}";
        long shieldGoal = insertGoal(jdbc, "SHIELD", shieldJson);

        flyway("46").migrate();

        assertOffer(jdbc, xpOffer, "ALL", true);
        assertOffer(jdbc, coinsOffer, "ALL", true);
        assertOffer(jdbc, shieldOffer, "PRACTICAL_ONLY", false);
        assertThat(jdbc.queryForMap("""
                select default_applicable_challenges, default_usable_in_exams
                from item_base_templates where id = ?""", xpTemplate))
                .containsEntry("default_applicable_challenges", "ALL")
                .containsEntry("default_usable_in_exams", true);
        assertThat(jdbc.queryForObject(
                "select default_applicable_challenges from item_base_templates where id = ?",
                String.class, shieldTemplate)).isEqualTo("THEORETICAL_ONLY");
        JsonNode boost = configuration(jdbc, boostGoal);
        assertThat(boost.get("applicable_challenges").asText()).isEqualTo("ALL");
        assertThat(boost.get("usable_in_exams").asBoolean(false)).isTrue();
        assertThat(boost.get("attempts").asInt()).isEqualTo(3);
        assertThat(configuration(jdbc, shieldGoal)).isEqualTo(objectMapper.readTree(shieldJson));
    }

    private static void assertOffer(JdbcTemplate jdbc, long id, String scope, boolean usableInExams) {
        assertThat(jdbc.queryForMap(
                "select applicable_challenges, usable_in_exams from course_catalog_offers where id = ?", id))
                .containsEntry("applicable_challenges", scope)
                .containsEntry("usable_in_exams", usableInExams);
    }

    private JsonNode configuration(JdbcTemplate jdbc, long goalId) throws Exception {
        return objectMapper.readTree(jdbc.queryForObject(
                "select item_configuration from goal where id = ?", String.class, goalId));
    }

    private static Flyway flyway(String version) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                        POSTGRES.getPassword())
                .locations("classpath:db/migration")
                .target(MigrationVersion.fromVersion(version)).load();
    }

    private static long insertOffer(JdbcTemplate jdbc, String itemType, String scope, boolean usableInExams) {
        return jdbc.queryForObject("""
                insert into course_catalog_offers (organization_id, course_id, template_id, item_type, custom_name,
                    coin_price, active, deleted, applicable_challenges, usable_in_exams, created_at, updated_at)
                values (?, 'cohort-a', 'tpl', ?, 'Offer', 100, true, false, ?, ?, now(), now())
                returning id
                """, Long.class, TestOrganizations.ORG_A, itemType, scope, usableInExams);
    }

    private static long insertTemplate(JdbcTemplate jdbc, String templateId, String itemType, String scope) {
        return jdbc.queryForObject("""
                insert into item_base_templates (template_id, item_type, name, default_coin_price,
                    default_applicable_challenges, default_usable_in_exams, active, deleted, created_at, updated_at)
                values (?, ?, 'Template', 100, ?, false, true, false, now(), now())
                returning id
                """, Long.class, templateId, itemType, scope);
    }

    private static long insertGoal(JdbcTemplate jdbc, String itemType, String configuration) {
        return jdbc.queryForObject("""
                insert into goal (goal_ref, organization_id, course_id, professor_id, title, benefit_type,
                    item_type, item_configuration, target_amount, committed_amount, confirmed_amount,
                    contributors_count, contribution_mode, on_failure, closes_at, status, deleted,
                    created_at, updated_at)
                values (?, ?, 'cohort-a', 'prof', 'Goal', 'ITEM', ?, ?, 100, 0, 0, 0, 'FREE', 'REFUND',
                    now() + interval '1 day', 'OPEN', false, now(), now())
                returning id
                """, Long.class, UUID.randomUUID(), TestOrganizations.ORG_A, itemType, configuration);
    }
}
