package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.Application;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentItemRequest;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU50 (CI-72), issue #102: actualizar una base con datos conserva las referencias
 * y permite reservar ids incluso si la secuencia estaba atrasada o adelantada.
 * Usa una base aislada, sin modificar el contenedor ni el esquema compartidos.
 * HU112: el resultado historico se carga como fixture de organizacion explicita en otra base actual vacia.
 */
@EnabledIfDockerAvailable
class BatchSequencesUpgradePostgresTest {

    /** La migracion que incorpora la reserva de identificadores. */
    private static final MigrationVersion BATCH_SEQUENCES = MigrationVersion.fromVersion("20261017030623");

    private static final String DATABASE = "teoricos_upgrade_batches_102";
    private static final String AUTHOR = "teacher-upgrade-102";
    private static final long OLD_ID = 1000L;
    private static final long ITEMS_HIGH_WATER = 2000L;
    private static final long AUDIT_HIGH_WATER = 3000L;
    private static final UUID OLD_CONTENT = UUID.randomUUID();
    private static String url;
    private static String currentUrl;

    @BeforeAll
    static void upgradeAPopulatedDatabase() throws SQLException {
        MigratedPostgres.start();
        url = MigratedPostgres.url().replaceFirst("/" + MigratedPostgres.SCHEMA + "(\\?|$)", "/" + DATABASE + "$1");
        try (Connection admin = MigratedPostgres.asOwner(); Statement statement = admin.createStatement()) {
            statement.execute("CREATE DATABASE " + DATABASE);
        }
        final String previous = Arrays.stream(flyway(null).info().all())
                .map(MigrationInfo::getVersion)
                .filter(version -> version != null && version.compareTo(BATCH_SEQUENCES) < 0)
                .max(Comparator.naturalOrder()).orElseThrow().getVersion();
        flyway(previous).migrate();
        try (Connection owner = ownerConnection(); Statement statement = owner.createStatement()) {
            statement.execute("INSERT INTO teoricos.items (id, author_id, created_at) VALUES ("
                    + OLD_ID + ", '" + AUTHOR + "', now())");
            statement.execute("INSERT INTO teoricos.item_versions "
                    + "(id, item_id, version_number, statement, type, payload, criterion, created_at) VALUES ("
                    + OLD_ID + ", " + OLD_ID + ", 1, 'Pregunta previa', 'TRUE_FALSE', '{}', '{\"correct_value\":true}', now())");
            statement.execute("INSERT INTO teoricos.item_audit (id, item_id, author_id, operation, occurred_at) VALUES ("
                    + OLD_ID + ", " + OLD_ID + ", '" + AUTHOR + "', 'CREATE', now())");
            statement.execute("INSERT INTO teoricos.contents (id, author_id, total_points, correction, created_at) VALUES ('"
                    + OLD_CONTENT + "', '" + AUTHOR + "', 100, 'IMMEDIATE', now())");
            statement.execute("INSERT INTO teoricos.content_items (id, content_id, item_version_id, item_order, points) VALUES ("
                    + OLD_ID + ", '" + OLD_CONTENT + "', " + OLD_ID + ", 1, 100)");
            // items y auditoria simulan ids consumidos por transacciones revertidas.
            statement.execute("SELECT setval('teoricos.items_id_seq', " + ITEMS_HIGH_WATER + ", true)");
            statement.execute("SELECT setval('teoricos.item_audit_id_seq', " + AUDIT_HIGH_WATER + ", true)");
            // Las otras dos secuencias siguen sin consumir su primer valor, por debajo de las filas importadas.
        }
        flyway(HistoricalMigrationFixtures.BEFORE_ORGANIZATIONS).migrate();
        currentUrl = HistoricalMigrationFixtures.currentDatabase(DATABASE + "_current", url, TestOrganizations.PRIMARY,
                List.of("items", "item_versions", "item_audit", "contents", "content_items"),
                List.of("items", "item_versions", "item_audit", "content_items"));
    }

