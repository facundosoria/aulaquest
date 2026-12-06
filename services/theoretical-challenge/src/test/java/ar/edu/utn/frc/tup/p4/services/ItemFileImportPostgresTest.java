package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.FileImport;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.ImportedRow;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU93 (spike) - Dos subidas simultaneas del mismo archivo contra PostgreSQL de verdad.
 *
 * <p><strong>Necesita Docker.</strong> La importacion no tiene un lock propio: se apoya en el alta de HU84,
 * que resuelve la carrera con el indice unico parcial {@code ux_items_author_origin}. Ese indice H2 no lo
 * tiene, asi que la prueba solo vale contra PostgreSQL. Usa el pool chico y cierra el contexto al terminar,
 * como {@link ItemImportPostgresTest}.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ItemFileImportPostgresTest {

    /** HU111: el curso del banco en el que se cargan las preguntas del test. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");
    private static final String TEACHER = "teacher-hu93-pg";

    /** Cuantas subidas del mismo archivo se largan juntas. */
    private static final int UPLOADS = 2;

    /** Cuanto se espera, como mucho, a que terminen. */
    private static final long TIMEOUT_SECONDS = 30;

    /** Tres preguntas de tipos distintos: cada una tiene su origen derivado del contenido. */
    private static final String FILE = "type,statement,option_1,option_2,correct_option,correct_value,numeric_answer,"
            + "tolerance\n"
            + "TRUE_FALSE,HTTP funciona sobre TCP,,,,true,,\n"
            + "MULTIPLE_CHOICE,Que estructura sigue LIFO?,Cola,Pila,2,,,\n"
            + "NUMERIC,Cuantos bits tiene un byte?,,,,,8,0\n";

    /** Las filas de datos de {@link #FILE}. */
    private static final int QUESTIONS = 3;

    @Autowired
    private ItemFileImportService imports;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void postgres(final DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", MigratedPostgres::url);
        registry.add("spring.datasource.username", () -> MigratedPostgres.APP_USER);
        registry.add("spring.datasource.password", () -> MigratedPostgres.APP_PASSWORD);
        registry.add("spring.datasource.driverClassName", () -> "org.postgresql.Driver");
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> MigratedPostgres.SCHEMA);
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("spring.flyway.enabled", () -> "false");
        // Una conexion por subida simultanea, y ninguna de mas mientras el contexto vive.
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> String.valueOf(UPLOADS));
        registry.add("spring.datasource.hikari.minimum-idle", () -> "1");
    }

    @AfterEach
    void cleanUp() throws SQLException {
        // El usuario de aplicacion no puede borrar (HU20): limpia el dueno.
        try (Connection owner = MigratedPostgres.asOwner();
             Statement statement = owner.createStatement()) {
            statement.execute("DELETE FROM teoricos.item_audit WHERE author_id = '" + TEACHER + "'");
            statement.execute("DELETE FROM teoricos.item_versions WHERE item_id IN "
                    + "(SELECT id FROM teoricos.items WHERE author_id = '" + TEACHER + "')");
            statement.execute("DELETE FROM teoricos.items WHERE author_id = '" + TEACHER + "'");
        }
    }

    @Test
    @DisplayName("HU93 CA2: dos subidas simultaneas del mismo archivo dejan cada pregunta una sola vez")
    void simultaneousUploadsLeaveEachQuestionOnce() throws Exception {
        final List<FileImport> done = uploadTogether();

        assertThat(done).allSatisfy(result -> {
            assertThat(result.processed()).isEqualTo(QUESTIONS);
            assertThat(result.problems()).isEmpty();
        });
        // Entre las dos subidas, cada fila se crea una vez y la otra la encuentra.
        assertThat(done.stream().mapToInt(result -> result.added().size()).sum()).isEqualTo(QUESTIONS);
        assertThat(done.stream().mapToInt(result -> result.duplicates().size()).sum()).isEqualTo(QUESTIONS);
        assertThat(itemsOf(done.getFirst())).isEqualTo(itemsOf(done.getLast()));
        assertThat(liveItems()).isEqualTo(QUESTIONS);
    }

    @Test
    @DisplayName("HU93 CA2: el origen derivado del contenido queda guardado en la base, con la posicion fija")
    void theDerivedOriginIsStored() {
        imports.importFile(TestOrganizations.PRIMARY, "preguntas.csv", FILE.getBytes(StandardCharsets.UTF_8), TEACHER, COURSE);

        final List<Integer> positions = jdbc.queryForList("SELECT origin_position FROM teoricos.items "
                + "WHERE author_id = ? AND origin_generation_request_id IS NOT NULL", Integer.class, TEACHER);
        assertThat(positions).hasSize(QUESTIONS).containsOnly(1);
        final Integer origins = jdbc.queryForObject("SELECT count(DISTINCT origin_generation_request_id) "
                + "FROM teoricos.items WHERE author_id = ?", Integer.class, TEACHER);
        assertThat(origins).isEqualTo(QUESTIONS);
    }

    private List<FileImport> uploadTogether() throws InterruptedException {
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(UPLOADS);
        try {
            final Callable<FileImport> uploadOnce = () -> {
                start.await();
                return imports.importFile(TestOrganizations.PRIMARY, "preguntas.csv", FILE.getBytes(StandardCharsets.UTF_8), TEACHER, COURSE);
            };
            final List<Future<FileImport>> results = new ArrayList<>();
            for (int i = 0; i < UPLOADS; i++) {
                results.add(pool.submit(uploadOnce));
            }
            // Las dos esperan en el latch: se largan juntas para que la primera fila choque.
            start.countDown();
            return results.stream().map(ItemFileImportPostgresTest::resultOf).toList();
        } finally {
            pool.shutdownNow();
        }
    }

    /** Las preguntas de una subida, por numero de fila, sin importar si las creo o las encontro. */
    private static List<Long> itemsOf(final FileImport result) {
        final List<ImportedRow> rows = new ArrayList<>(result.added());
        rows.addAll(result.duplicates());
        return rows.stream().sorted((left, right) -> Long.compare(left.rowNumber(), right.rowNumber()))
                .map(ImportedRow::itemId).toList();
    }

    private int liveItems() {
        final Integer rows = jdbc.queryForObject("SELECT count(*) FROM teoricos.items WHERE author_id = ? "
                + "AND deleted_at IS NULL", Integer.class, TEACHER);
        return rows == null ? 0 : rows;
    }

    private static FileImport resultOf(final Future<FileImport> future) {
        try {
            return future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw new AssertionError("una subida fallo en lugar de devolver el resumen", failure);
        }
    }
}
