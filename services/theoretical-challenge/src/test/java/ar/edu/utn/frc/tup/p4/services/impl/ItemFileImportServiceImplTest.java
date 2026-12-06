package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryRepository;
import ar.edu.utn.frc.tup.p4.services.ItemCategoryService;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemOriginDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.FileImport;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.ImportedRow;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader;
import ar.edu.utn.frc.tup.p4.services.ItemImportService;
import ar.edu.utn.frc.tup.p4.services.ItemImportService.ItemImport;
import jakarta.validation.Validator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.node.JsonNodeFactory;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * HU93 (spike) - La importacion no sabe de formatos: elige el lector por la extension e importa lo que el lector
 * arma, una pregunta por vez.
 *
 * <p>Sin Spring: el validador y el alta de HU84 son mocks, y el lector es el de CSV de verdad. Un lector falso de
 * otro formato prueba que sumar uno no cambia esta clase (patron Strategy).</p>
 */
class ItemFileImportServiceImplTest {

    /** HU111: el curso del banco en el que se cargan las preguntas del test. */
    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000111");
    private static final String AUTHOR = "teacher-hu93";

    /** Un tope chico para probar el de filas sin armar un archivo de 200. */
    private static final int MAX_ROWS = 2;

    /** Un tope chico para probar el de bytes sin armar un archivo de 1 MiB. */
    private static final long MAX_BYTES = 200;

    private static final String CSV = "preguntas.csv";

    private ItemImportService importer;
    private Validator validator;
    private ImportCategories categories;
    private ItemFileImportServiceImpl service;

    @BeforeEach
    void setUp() {
        importer = mock(ItemImportService.class);
        validator = mock(Validator.class);
        categories = new ImportCategories(mock(ItemCategoryRepository.class), mock(ItemCategoryService.class));
        service = serviceWith(List.of(new CsvItemFileReader()));
    }

    @Test
    @DisplayName("HU93: mas filas que el maximo rechaza el archivo entero sin importar ninguna")
    void moreRowsThanTheMaximumRejectsTheWholeFile() {
        assertRejected(CSV, "type,statement,correct_value\nTRUE_FALSE,Uno,true\nTRUE_FALSE,Dos,true\nTRUE_FALSE,Tres,true\n",
                "file: item_import.too_many_rows; max: 2");
        verifyNoInteractions(importer, validator);
    }

    @Test
    @DisplayName("HU93: un archivo con exactamente el maximo de filas se importa entero")
    void exactlyTheMaximumOfRowsIsAccepted() {
        createsEverything();

        final FileImport result = importCsv("type,statement,correct_value\nTRUE_FALSE,Uno,true\nTRUE_FALSE,Dos,true\n");

        assertThat(result.added()).hasSize(MAX_ROWS);
    }

    @Test
    @DisplayName("HU93: las filas vacias que deja Excel al final no cuentan para el tope de filas")
    void trailingBlankRowsDoNotCountForTheMaximum() {
        createsEverything();

        final FileImport result = importCsv("type;statement;correct_value\nTRUE_FALSE;Uno;true\n;;\n;;\n;;\n;;\n");

        assertThat(result.processed()).isEqualTo(1);
        assertThat(result.added()).hasSize(1);
    }

    @Test
    @DisplayName("HU93: un archivo sin ningun byte se rechaza como vacio antes de mirar el formato")
    void anEmptyFileIsRejectedFirst() {
        assertRejected("preguntas.xyz", "", "file: item_import.file.empty");
    }

    @Test
    @DisplayName("HU93: una extension sin lector se rechaza nombrando las admitidas")
    void anUnsupportedExtensionNamesTheAllowedOnes() {
        assertRejected("preguntas.pdf", "algo", "file: item_import.format.unsupported; allowed: csv");
    }

    @ParameterizedTest(name = "[{0}]")
    @NullAndEmptySource
    @ValueSource(strings = {"preguntas", "preguntas.", "csv"})
    @DisplayName("HU93: un nombre sin extension no elige ningun formato")
    void aNameWithoutExtensionIsUnsupported(final String fileName) {
        assertRejected(fileName, "algo", "file: item_import.format.unsupported; allowed: csv");
    }

