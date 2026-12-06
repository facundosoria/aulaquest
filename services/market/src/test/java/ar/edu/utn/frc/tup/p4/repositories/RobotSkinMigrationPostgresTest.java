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

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.CountDownLatch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * V60 and V61 on a real PostgreSQL: the three CHECK of item_type admit ROBOT_SKIN, the three skin templates are seeded,
 * the partial unique index keeps one skin offer per course even when two requests race, and another one keeps
 * a student from holding the same skin twice in the organization.
 * {@code disabledWithoutDocker = true}: skipped, not failed, without a Docker daemon.
 */
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("V60/V61: robot skin item type, templates, one offer per skin and course, one skin per student")
class RobotSkinMigrationPostgresTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final UUID ORG = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void migrate() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(dataSource).locations("classpath:db/migration").load().migrate();
        jdbc = new JdbcTemplate(dataSource);
    }

    private static final String INSERT_OFFER = """
            insert into course_catalog_offers (organization_id, course_id, template_id, item_type, custom_name,
                                               coin_price, active, deleted, usable_in_exams, icon_shape, icon_variant,
                                               units_sold, created_at, updated_at)
            values (?, ?, ?, ?, 'Oferta', 150, true, false, false, 1, 'default', 0, now(), now())
            """;

    @Test
    @DisplayName("The three skin templates are seeded at 150 / 400 / 900 coins, not usable in exams")
    void seedsTheThreeTemplates() {
        List<String> rows = jdbc.queryForList("""
                select template_id || ':' || icon || ':' || default_coin_price || ':' || default_usable_in_exams
                from item_base_templates where item_type = 'ROBOT_SKIN' order by default_coin_price""", String.class);

        assertThat(rows).containsExactly(
                "tpl-skin-robot-red:robot-red:150:false",
                "tpl-skin-robot-silver:robot-silver:400:false",
                "tpl-skin-robot-gold:robot-gold:900:false");
    }

    @Test
    @DisplayName("The CHECK of offers and orders admit ROBOT_SKIN, and an unknown type is still refused")
    void checksAdmitTheNewType() {
        jdbc.update(INSERT_OFFER, ORG, "COURSE_CHECK", "tpl-skin-robot-red", "ROBOT_SKIN");

        assertThatThrownBy(() -> jdbc.update(INSERT_OFFER, ORG, "COURSE_CHECK", "tpl-x", "NOT_A_TYPE"))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(jdbc.queryForObject("select count(*) from pg_constraint where conname in "
                + "('course_catalog_offers_item_type_check', 'item_base_templates_item_type_check', "
                + "'orders_item_type_check') and pg_get_constraintdef(oid) like '%ROBOT_SKIN%'", Integer.class))
                .isEqualTo(3);
    }

    @Test
    @DisplayName("A second offer of the same skin in the same course is refused; other types and other courses are not")
    void oneSkinOfferPerCourse() {
        jdbc.update(INSERT_OFFER, ORG, "COURSE_UNIQUE", "tpl-skin-robot-gold", "ROBOT_SKIN");

        assertThatThrownBy(() -> jdbc.update(INSERT_OFFER, ORG, "COURSE_UNIQUE", "tpl-skin-robot-gold", "ROBOT_SKIN"))
                .isInstanceOf(DataIntegrityViolationException.class);

        jdbc.update(INSERT_OFFER, ORG, "COURSE_UNIQUE_2", "tpl-skin-robot-gold", "ROBOT_SKIN");
        jdbc.update(INSERT_OFFER, ORG, "COURSE_UNIQUE", "tpl-shield-base", "SHIELD");
        jdbc.update(INSERT_OFFER, ORG, "COURSE_UNIQUE", "tpl-shield-base", "SHIELD");
    }

    @Test
    @DisplayName("Two requests racing to create the same skin offer: exactly one wins")
    void concurrentInsertsLeaveOneOffer() throws Exception {
        int racers = 8;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(racers);
        try {
            List<Future<Boolean>> results = new java.util.ArrayList<>();
            for (int i = 0; i < racers; i++) {
                Callable<Boolean> insert = () -> {
                    start.await();
                    try {
                        jdbc.update(INSERT_OFFER, ORG, "COURSE_RACE", "tpl-skin-robot-silver", "ROBOT_SKIN");
                        return true;
                    } catch (DataIntegrityViolationException ex) {
                        return false;
                    }
                };
                results.add(pool.submit(insert));
            }
            start.countDown();
            int winners = 0;
            for (Future<Boolean> result : results) {
                winners += result.get() ? 1 : 0;
            }
            assertThat(winners).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from course_catalog_offers where course_id = 'COURSE_RACE'",
                Integer.class)).isEqualTo(1);
    }

    private static final String INSERT_SKIN_ORDER = """
            insert into orders (organization_id, order_ref, course_id, student_id, offer_id, item_type,
                                robot_skin_template_id, applied_price, status, idempotency_key, order_kind, deleted,
                                created_at, updated_at)
            values (?, gen_random_uuid(), ?, ?, 1, 'ROBOT_SKIN', ?, 150.00, ?, ?, 'DIRECT', false, now(), now())
            """;

    @Test
    @DisplayName("A student cannot hold the same skin twice in the organization, from any course")
    void oneSkinPerStudentInTheOrganization() {
        jdbc.update(INSERT_SKIN_ORDER, ORG, "COURSE_A", "student-1", "tpl-skin-robot-red", "CREATED", "key-a");

        // Another course, another idempotency key: refused by the index, not by the offer row lock.
        assertThatThrownBy(() -> jdbc.update(INSERT_SKIN_ORDER, ORG, "COURSE_B", "student-1", "tpl-skin-robot-red",
                "CREATED", "key-b"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_orders_robot_skin_per_student");

        // Another skin, another student and another organization are independent.
        jdbc.update(INSERT_SKIN_ORDER, ORG, "COURSE_B", "student-1", "tpl-skin-robot-gold", "CREATED", "key-c");
        jdbc.update(INSERT_SKIN_ORDER, ORG, "COURSE_B", "student-2", "tpl-skin-robot-red", "CREATED", "key-d");
        jdbc.update(INSERT_SKIN_ORDER, UUID.fromString("00000000-0000-4000-8000-0000000000a2"), "COURSE_B",
                "student-1", "tpl-skin-robot-red", "CREATED", "key-e");
    }

    @Test
    @DisplayName("A cancelled order frees the skin; a confirmed one keeps it")
    void cancelledFreesAndConfirmedHolds() {
        jdbc.update(INSERT_SKIN_ORDER, ORG, "COURSE_A", "student-3", "tpl-skin-robot-silver", "CANCELLED", "key-1");
        jdbc.update(INSERT_SKIN_ORDER, ORG, "COURSE_B", "student-3", "tpl-skin-robot-silver", "CONFIRMED", "key-2");

        assertThatThrownBy(() -> jdbc.update(INSERT_SKIN_ORDER, ORG, "COURSE_C", "student-3",
                "tpl-skin-robot-silver", "CREATED", "key-3"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    @DisplayName("A soft-deleted order does not hold the skin, like the ownership query")
    void deletedOrderDoesNotHoldTheSkin() {
        jdbc.update(INSERT_SKIN_ORDER, ORG, "COURSE_A", "student-5", "tpl-skin-robot-gold", "CREATED", "del-1");
        jdbc.update("update orders set deleted = true where idempotency_key = 'del-1'");

        jdbc.update(INSERT_SKIN_ORDER, ORG, "COURSE_B", "student-5", "tpl-skin-robot-gold", "CREATED", "del-2");
    }

    @Test
    @DisplayName("Orders of other items do not carry a skin template and are never limited by the index")
    void otherOrdersAreFree() {
        for (int i = 0; i < 3; i++) {
            jdbc.update("""
                    insert into orders (organization_id, order_ref, course_id, student_id, offer_id, item_type,
                                        applied_price, status, idempotency_key, order_kind, deleted, created_at,
                                        updated_at)
                    values (?, gen_random_uuid(), 'COURSE_A', 'student-4', 1, 'SHIELD', 350.00, 'CREATED', ?,
                            'DIRECT', false, now(), now())
                    """, ORG, "shield-" + i);
        }
    }
}
