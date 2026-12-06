package ar.edu.utn.frc.tup.p4.migrations;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.Application;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentSummaryResponse;
import ar.edu.utn.frc.tup.p4.models.QuizMode;
import ar.edu.utn.frc.tup.p4.repositories.ContentRepository;
import ar.edu.utn.frc.tup.p4.services.ContentReadPort;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * HU78 (#7228) - Un contenido compuesto antes de la migracion queda como cuestionario
 * comun ({@code STANDARD}).
 *
 * <p>Reproduce la actualizacion real, no un esquema nuevo: se migra una base hasta la
 * version anterior a HU78, se guardan contenidos con el esquema viejo (sin
 * {@code quiz_mode}), se aplica la migracion de HU78 encima y la aplicacion los lee.
 * Un esquema nuevo probaria solo el DEFAULT de la columna, no las filas que ya existen
 * en produccion.</p>
 *
 * <p>Usa una base propia dentro del contenedor compartido: dejar la compartida a mitad
 * de las migraciones romperia todos los demas tests de Postgres.</p>
 *
 * <p><strong>Necesita Docker.</strong> Sin Docker JUnit saltea la clase, y saltado
 * quiere decir que la actualizacion no se verifico en esa corrida.</p>
 *
 * <p>HU112: la actualizacion historica termina antes del corte de bases vacias. Las lecturas del modelo actual
 * usan otra base migrada desde cero con esos resultados como fixtures de organizacion explicita.</p>
 */
@EnabledIfDockerAvailable
class ContentQuizModeUpgradePostgresTest {

    /** La version de la migracion de HU78: la base arranca justo antes. */
    private static final MigrationVersion HU78 = MigrationVersion.fromVersion("20261008124522");

    private static final String DATABASE = "teoricos_upgrade_78";
    private static final String AUTHOR = "prof-anterior-78";

    /** Contenidos viejos: los dos modos de correccion, las dos escalas, con y sin desafio, y uno dado de baja. */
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

        flyway(versionBefore(HU78)).migrate();
        try (Connection owner = ownerConnection()) {
            assertFalse(hasQuizModeColumn(owner), "la base de partida ya tenia la columna de HU78");
            insertOldContent(owner, OLD_CONTENTS.get(0), "IMMEDIATE", 100, UUID.randomUUID(), null);
            insertOldContent(owner, OLD_CONTENTS.get(1), "DEFERRED", 10, UUID.randomUUID(), null);
            insertOldContent(owner, OLD_CONTENTS.get(2), "IMMEDIATE", 100, null, null);
            insertOldContent(owner, OLD_CONTENTS.get(3), "IMMEDIATE", 10, UUID.randomUUID(), Instant.now());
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

    @Test
    @DisplayName("HU78 #7228: cada contenido anterior a la migracion queda STANDARD en la base")
    void everyContentThatExistedBeforeTheMigrationIsStandard() throws SQLException {
        try (Connection owner = ownerConnection();
             PreparedStatement select = owner.prepareStatement(
                     "SELECT quiz_mode FROM teoricos.contents WHERE id = ?")) {
            for (final UUID content : OLD_CONTENTS) {
                select.setObject(1, content);
                try (ResultSet row = select.executeQuery()) {
                    assertTrue(row.next(), "se perdio el contenido " + content);
                    assertEquals(QuizMode.STANDARD.name(), row.getString(1), "modo del contenido " + content);
                }
            }
        }
    }

    /**
     * Como lee produccion: con el usuario de aplicacion, la entidad validada contra el
     * esquema actualizado y cada lectura que devuelve el modo (#7230).
     */
    @Test
    @DisplayName("HU78 #7228 y #7230: la aplicacion lee los contenidos anteriores como STANDARD en cada lectura")
    void theApplicationReadsTheOldContentsAsStandard() {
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
                assertEquals(QuizMode.STANDARD, contents.findById(content).orElseThrow().getQuizMode(),
                        "entidad " + content);
                assertEquals(QuizMode.STANDARD, reader.read(content).quizMode(), "vistas " + content);
            }
            final List<ContentSummaryResponse> listing =
                    contents.findSummariesByAuthorId(TestOrganizations.PRIMARY, AUTHOR, PageRequest.of(0, 50)).getContent();
            assertEquals(OLD_CONTENTS.size(), listing.size());
            listing.forEach(row -> assertEquals(QuizMode.STANDARD, row.quizMode(), "listado " + row.contentId()));
        }
    }

    /**
     * La ultima migracion anterior a la indicada, buscada y no escrita a mano, para que
     * una migracion agregada mas adelante antes de HU78 no deje este test desactualizado.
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

    private static Connection ownerConnection() throws SQLException {
        return DriverManager.getConnection(url, MigratedPostgres.OWNER_USER, MigratedPostgres.OWNER_PASSWORD);
    }

    private static boolean hasQuizModeColumn(final Connection connection) throws SQLException {
        try (PreparedStatement select = connection.prepareStatement("SELECT 1 FROM information_schema.columns "
                + "WHERE table_schema = 'teoricos' AND table_name = 'contents' AND column_name = 'quiz_mode'");
             ResultSet row = select.executeQuery()) {
            return row.next();
        }
    }

    // Las columnas de contents antes de HU78: el insert que hacia la version previa del servicio.
    private static void insertOldContent(final Connection connection, final UUID id, final String correction,
                                         final int gradeScale, final UUID challenge, final Instant deletedAt)
            throws SQLException {
        try (PreparedStatement insert = connection.prepareStatement("INSERT INTO teoricos.contents "
                + "(id, author_id, total_points, correction, grade_scale, created_at, challenge_id, deleted_at) "
                + "VALUES (?, ?, 100.00, ?, ?, ?, ?, ?)")) {
            insert.setObject(1, id);
            insert.setString(2, AUTHOR);
            insert.setString(3, correction);
            insert.setInt(4, gradeScale);
            insert.setTimestamp(5, Timestamp.from(Instant.now()));
            insert.setObject(6, challenge);
            insert.setTimestamp(7, deletedAt == null ? null : Timestamp.from(deletedAt));
            insert.executeUpdate();
        }
    }
}