    @Test
    @DisplayName("HU93: la extension se compara sin mayusculas (.CSV de Windows)")
    void theExtensionIsCaseInsensitive() {
        createsEverything();

        final FileImport result = service.importFile(TestOrganizations.PRIMARY, "PREGUNTAS.CSV", bytes("type,statement,correct_value\n"
                + "TRUE_FALSE,Uno,true\n"), AUTHOR, COURSE);

        assertThat(result.added()).hasSize(1);
    }

    @Test
    @DisplayName("HU93: un archivo mas grande que el tope se rechaza sin leerlo")
    void aFileLargerThanTheLimitIsNotRead() {
        final ItemFileReader txt = new FakeTextReader(List.of());
        final ItemFileImportServiceImpl withText = serviceWith(List.of(new CsvItemFileReader(), txt));

        assertThatThrownBy(() -> withText.importFile(TestOrganizations.PRIMARY, "preguntas.txt", new byte[(int) MAX_BYTES + 1], AUTHOR, COURSE))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected ->
                        assertThat(rejected.getReason()).isEqualTo("file: item_import.file.too_large; max_bytes: 200"));
        assertThat(((FakeTextReader) txt).reads).isZero();
    }

    @Test
    @DisplayName("HU93 / HU108: una fila nueva se crea en un lote sin buscarla y una ya importada va por el camino "
            + "de HU84, con una sola consulta de los origin del archivo")
    void createdAndExistingRowsAreToldApart() {
        // La consulta de una vez contesta que la segunda pregunta ya estaba importada.
        when(importer.importedOrigins(eq(TestOrganizations.PRIMARY), any(), eq(AUTHOR))).thenAnswer(call -> {
            final List<ItemOriginDto> origins = List.copyOf(call.getArgument(1));
            return Set.of(origins.get(1).generationRequestId());
        });
        when(importer.importAllNew(eq(TestOrganizations.PRIMARY), any(), eq(AUTHOR), eq(COURSE))).thenReturn(List.of(new ItemImport(item(10L), true)));
        when(importer.importItem(eq(TestOrganizations.PRIMARY), any(ItemRequestDto.class), eq(AUTHOR), eq(COURSE))).thenReturn(new ItemImport(item(20L), false));

        final FileImport result = importCsv("type,statement,correct_value\nTRUE_FALSE,Uno,true\nTRUE_FALSE,Dos,false\n");

        assertThat(result.processed()).isEqualTo(2);
        assertThat(result.added()).containsExactly(new ImportedRow(2, 10L));
        assertThat(result.duplicates()).containsExactly(new ImportedRow(3, 20L));
        assertThat(result.problems()).isEmpty();
        assertThat(result.rejected()).isZero();
        verify(importer, times(1)).importedOrigins(eq(TestOrganizations.PRIMARY), any(), eq(AUTHOR));
        verify(importer, times(1)).importAllNew(eq(TestOrganizations.PRIMARY), any(), eq(AUTHOR), eq(COURSE));
        verify(importer, times(1)).importItem(eq(TestOrganizations.PRIMARY), any(ItemRequestDto.class), eq(AUTHOR), eq(COURSE));
        verify(importer, never()).importNew(any(), any(ItemRequestDto.class), any(), any());
    }

    @Test
    @DisplayName("HU108: la misma pregunta dos veces en el archivo se crea una vez y la segunda vuelve como existente")
    void theSameQuestionTwiceInTheFileIsCreatedOnce() {
        when(importer.importAllNew(eq(TestOrganizations.PRIMARY), any(), eq(AUTHOR), eq(COURSE))).thenReturn(List.of(new ItemImport(item(10L), true)));
        when(importer.importItem(eq(TestOrganizations.PRIMARY), any(ItemRequestDto.class), eq(AUTHOR), eq(COURSE))).thenReturn(new ItemImport(item(10L), false));

        final FileImport result = importCsv("type,statement,correct_value\nTRUE_FALSE,Uno,true\nTRUE_FALSE,Uno,true\n");

        assertThat(result.added()).containsExactly(new ImportedRow(2, 10L));
        assertThat(result.duplicates()).containsExactly(new ImportedRow(3, 10L));
        verify(importer).importAllNew(eq(TestOrganizations.PRIMARY), argThat(batch -> batch.size() == 1), eq(AUTHOR), eq(COURSE));
    }

    @Test
    @DisplayName("HU108: si el lote no entra, sus filas se importan una por una y cada una termina con su resultado")
    void aFailedBatchFallsBackToOneByOne() {
        when(importer.importAllNew(eq(TestOrganizations.PRIMARY), any(), eq(AUTHOR), eq(COURSE))).thenThrow(new DataIntegrityViolationException("ux_items_author_origin"));
        when(importer.importNew(eq(TestOrganizations.PRIMARY), any(ItemRequestDto.class), eq(AUTHOR), eq(COURSE)))
                .thenReturn(new ItemImport(item(10L), true))
                .thenThrow(new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "origin.course_cohort_id",
                        "item.origin.course_mismatch", Map.of()));

        final FileImport result = importCsv("type,statement,correct_value\nTRUE_FALSE,Uno,true\nTRUE_FALSE,Dos,false\n");

        assertThat(result.added()).containsExactly(new ImportedRow(2, 10L));
        assertThat(result.problems())
                .containsExactly(new RowProblem(3, "origin.course_cohort_id", "item.origin.course_mismatch"));
        verify(importer, times(2)).importNew(eq(TestOrganizations.PRIMARY), any(ItemRequestDto.class), eq(AUTHOR), eq(COURSE));
    }

    @Test
    @DisplayName("HU108: el resultado queda en el orden del archivo aunque las repetidas se importen despues de los lotes")
    void theResultKeepsTheFileOrder() {
        when(importer.importAllNew(eq(TestOrganizations.PRIMARY), any(), eq(AUTHOR), eq(COURSE)))
                .thenReturn(List.of(new ItemImport(item(10L), true), new ItemImport(item(30L), true)));
        when(importer.importItem(eq(TestOrganizations.PRIMARY), any(ItemRequestDto.class), eq(AUTHOR), eq(COURSE))).thenReturn(new ItemImport(item(10L), false));

        final FileImport result = importCsv(
                "type,statement,correct_value\nTRUE_FALSE,Uno,true\nTRUE_FALSE,Uno,true\nTRUE_FALSE,Tres,true\n",
                3);

        assertThat(result.added()).containsExactly(new ImportedRow(2, 10L), new ImportedRow(4, 30L));
        assertThat(result.duplicates()).containsExactly(new ImportedRow(3, 10L));
    }

    @Test
    @DisplayName("HU93 / HU108 (#11430): un rechazo del alta queda como problema de la fila, con la columna de la planilla y la regla que trae como dato")
    void aRejectionOfTheAltaIsAProblemOfTheRow() {
        // El unico rechazo del alta que no es de Bean Validation: la cohorte de origen de otro curso (HU111).
        batchFails();
        when(importer.importNew(eq(TestOrganizations.PRIMARY), any(ItemRequestDto.class), eq(AUTHOR), eq(COURSE))).thenThrow(
                new FieldRuleViolationException(HttpStatus.BAD_REQUEST, "origin.course_cohort_id",
                        "item.origin.course_mismatch", Map.of()));

        final FileImport result = importCsv("type,statement,correct_value\nTRUE_FALSE,Uno,true\n");

        assertThat(result.problems())
                .containsExactly(new RowProblem(2, "origin.course_cohort_id", "item.origin.course_mismatch"));
        assertThat(result.rejected()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU108 (#11430): un rechazo del alta sin campo ni regla rechaza la fila con la regla generica, "
            + "sin mandar su texto como si fuera una regla")
    void aRejectionWithoutFieldIsAGenericRowRejection() {
        batchFails();
        when(importer.importNew(eq(TestOrganizations.PRIMARY), any(ItemRequestDto.class), eq(AUTHOR), eq(COURSE)))
                .thenThrow(new ResponseStatusException(HttpStatus.CONFLICT, "el recurso esta ocupado"));

        final FileImport result = importCsv("type,statement,correct_value\nTRUE_FALSE,Uno,true\n");

        assertThat(result.problems()).containsExactly(new RowProblem(2, "row", "item_import.row.rejected"));
    }

    @Test
    @DisplayName("HU108 (#11430): un mensaje con forma campo: regla sin los datos ya no se lee del texto")
    void aMessageShapedLikeARuleIsNotParsed() {
        batchFails();
        when(importer.importNew(eq(TestOrganizations.PRIMARY), any(ItemRequestDto.class), eq(AUTHOR), eq(COURSE))).thenThrow(
                new ResponseStatusException(HttpStatus.BAD_REQUEST, "origin.course_cohort_id: item.origin.course_mismatch"));

        final FileImport result = importCsv("type,statement,correct_value\nTRUE_FALSE,Uno,true\n");

        assertThat(result.problems()).containsExactly(new RowProblem(2, "row", "item_import.row.rejected"));
    }

    @Test
    @DisplayName("HU93: una fila que no se puede armar no llega al validador ni al alta")
    void aRowThatCannotBeBuiltNeverReachesTheAlta() {
        final FileImport result = importCsv("type,statement\nCONVERSATION,Que opinas?\n");

        assertThat(result.problems()).containsExactly(new RowProblem(2, "type", "item.type.deferred"));
        verifyNoInteractions(importer, validator);
    }

    @Test
    @DisplayName("HU93: una fila con dos problemas cuenta como una sola fila rechazada")
    void aRowWithTwoProblemsCountsOnce() {
        final FileImport result = importCsv("type,statement,numeric_answer,tolerance\nNUMERIC,P,ocho,poca\n");

        assertThat(result.problems()).hasSize(2);
        assertThat(result.rejected()).isEqualTo(1);
    }

    @Test
    @DisplayName("HU93 Strategy: un formato nuevo se importa con solo registrar su lector, sin tocar el servicio")
    void aNewFormatPlugsInWithoutChangingTheService() {
        final ItemRequestDto question = ItemRequestDto.builder()
                .type(ItemType.TRUE_FALSE)
                .statement("HTTP usa TCP")
                .payload(JsonNodeFactory.instance.objectNode())
                .criterion(JsonNodeFactory.instance.objectNode().put("correct_value", true))
                .origin(new ItemOriginDto(UUID.fromString("00000000-0000-0000-0000-000000000007"), 1, null))
                .build();
        final ItemFileImportServiceImpl withText = serviceWith(List.of(new CsvItemFileReader(),
                new FakeTextReader(List.of(ItemFileReader.FileEntry.of(7, question)))));
        when(importer.importAllNew(TestOrganizations.PRIMARY, List.of(question), AUTHOR, COURSE)).thenReturn(List.of(new ItemImport(item(30L), true)));

        final FileImport result = withText.importFile(TestOrganizations.PRIMARY, "preguntas.txt", bytes("una pregunta"), AUTHOR, COURSE);

        assertThat(result.added()).containsExactly(new ImportedRow(7, 30L));
        verify(validator).validate(question);
    }

    @Test
    @DisplayName("HU108: un lector que no arma el origin corta la importacion con el motivo y no importa nada")
    void aReaderWithoutOriginStopsTheImportWithTheReason() {
        final ItemRequestDto withoutOrigin = ItemRequestDto.builder()
                .type(ItemType.TRUE_FALSE)
                .statement("HTTP usa TCP")
                .payload(JsonNodeFactory.instance.objectNode())
                .criterion(JsonNodeFactory.instance.objectNode().put("correct_value", true))
                .build();
        final ItemFileImportServiceImpl withText = serviceWith(List.of(new CsvItemFileReader(),
                new FakeTextReader(List.of(ItemFileReader.FileEntry.of(7, withoutOrigin)))));

        assertThatThrownBy(() -> withText.importFile(TestOrganizations.PRIMARY, "preguntas.txt", bytes("una pregunta"), AUTHOR, COURSE))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("origin de la pregunta 7");
        verifyNoInteractions(importer);
    }

    @Test
    @DisplayName("HU93 Strategy: las extensiones admitidas salen de los lectores registrados, en orden")
    void theAllowedExtensionsComeFromTheReaders() {
        final ItemFileImportServiceImpl withText = serviceWith(List.of(new FakeTextReader(List.of()),
                new CsvItemFileReader()));

        assertThatThrownBy(() -> withText.importFile(TestOrganizations.PRIMARY, "preguntas.pdf", bytes("algo"), AUTHOR, COURSE))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected ->
                        assertThat(rejected.getReason()).isEqualTo("file: item_import.format.unsupported; allowed: csv, txt"));
    }

    @Test
    @DisplayName("HU93 Strategy: dos lectores para la misma extension no dejan arrancar el servicio")
    void twoReadersForTheSameExtensionFailAtStartup() {
        final List<ItemFileReader> clash = List.of(new CsvItemFileReader(), new FakeTextReader(List.of(), "CSV"));

        assertThatThrownBy(() -> serviceWith(clash))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("'CSV'")
                .hasMessageContaining("CsvItemFileReader")
                .hasMessageContaining("FakeTextReader");
    }

    @Test
    @DisplayName("HU93 Strategy: un formato que no es planilla nombra los campos del alta tal cual")
    void aNonTabularFormatKeepsTheRequestFieldNames() {
        assertThat(new FakeTextReader(List.of()).fieldName("criterion.correct_index"))
                .isEqualTo("criterion.correct_index");
    }

    private ItemFileImportServiceImpl serviceWith(final List<ItemFileReader> readers) {
        return new ItemFileImportServiceImpl(readers, importer, validator, categories, MAX_ROWS, MAX_BYTES);
    }

    private void createsEverything() {
        when(importer.importAllNew(eq(TestOrganizations.PRIMARY), any(), eq(AUTHOR), eq(COURSE))).thenAnswer(call -> {
            final List<ItemRequestDto> batch = call.getArgument(1);
            return batch.stream().map(request -> new ItemImport(item(7L), true)).toList();
        });
    }

    /** El lote entero falla, como cuando una de sus filas choca con una regla del alta. */
    private void batchFails() {
        when(importer.importAllNew(eq(TestOrganizations.PRIMARY), any(), eq(AUTHOR), eq(COURSE))).thenThrow(new DataIntegrityViolationException("lote"));
    }

    private FileImport importCsv(final String file) {
        return service.importFile(TestOrganizations.PRIMARY, CSV, bytes(file), AUTHOR, COURSE);
    }

    private FileImport importCsv(final String file, final int maxRows) {
        return new ItemFileImportServiceImpl(List.of(new CsvItemFileReader()), importer, validator, categories, maxRows, MAX_BYTES)
                .importFile(TestOrganizations.PRIMARY, CSV, bytes(file), AUTHOR, COURSE);
    }

    private static ItemResponseDto item(final Long id) {
        return ItemResponseDto.builder().itemId(id).build();
    }

    private static byte[] bytes(final String file) {
        return file.getBytes(StandardCharsets.UTF_8);
    }

    private void assertRejected(final String fileName, final String file, final String message) {
        assertThatThrownBy(() -> service.importFile(TestOrganizations.PRIMARY, fileName, bytes(file), AUTHOR, COURSE))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo(message);
                });
    }

    /** Un formato de texto inventado para el test, que no es planilla: devuelve las entradas que se le dan. */
    private static final class FakeTextReader implements ItemFileReader {

        private final List<FileEntry> entries;
        private final Set<String> extensions;
        private int reads;

        FakeTextReader(final List<FileEntry> fixed) {
            this(fixed, "txt");
        }

        FakeTextReader(final List<FileEntry> fixed, final String extension) {
            this.entries = fixed;
            this.extensions = Set.of(extension);
        }

        @Override
        public Set<String> extensions() {
            return extensions;
        }

        @Override
        public List<FileEntry> read(final byte[] content) {
            reads++;
            return entries;
        }
    }
}
