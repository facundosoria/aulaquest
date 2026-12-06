package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.Application;
import ar.edu.utn.frc.tup.p4.clients.AccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.clients.impl.GatewayAccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.controllers.DevMockBankController;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Rehearsal of the acceptance criterion of #196 (US-9727 T05): the real application with the
 * {@code prod} profile against an EMPTY PostgreSQL and a real Kafka. Flyway creates the schema,
 * {@code ddl-auto=validate} accepts it, only the base templates exist (no demo offers), the
 * collaborators are the real ones and {@code /api/market/dev/**} answers 404.
 * {@code disabledWithoutDocker = true}: skipped, not failed, without a Docker daemon.
 */
@Testcontainers(disabledWithoutDocker = true)
@DisplayName("US-9727 T05: prod profile on an empty database")
class ProdProfileEmptyDatabaseTest {

    private static final String DEV_ROUTE = "/api/market/dev/mock-bank/balance?course_id=COURSE_PROG4_2026";

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final KafkaContainer KAFKA = new KafkaContainer(
            DockerImageName.parse("apache/kafka:3.7.0").asCompatibleSubstituteFor("confluentinc/cp-kafka"));

    private static ConfigurableApplicationContext context;

    private static JdbcTemplate jdbc;

    @BeforeAll
    static void startInProd() {
        context = new SpringApplicationBuilder(Application.class)
                .profiles(ProfileEnvironmentGuard.PROD_PROFILE)
                .run(
                        "--SPRING_DATASOURCE_URL=" + POSTGRES.getJdbcUrl(),
                        "--SPRING_DATASOURCE_USERNAME=" + POSTGRES.getUsername(),
                        "--SPRING_DATASOURCE_PASSWORD=" + POSTGRES.getPassword(),
                        "--SPRING_KAFKA_BOOTSTRAP_SERVERS=" + KAFKA.getBootstrapServers(),
                        // Unreachable on purpose: registration and the JWKS canary only log their failures.
                        "--EUREKA_URL=http://127.0.0.1:9/eureka/",
                        "--GATEWAY_URL=http://127.0.0.1:9",
                        "--JWKS_URL=http://127.0.0.1:9/.well-known/jwks.json",
                        "--APP_CLIENT_SECRET=rehearsal-secret",
                        "--server.port=0",
                        "--management.server.port=0");
        jdbc = context.getBean(JdbcTemplate.class);
    }

    @AfterAll
    static void stop() {
        if (context != null) {
            context.close();
        }
    }

    @Test
    @DisplayName("Flyway applied V1 through V54 (without V20, V24, V25) on the empty database and validate accepted the schema")
    void flywayShouldHaveCreatedTheSchema() {
        assertThat(jdbc.queryForList(
                "select version from flyway_schema_history where success order by installed_rank", String.class))
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12", "13", "14",
                        "15", "16", "17", "18", "19", "21", "22", "23", "26", "27", "28", "29", "30",
                        "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47",
                        "48", "49", "50", "51", "52", "53", "54", "55", "56", "57", "58", "59", "60", "61");
        assertThat(jdbc.queryForObject(
                "select count(*) from auctions", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                select indexdef from pg_indexes
                where schemaname = 'public' and tablename = 'auctions'
                  and indexname = 'idx_auction_course_status_end'
                """, String.class)).contains("(organization_id, course_id, status, ends_at, id)");
        assertThat(jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_name = 'course_closure'", Integer.class))
                .isZero();
        assertThat(jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_name = 'goal'", Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_name = 'goal_contribution'",
                Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_name = 'goal_contribution_request'",
                Integer.class))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from information_schema.tables where table_name = 'goal_notification'",
                Integer.class))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("Flyway V2 permits CANCELLED_BY_STUDENT in orders.cancellation_reason")
    void cancelledByStudentShouldBePermittedByV2Constraint() {
        try {
            jdbc.update("""
                    INSERT INTO orders (id, organization_id, order_ref, student_id, course_id, offer_id, item_type,
                                        quantity, applied_price, status, idempotency_key, cancellation_reason,
                                        deleted, version, created_at, updated_at)
                    VALUES (9999, '%s', 'a0000000-0000-0000-0000-000000000001', 'usr-student', 'COURSE_PROG4_2026', 1,
                            'LIFE', 1, 100.00, 'CANCELLED', 'idem-test-v2', 'CANCELLED_BY_STUDENT',
                            FALSE, 0, LOCALTIMESTAMP, LOCALTIMESTAMP)
                    """.formatted(TestOrganizations.ORG_A));

            String savedReason = jdbc.queryForObject(
                    "select cancellation_reason from orders where id = 9999", String.class);
            assertThat(savedReason).isEqualTo("CANCELLED_BY_STUDENT");
        } finally {
            jdbc.update("DELETE FROM orders WHERE id = 9999");
        }
    }

    @Test
    @DisplayName("only the base and skin templates exist and there are no offers or orders")
    void onlyBaseTemplatesShouldExist() {
        assertThat(jdbc.queryForList("select template_id from item_base_templates order by template_id", String.class))
                .containsExactly("tpl-ai-credits", "tpl-boost-coins", "tpl-boost-xp", "tpl-life-potion", "tpl-shield-base",
                        "tpl-skin-robot-gold", "tpl-skin-robot-red", "tpl-skin-robot-silver");
        assertThat(jdbc.queryForObject("select count(*) from course_catalog_offers", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from orders", Integer.class)).isZero();
    }

    @Test
    @DisplayName("no mock, seed or dev controller is registered")
    void noDevBeanShouldExist() {
        assertThat(context.getBean(AccountingEquipSummaryClient.class))
                .isInstanceOf(GatewayAccountingEquipSummaryClient.class);
        assertThat(context.getBeanNamesForType(DevMockBankController.class)).isEmpty();
        assertThat(context.getBeanNamesForType(CatalogDataInitializer.class)).isEmpty();
    }

    @Test
    @DisplayName("/api/market/dev/** answers 404 to an authenticated caller")
    void devRoutesShouldAnswer404() throws IOException, InterruptedException {
        int port = ((WebServerApplicationContext) context).getWebServer().getPort();
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + DEV_ROUTE))
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, "usr-rehearsal")
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .GET()
                .build();

        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(404);
        }
    }
}