    @AfterAll
    static void dropTheIsolatedDatabase() throws SQLException {
        try (Connection admin = MigratedPostgres.asOwner(); Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE + " WITH (FORCE)");
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE + "_current WITH (FORCE)");
        }
    }

    @Test
    @DisplayName("HU50 CI-72, issue #102: la aplicacion actualiza datos previos y genera ids sin colisiones ni retrocesos")
    void upgradedDataAndSequenceReservationsRemainCompatibleWithJpa() {
        final String[] args = {
                "--spring.datasource.url=" + currentUrl,
                "--spring.datasource.username=" + MigratedPostgres.APP_USER,
                "--spring.datasource.password=" + MigratedPostgres.APP_PASSWORD,
                "--spring.datasource.driverClassName=org.postgresql.Driver",
                "--spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
                "--spring.jpa.properties.hibernate.default_schema=" + MigratedPostgres.SCHEMA,
                "--spring.jpa.hibernate.ddl-auto=validate",
                "--spring.flyway.enabled=false",
                "--spring.jpa.defer-datasource-initialization=false",
                "--eureka.client.enabled=false",
                "--spring.datasource.hikari.data-source-properties.reWriteBatchedInserts=true"
        };
        try (ConfigurableApplicationContext app = new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.NONE).run(args)) {
            final JdbcTemplate jdbc = app.getBean(JdbcTemplate.class);
            final ItemRepository items = app.getBean(ItemRepository.class);
            final ContentComposer composer = app.getBean(ContentComposer.class);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.content_items WHERE id = ? "
                    + "AND content_id = ? AND item_version_id = ?", Long.class, OLD_ID, OLD_CONTENT, OLD_ID)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT statement FROM teoricos.item_versions WHERE id = ?",
                    String.class, OLD_ID)).isEqualTo("Pregunta previa");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_audit WHERE id = ? "
                    + "AND item_id = ? AND operation = 'CREATE'", Long.class, OLD_ID, OLD_ID)).isEqualTo(1);

            final ItemEntity bank = new ItemEntity(TestOrganizations.PRIMARY, AUTHOR, Instant.now());
            bank.addVersion("Pregunta nueva", ItemType.TRUE_FALSE, "{}", "{\"correct_value\":true}", Instant.now());
            final ItemEntity saved = items.save(bank);
            assertThat(saved.getId()).isGreaterThan(ITEMS_HIGH_WATER);
            assertThat(saved.getLatestVersion().getId()).isGreaterThan(OLD_ID);

            final UUID composed = composer.compose(TestOrganizations.PRIMARY, AUTHOR, new ComposeContentRequest(UUID.randomUUID(), List.of(
                    new ContentItemRequest(OLD_ID, 1, new BigDecimal("100.00"))))).contentId();
            assertThat(jdbc.queryForObject("SELECT id FROM teoricos.content_items WHERE content_id = ?",
                    Long.class, composed)).isGreaterThan(OLD_ID);
            assertThat(jdbc.queryForObject("SELECT MIN(id) FROM teoricos.item_audit WHERE id <> ?",
                    Long.class, OLD_ID)).isGreaterThan(AUDIT_HIGH_WATER);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.items", Long.class)).isEqualTo(3);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.item_versions", Long.class)).isEqualTo(3);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM teoricos.contents", Long.class)).isEqualTo(2);
        }
    }

    private static Connection ownerConnection() throws SQLException {
        return DriverManager.getConnection(url, MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD);
    }

    private static Flyway flyway(final String target) {
        final var config = Flyway.configure()
                .dataSource(url, MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD)
                .schemas(MigratedPostgres.SCHEMA)
                .defaultSchema(MigratedPostgres.SCHEMA)
                .locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER, "app_password", MigratedPostgres.APP_PASSWORD));
        return (target == null ? config : config.target(target)).load();
    }
}
