package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.Application;
import ar.edu.utn.frc.tup.p4.configs.ProductionProperties;
import ar.edu.utn.frc.tup.p4.security.DispatchSignatureValidator;
import ar.edu.utn.frc.tup.p4.security.ServiceTokenDispatchValidator;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Issue #94: el perfil prod real migra una base nueva y no carga datos de ejemplo. */
@EnabledIfDockerAvailable
class ProductionStartupPostgresTest {

    /** Catalogos de dominio necesarios; no son datos demo. */
    private static final Set<String> REFERENCE_TABLES = Set.of("flyway_schema_history", "item_types",
            "evaluation_statuses", "quiz_modes", "presentation_modes", "navigation_modes", "level_kinds",
            "on_time_limits", "suggestion_statuses", "telemetry_event_type", "integrity_flag_code",
            "integrity_flag_status", "rectification_origin", "sharing_scopes", "appeal_statuses",
            "item_origin_source", "reanalysis_statuses", "ai_unavailable_reasons");

    @Test
    @DisplayName("Issue #94: prod arranca sobre PostgreSQL vacio, con Flyway y sin stubs ni filas demo")
    void productionMigratesAnEmptyDatabaseWithoutDemoData() throws IOException, InterruptedException {
        // Contenedor propio: el compartido ya tiene migraciones y fixtures de otras pruebas.
        try (PostgreSQLContainer database = new PostgreSQLContainer("postgres:16-alpine")
                .withDatabaseName("teoricos").withUsername("migration_owner").withPassword("isolated-owner-secret")) {
            database.start();
            try (ConfigurableApplicationContext context = new SpringApplicationBuilder(Application.class)
                    .web(WebApplicationType.SERVLET).run(
                            "--spring.profiles.active=prod",
                            "--server.port=0", "--management.server.port=0",
                            "--DB_URL=" + database.getJdbcUrl(),
                            "--DB_USER=" + database.getUsername(),
                            "--DB_PASSWORD=" + database.getPassword(),
                            "--SPRING_DATASOURCE_PASSWORD=isolated-app-secret",
                            "--GATEWAY_URL=http://gateway.example:8080",
                            "--EUREKA_URL=http://registry.example:8761/eureka/",
                            "--KAFKA_SERVERS=broker.example:9092",
                            "--APP_CLIENT_SECRET=isolated-client-secret",
                            // TIP-02: prod exige el secreto de la mezcla; sin el no arranca.
                            "--ITEM_SHUFFLE_SECRET=isolated-shuffle-secret-of-at-least-32-bytes",
                            // HU112: prod decides by permission (on); compose injects the Users URL. No call is
                            // made at startup, so an unreachable host is enough to prove the service boots.
                            "--USERS_AUTHZ_BASE_URL=http://users.example:8080/api/users",
                            // SEC-01: el ensayo llama desde localhost como si fuera el gateway; asi no aparece como origen rechazado.
                            "--APP_TRUSTED_GATEWAY_ADDRESSES=127.0.0.1,::1",
                            // El ensayo verifica arranque y datos; no envia trafico a la plataforma compartida.
                            "--eureka.client.enabled=false",
                            "--APP_EVENTS_PUBLISHER_ENABLED=false",
                            "--APP_EVENTS_CONSUMER_ENABLED=false",
                            "--APP_CORRECTION_MANUAL_DEADLINE_SWEEP_ENABLED=false")) {
                assertThat(context.isRunning()).isTrue();
                assertThat(context.getEnvironment().getActiveProfiles()).containsExactly("prod");
                assertThat(context.getBean(ProductionProperties.class)).isNotNull();
                assertThat(context.getBean(DispatchSignatureValidator.class)).isInstanceOf(ServiceTokenDispatchValidator.class);
                assertThat(context.getBeansOfType(UserDetailsService.class)).isEmpty();
                assertThat(context.getBean(Flyway.class).info().pending()).isEmpty();
                final String managementPort = context.getEnvironment().getProperty("local.management.port");
                try (HttpClient client = HttpClient.newHttpClient()) {
                    final HttpRequest request = HttpRequest.newBuilder(
                            URI.create("http://localhost:" + managementPort + "/actuator/health/readiness")).GET().build();
                    final HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                    assertThat(response.statusCode()).isEqualTo(200);
                    assertThat(response.body()).contains("\"status\":\"UP\"");
                    final String serverPort = context.getEnvironment().getProperty("local.server.port");
                    final HttpRequest privateRequest = HttpRequest.newBuilder(
                            URI.create("http://localhost:" + serverPort + "/api/theoretical-challenge/items")).GET().build();
                    assertThat(client.send(privateRequest, HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(401);
                }
                final JdbcTemplate jdbc = new JdbcTemplate(context.getBean(DataSource.class));
                assertThat(jdbc.queryForObject("select current_user", String.class)).isEqualTo("teoricos_app");
                final List<String> tables = jdbc.queryForList(
                        "select tablename from pg_tables where schemaname = 'teoricos'", String.class);
                assertThat(tables).contains("items", "contents", "evaluation", "outbox_event");
                for (String table : tables) {
                    if (!REFERENCE_TABLES.contains(table)) {
                        assertThat(jdbc.queryForObject("select count(*) from teoricos.\"" + table + "\"", Long.class))
                                .as("La tabla %s debe estar vacia tras arrancar prod", table).isZero();
                    }
                }
                assertThat(jdbc.queryForObject("select count(*) from teoricos.item_types", Long.class)).isPositive();
            }
        }
    }
}
