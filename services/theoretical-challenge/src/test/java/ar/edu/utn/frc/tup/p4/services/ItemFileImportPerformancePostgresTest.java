package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.migrations.MigratedPostgres;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.FileImport;
import ar.edu.utn.frc.tup.p4.services.impl.XlsxTestFiles;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * HU108 (#8213) - El p95 de importar un archivo de 200 preguntas, contra PostgreSQL de verdad.
 *
 * <p><strong>Necesita Docker.</strong> Cada medicion es un XLSX de 200 preguntas nuevas de los 5 tipos: el formato
 * mas caro de leer y el caso mas caro de importar, porque cada fila pasa por las reglas del alta, el alta (en lotes
 * nuevos, despues de buscar de una vez los origin ya importados) y la auditoria de HU34. Se mide en el servicio, como HU113: la
 * pertenencia al curso (HU111) es una llamada a Cursos que no depende del archivo.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ItemFileImportPerformancePostgresTest {

    private static final Logger LOG = LoggerFactory.getLogger(ItemFileImportPerformancePostgresTest.class);

    /** HU111: el curso del banco en el que se cargan las preguntas del test. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000308");
    private static final String TEACHER = "teacher-hu108-p95";

    /** Las preguntas de cada archivo: el tope de {@code app.import.max-questions}. */
    private static final int QUESTIONS = 200;

    /** El limite del p95 que pide HU108, en milisegundos. */
    private static final long P95_LIMIT_MILLIS = 3_000;

    /** Archivos que no se miden, para que el primero no pague la preparacion. */
    private static final int WARMUP = 2;

    /** Archivos medidos. Con 20, el p95 es el segundo peor valor. */
    private static final int SAMPLES = 20;

    /** Percentil que se mide. */
    private static final double PERCENTILE = 0.95;

    private static final List<String> HEADER = List.of("type", "statement", "option_1", "option_2", "option_3",
            "correct_option", "correct_value", "accepted_answers", "numeric_answer", "tolerance", "instructions");

    @Autowired
    private ItemFileImportService imports;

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
        registry.add("spring.datasource.hikari.maximum-pool-size", () -> "2");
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
    @DisplayName("HU108 (#8213): un XLSX de 200 preguntas nuevas se importa en PostgreSQL con p95 menor a 3 segundos")
    void theP95OfImportingTwoHundredQuestionsIsUnderThreeSeconds() {
        for (int file = 0; file < WARMUP; file++) {
            imports.importFile(TestOrganizations.PRIMARY, "preguntas.xlsx", xlsx(file), TEACHER, COURSE);
        }
        final List<Long> millis = new ArrayList<>();
        for (int file = WARMUP; file < WARMUP + SAMPLES; file++) {
            final byte[] content = xlsx(file);
            final long begin = System.nanoTime();
            final FileImport result = imports.importFile(TestOrganizations.PRIMARY, "preguntas.xlsx", content, TEACHER, COURSE);
            millis.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - begin));
            assertThat(result.added()).as("cada archivo crea sus 200 preguntas").hasSize(QUESTIONS);
        }
        millis.sort(Long::compare);
        final long p95 = millis.get((int) Math.ceil(SAMPLES * PERCENTILE) - 1);
        LOG.info("[HU108] Importacion de {} preguntas: p95={} ms, mediciones={}", QUESTIONS, p95, millis);

        assertThat(p95).as("p95 en ms: %s", millis).isLessThan(P95_LIMIT_MILLIS);
    }

    /**
     * Un archivo de 200 preguntas que ningun otro archivo del test repite: cada enunciado lleva su numero.
     *
     * @param file el numero de archivo
     * @return el XLSX
     */
    private static byte[] xlsx(final int file) {
        final List<List<?>> rows = new ArrayList<>();
        rows.add(HEADER);
        for (int index = 0; index < QUESTIONS; index++) {
            final String statement = "Pregunta " + file + "-" + index;
            rows.add(switch (index % 5) {
                case 0 -> row("MULTIPLE_CHOICE", statement, "A", "B", "C", 2);
                case 1 -> row("TRUE_FALSE", statement, null, null, null, null, true);
                case 2 -> row("SHORT_ANSWER", statement, null, null, null, null, null, "uno|dos");
                case 3 -> row("NUMERIC", statement, null, null, null, null, null, null, 3.142, 0.001);
                default -> row("OPEN_ANSWER", statement, null, null, null, null, null, null, null, null, "Justifica");
            });
        }
        return XlsxTestFiles.of(rows.toArray(List<?>[]::new));
    }

    private static List<Object> row(final Object... values) {
        return Arrays.asList(values);
    }
}
