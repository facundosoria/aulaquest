package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.Application;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentSummaryResponse;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.ContentReadPort;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.domain.PageRequest;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU71 - CA3: un contenido compuesto antes de la migracion se lee con escala 100.
 *
 * <p>Reproduce la actualizacion real, no un esquema nuevo: se migra una base hasta
 * la version anterior a HU71, se guardan contenidos con el esquema viejo (sin
 * {@code grade_scale}), despues se aplica la migracion de HU71 encima y la aplicacion
 * los lee. Un esquema nuevo probaria solo el DEFAULT de la columna, no lo que pasa
 * con las filas que ya existen en produccion.</p>
 *
 * <p>Usa una base propia dentro del contenedor compartido: dejar la compartida a
 * mitad de las migraciones romperia todos los demas tests de Postgres.</p>
 *
 * <p><strong>Necesita Docker.</strong> Sin Docker JUnit saltea la clase, y saltado
 * quiere decir que el CA3 no se verifico en esa corrida.</p>
 *
 * <p>HU112: la actualizacion historica termina antes del corte de bases vacias. Las lecturas del modelo actual
 * usan otra base migrada desde cero con esos resultados como fixtures de organizacion explicita.</p>
 */
@EnabledIfDockerAvailable
class ContentGradeScaleUpgradePostgresTest {

    /** La version de la migracion de HU71: la base arranca justo antes. */
    private static final MigrationVersion HU71 = MigrationVersion.fromVersion("20261004140859");

    private static final String DATABASE = "teoricos_upgrade_71";
    private static final String AUTHOR = "prof-anterior-71";

    /** Contenidos viejos: los dos modos de correccion, con y sin desafio, y uno dado de baja. */
    private static final List<UUID> OLD_CONTENTS = List.of(
            UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

    private static String url;
    private static String currentUrl;

    @BeforeAll
    static void anOldDatabaseWithContentsIsUpgraded() throws SQLException {
        MigratedPostgres.start();
        url = MigratedPostgres.url().replaceFirst("/" + MigratedPostgres.SCHEMA + "(\\?|$)", "/" + DATABASE + "$1");
        try (Connection admin = MigratedPostgres.asOwner();
             Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE);
            statement.execute("CREATE DATABASE " + DATABASE);
        }

        flyway(versionBefore(HU71)).migrate();
        try (Connection owner = DriverManager.getConnection(url, MigratedPostgres.OWNER_USER,
                MigratedPostgres.OWNER_PASSWORD)) {
            assertTrue(!hasGradeScaleColumn(owner), "la base de partida ya tenia la columna de HU71");
            insertOldContent(owner, OLD_CONTENTS.get(0), "INMEDIATA", UUID.randomUUID(), null);
            insertOldContent(owner, OLD_CONTENTS.get(1), "DIFERIDA", UUID.randomUUID(), null);
            insertOldContent(owner, OLD_CONTENTS.get(2), "INMEDIATA", null, null);
            insertOldContent(owner, OLD_CONTENTS.get(3), "INMEDIATA", UUID.randomUUID(), Instant.now());
        }

        flyway(HistoricalMigrationFixtures.BEFORE_ORGANIZATIONS).migrate();
        currentUrl = HistoricalMigrationFixtures.currentDatabase(DATABASE + "_current", url, TestOrganizations.PRIMARY,
                List.of("contents"), List.of());
    }

