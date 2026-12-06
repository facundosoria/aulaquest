package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.junit.jupiter.EnabledIfDockerAvailable;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * HU108 (#8213) - Por que camino entra cada pregunta de un archivo, contra PostgreSQL de verdad.
 *
 * <p><strong>Necesita Docker.</strong> El resultado de una importacion es el mismo con lotes o fila por fila, asi
 * que {@link ItemFileImportPostgresTest} no distingue un camino del otro. Aca un spy sobre {@link ItemImportService}
 * cuenta las llamadas: el lote de las preguntas nuevas, el camino completo de HU84 para las que ya estaban y la
 * vuelta fila por fila cuando un lote no entra. El choque que deshace el lote es el de {@code ux_items_author_origin},
 * que H2 no tiene. Usa el pool chico y cierra el contexto al terminar, como {@link ItemImportPostgresTest}.</p>
 */
@EnabledIfDockerAvailable
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ItemFileImportBatchPostgresTest {

    /** HU111: el curso del banco en el que se cargan las preguntas del test. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");
    private static final String TEACHER = "teacher-hu108-batch";

    private static final String HEADER = "type,statement,option_1,option_2,correct_option,correct_value,numeric_answer,"
            + "tolerance\n";

    /** La primera pregunta de {@link #FILE}, en la fila 2 de la planilla. */
    private static final String FIRST_ROW = "TRUE_FALSE,HTTP funciona sobre TCP,,,,true,,\n";

    /** Tres preguntas de tipos distintos: cada una tiene su origen derivado del contenido. */
    private static final String FILE = HEADER + FIRST_ROW
            + "MULTIPLE_CHOICE,Que estructura sigue LIFO?,Cola,Pila,2,,,\n"
            + "NUMERIC,Cuantos bits tiene un byte?,,,,,8,0\n";

    /** Las filas de datos de {@link #FILE}. */
    private static final int QUESTIONS = 3;

    /** La fila de {@link #FIRST_ROW}: la 1 es el encabezado. */
    private static final long FIRST_ROW_NUMBER = 2;

    @Autowired
    private ItemFileImportService imports;
    @MockitoSpyBean
    private ItemImportService importer;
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
    @DisplayName("HU108 (#8213): las preguntas nuevas de un archivo entran en un solo lote, sin ir fila por fila")
    void newQuestionsGoInASingleBatch() {
        final FileImport result = upload(FILE);

        assertThat(result.added()).hasSize(QUESTIONS);
        verify(importer).importAllNew(eq(TestOrganizations.PRIMARY), argThat((List<ItemRequestDto> batch) -> batch.size() == QUESTIONS), eq(TEACHER),
                eq(COURSE));
        verify(importer, never()).importNew(any(), any(), any(), any());
        verify(importer, never()).importItem(any(), any(), any(), any());
    }

    @Test
    @DisplayName("HU108 (#8213): volver a subir el mismo archivo no arma lotes; cada pregunta sigue el camino de HU84")
    void uploadingTheSameFileAgainSkipsTheBatches() {
        upload(FILE);
        clearInvocations(importer);

        final FileImport again = upload(FILE);

        assertThat(again.added()).isEmpty();
        assertThat(again.duplicates()).hasSize(QUESTIONS);
        verify(importer, never()).importAllNew(any(), any(), any(), any());
        verify(importer, times(QUESTIONS)).importItem(eq(TestOrganizations.PRIMARY), any(), eq(TEACHER), eq(COURSE));
        assertThat(liveItems()).isEqualTo(QUESTIONS);
    }

    @Test
    @DisplayName("HU108 (#8213): si otra subida crea una pregunta entre la consulta y el lote, el lote se deshace y "
            + "cada fila se importa sola con su resultado")
    void aBatchThatCollidesIsRetriedRowByRow() {
        upload(HEADER + FIRST_ROW);
        clearInvocations(importer);
        // La carrera: la consulta no ve la pregunta, como si la otra subida la hubiera creado justo despues.
        doReturn(Set.of()).when(importer).importedOrigins(any(), any(), any());

        final FileImport result = upload(FILE);

        verify(importer).importAllNew(eq(TestOrganizations.PRIMARY), argThat((List<ItemRequestDto> batch) -> batch.size() == QUESTIONS), eq(TEACHER),
                eq(COURSE));
        verify(importer, times(QUESTIONS)).importNew(eq(TestOrganizations.PRIMARY), any(), eq(TEACHER), eq(COURSE));
        assertThat(result.problems()).isEmpty();
        assertThat(result.added()).hasSize(QUESTIONS - 1);
        assertThat(result.duplicates()).extracting(ImportedRow::rowNumber).containsExactly(FIRST_ROW_NUMBER);
        assertThat(liveItems()).isEqualTo(QUESTIONS);
    }

    private FileImport upload(final String csv) {
        return imports.importFile(TestOrganizations.PRIMARY, "preguntas.csv", csv.getBytes(StandardCharsets.UTF_8), TEACHER, COURSE);
    }

    private int liveItems() {
        final Integer rows = jdbc.queryForObject("SELECT count(*) FROM teoricos.items WHERE author_id = ? "
                + "AND deleted_at IS NULL", Integer.class, TEACHER);
        return rows == null ? 0 : rows;
    }
}