    @AfterAll
    static void dropTheUpgradedDatabase() throws SQLException {
        try (Connection admin = MigratedPostgres.asOwner();
             Statement statement = admin.createStatement()) {
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE + " WITH (FORCE)");
            statement.execute("DROP DATABASE IF EXISTS " + DATABASE + "_current WITH (FORCE)");
        }
    }

    /** CA3 en la base: cada fila que existia antes de la migracion tiene escala 100. */
    @Test
    void everyContentThatExistedBeforeTheMigrationHasScaleAHundred() throws SQLException {
        try (Connection owner = DriverManager.getConnection(url, MigratedPostgres.OWNER_USER,
                MigratedPostgres.OWNER_PASSWORD);
             PreparedStatement select = owner.prepareStatement(
                     "SELECT grade_scale FROM teoricos.contents WHERE id = ?")) {
            for (final UUID content : OLD_CONTENTS) {
                select.setObject(1, content);
                try (ResultSet row = select.executeQuery()) {
                    assertTrue(row.next(), "se perdio el contenido " + content);
                    assertEquals(100, row.getInt(1), "escala del contenido " + content);
                }
            }
        }
    }

    /**
     * CA3 desde la aplicacion, como lee produccion: con el usuario de
     * aplicacion, la entidad validada contra el esquema actualizado y cada lectura que
     * devuelve la escala (HU71 #4756).
     */
    @Test
    void theApplicationReadsTheOldContentsWithScaleAHundred() {
        final String[] args = {
            "--spring.datasource.url=" + currentUrl,
            "--spring.datasource.username=" + MigratedPostgres.APP_USER,
            "--spring.datasource.password=" + MigratedPostgres.APP_PASSWORD,
            "--spring.datasource.driverClassName=org.postgresql.Driver",
            "--spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
            "--spring.jpa.properties.hibernate.default_schema=" + MigratedPostgres.SCHEMA,
            "--spring.jpa.hibernate.ddl-auto=validate",
            "--spring.flyway.enabled=false",
            "--eureka.client.enabled=false",
        };
        try (ConfigurableApplicationContext app = new SpringApplicationBuilder(Application.class)
                .web(WebApplicationType.NONE).run(args)) {
            final ContentRepository contents = app.getBean(ContentRepository.class);
            final ContentReadPort reader = app.getBean(ContentReadPort.class);

            for (final UUID content : OLD_CONTENTS) {
                assertEquals(100, contents.findById(content).orElseThrow().getGradeScale(), "entidad " + content);
                assertEquals(100, contents.findGradeScaleById(content).orElseThrow(), "resultado " + content);
                assertEquals(100, reader.read(content).gradeScale(), "vistas " + content);
            }
            final List<ContentSummaryResponse> listing =
                    contents.findSummariesByAuthorId(TestOrganizations.PRIMARY, AUTHOR, PageRequest.of(0, 50)).getContent();
            assertEquals(OLD_CONTENTS.size(), listing.size());
            listing.forEach(row -> assertEquals(100, row.gradeScale(), "listado " + row.contentId()));
        }
    }

    /**
     * La ultima migracion anterior a la indicada, buscada y no escrita a mano, para que
     * una migracion agregada mas adelante antes de HU71 no deje este test desactualizado.
     *
     * @param version la migracion antes de la que hay que frenar
     * @return la version de la migracion justo anterior
     */
    private static String versionBefore(final MigrationVersion version) {
        return Arrays.stream(flyway(null).info().all())
                .map(MigrationInfo::getVersion)
                .filter(candidate -> candidate != null && candidate.compareTo(version) < 0)
                .max(Comparator.naturalOrder())
                .orElseThrow()
                .getVersion();
    }

    private static Flyway flyway(final String target) {
        final var config = Flyway.configure()
                .dataSource(url, MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD)
                .schemas(MigratedPostgres.SCHEMA)
                .defaultSchema(MigratedPostgres.SCHEMA)
                .locations("classpath:db/migration")
                .placeholders(Map.of("app_user", MigratedPostgres.APP_USER,
                        "app_password", MigratedPostgres.APP_PASSWORD));
        return (target == null ? config : config.target(target)).load();
    }

    private static boolean hasGradeScaleColumn(final Connection connection) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement("SELECT 1 FROM information_schema.columns "
                + "WHERE table_schema = 'teoricos' AND table_name = 'contents' AND column_name = 'grade_scale'");
             ResultSet row = select.executeQuery()) {
            return row.next();
        }
    }

    // Las columnas de contents antes de HU71: el insert que hacia una version previa del servicio.
    private static void insertOldContent(final Connection connection, final UUID id, final String correction,
                                         final UUID challenge, final Instant deletedAt) throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO teoricos.contents "
                + "(id, author_id, total_points, correction, created_at, challenge_id, deleted_at) "
                + "VALUES (?, ?, 100.00, ?, ?, ?, ?)")) {
            insert.setObject(1, id);
            insert.setString(2, AUTHOR);
            insert.setString(3, correction);
            insert.setTimestamp(4, Timestamp.from(Instant.now()));
            insert.setObject(5, challenge);
            insert.setTimestamp(6, deletedAt == null ? null : Timestamp.from(deletedAt));
            insert.executeUpdate();
        }
    }
}
