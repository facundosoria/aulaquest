package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategoryResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemOriginDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.entities.ItemCategoryEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryRepository;
import ar.edu.utn.frc.tup.p4.services.ItemCategoryService;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.CategoryStatus;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.FileImport;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.PreviewCategory;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.PreviewRow;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.PreviewStatus;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import ar.edu.utn.frc.tup.p4.services.ItemImportService;
import ar.edu.utn.frc.tup.p4.services.ItemImportService.ItemImport;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import jakarta.validation.Validator;
import tools.jackson.databind.json.JsonMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * La categoria y subcategoria de cada fila, la importacion de las filas elegidas y la previsualizacion, sobre el
 * servicio real con el banco de categorias y el alta simulados.
 */
class ItemFileImportCategoriesTest {

    private static final UUID COURSE = UUID.fromString("00000000-0000-0000-0000-000000000222");
    private static final String AUTHOR = "teacher-categories";
    private static final String CSV = "preguntas.csv";
    private static final String HEADER = "type,statement,correct_value,category,subcategory\n";

    private ItemImportService importer;
    private ItemCategoryRepository repository;
    private ItemCategoryService categoryService;
    private ItemFileImportServiceImpl service;
    private final List<ItemRequestDto> created = new ArrayList<>();
    private final List<ItemCategoryEntity> live = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong(100);

    @BeforeEach
    void setUp() {
        importer = mock(ItemImportService.class);
        repository = mock(ItemCategoryRepository.class);
        categoryService = mock(ItemCategoryService.class);
        when(repository.findAllByOrganizationIdAndCourseCohortIdAndDeletedAtIsNull(TestOrganizations.PRIMARY, COURSE))
                .thenAnswer(call -> List.copyOf(live));
        when(categoryService.create(eq(TestOrganizations.PRIMARY), anyString(), eq(AUTHOR), eq(COURSE), any()))
                .thenAnswer(call -> {
                    final ItemCategoryEntity category = category(ids.incrementAndGet(), call.getArgument(1), call.getArgument(4));
                    live.add(category);
                    return new ItemCategoryResponse(category.getId(), category.getName(), 0L, category.getParentId());
                });
        when(importer.importAllNew(eq(TestOrganizations.PRIMARY), any(), eq(AUTHOR), eq(COURSE))).thenAnswer(call -> {
            final List<ItemRequestDto> batch = call.getArgument(1);
            created.addAll(batch);
            return batch.stream().map(request -> new ItemImport(ItemResponseDto.builder().itemId(7L).build(), true)).toList();
        });
        service = new ItemFileImportServiceImpl(List.of(new CsvItemFileReader()), importer, mock(Validator.class),
                new ImportCategories(repository, categoryService), 200, 1_000_000);
    }

    @Test
    @DisplayName("Categorias - una categoria y subcategoria que no existen se crean una sola vez y la pregunta va a la subcategoria")
    void missingCategoriesAreCreatedOnceAndTheQuestionGoesToTheSubcategory() {
        final FileImport result = importCsv(HEADER + "TRUE_FALSE,Uno,true,Estructuras,Pilas\n"
                + "TRUE_FALSE,Dos,true,estructuras,PILAS\nTRUE_FALSE,Tres,true,Estructuras,\n");

        assertThat(result.added()).hasSize(3);
        verify(categoryService).create(TestOrganizations.PRIMARY, "Estructuras", AUTHOR, COURSE, null);
        verify(categoryService).create(eq(TestOrganizations.PRIMARY), eq("Pilas"), eq(AUTHOR), eq(COURSE), any(Long.class));
        verify(categoryService, times(2)).create(any(), anyString(), anyString(), any(), any());
        final Long parent = live.getFirst().getId();
        final Long child = live.get(1).getId();
        assertThat(created).extracting(ItemRequestDto::getCategoryIds)
                .containsExactly(List.of(child), List.of(child), List.of(parent));
    }

    @Test
    @DisplayName("Categorias - la categoria A/B y la subcategoria B de A son lugares distintos, aunque se escriban igual")
    void aSlashInANameDoesNotMatchASubcategory() {
        importCsv(HEADER + "TRUE_FALSE,Uno,true,A/B,\nTRUE_FALSE,Dos,true,A,B\n");

        verify(categoryService).create(TestOrganizations.PRIMARY, "A/B", AUTHOR, COURSE, null);
        verify(categoryService).create(TestOrganizations.PRIMARY, "A", AUTHOR, COURSE, null);
        verify(categoryService).create(eq(TestOrganizations.PRIMARY), eq("B"), eq(AUTHOR), eq(COURSE), any(Long.class));
        assertThat(created).extracting(ItemRequestDto::getCategoryIds)
                .containsExactly(List.of(live.get(0).getId()), List.of(live.get(2).getId()));
    }

    @Test
    @DisplayName("Categorias - una pregunta del respaldo JSON queda en todas sus categorias, cada una creada una vez")
    void aJsonQuestionGoesToEveryCategory() {
        final ItemFileImportServiceImpl json = new ItemFileImportServiceImpl(
                List.of(new JsonItemFileReader(JsonMapper.builder().build())), importer, mock(Validator.class),
                new ImportCategories(repository, categoryService), 200, 1_000_000);

        final FileImport result = json.importFile(TestOrganizations.PRIMARY, "respaldo.json", bytes("{\"schema_version\":1,"
                + "\"items\":[{\"type\":\"TRUE_FALSE\",\"statement\":\"Uno\",\"payload\":{},"
                + "\"criterion\":{\"correct_value\":true},\"categories\":[{\"category\":\"Redes\",\"subcategory\":\"TCP\"},"
                + "{\"category\":\"Examen\"},{\"category\":\"redes\",\"subcategory\":\"tcp\"}]}]}"), AUTHOR, COURSE);

        assertThat(result.added()).hasSize(1);
        verify(categoryService, times(3)).create(any(), anyString(), anyString(), any(), any());
        // Redes, TCP y Examen; la tercera es la primera escrita de otra forma y no se repite.
        assertThat(created.getFirst().getCategoryIds()).containsExactly(live.get(1).getId(), live.get(2).getId());
    }

    @Test
    @DisplayName("Categorias - si una de las categorias de una pregunta no se puede crear, la pregunta no se importa")
    void aQuestionWithOneRejectedCategoryIsNotImported() {
        doThrow(new TheoryException(TheoryErrorCode.THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED,
                "name: item.category.limit_reached", Map.of("max", 100)))
                .when(categoryService).create(TestOrganizations.PRIMARY, "Llena", AUTHOR, COURSE, null);
        final ItemFileImportServiceImpl json = new ItemFileImportServiceImpl(
                List.of(new JsonItemFileReader(JsonMapper.builder().build())), importer, mock(Validator.class),
                new ImportCategories(repository, categoryService), 200, 1_000_000);

        final FileImport result = json.importFile(TestOrganizations.PRIMARY, "respaldo.json", bytes("{\"schema_version\":1,"
                + "\"items\":[{\"type\":\"TRUE_FALSE\",\"statement\":\"Uno\",\"payload\":{},"
                + "\"criterion\":{\"correct_value\":true},\"categories\":[{\"category\":\"Libre\"},"
                + "{\"category\":\"Llena\"}]}]}"), AUTHOR, COURSE);

        assertThat(result.added()).isEmpty();
        assertThat(result.problems()).extracting(RowProblem::rule).containsExactly("item.category.limit_reached");
    }

    @Test
    @DisplayName("Categorias - si una de las categorias de una pregunta no entra en el curso, no se crea ninguna")
    void aQuestionWhoseCategoriesDoNotAllFitCreatesNone() {
        for (long id = 1; id < 100; id++) {
            live.add(category(id, "Vieja " + id, null));
        }
        final ItemFileImportServiceImpl json = new ItemFileImportServiceImpl(
                List.of(new JsonItemFileReader(JsonMapper.builder().build())), importer, mock(Validator.class),
                new ImportCategories(repository, categoryService), 200, 1_000_000);

        // Queda lugar para una sola nueva: la pregunta pide dos.
        final FileImport result = json.importFile(TestOrganizations.PRIMARY, "respaldo.json", bytes("{\"schema_version\":1,"
                + "\"items\":[{\"type\":\"TRUE_FALSE\",\"statement\":\"Uno\",\"payload\":{},"
                + "\"criterion\":{\"correct_value\":true},\"categories\":[{\"category\":\"Primera\"},"
                + "{\"category\":\"Segunda\"}]}]}"), AUTHOR, COURSE);

        assertThat(result.added()).isEmpty();
        assertThat(result.problems()).extracting(RowProblem::field, RowProblem::rule)
                .containsExactly(tuple("category", CategoryLimits.CATEGORY_LIMIT));
        verifyNoInteractions(categoryService);
    }

    @Test
    @DisplayName("Categorias - una categoria que ya existe se usa sin crearla, sin distinguir mayusculas ni espacios")
    void anExistingCategoryIsReused() {
        live.add(category(5L, "Redes", null));
        live.add(category(6L, "TCP", 5L));

        importCsv(HEADER + "TRUE_FALSE,Uno,true,  redes ,tcp\n");

        verify(categoryService, never()).create(any(), anyString(), anyString(), any(), any());
        assertThat(created.getFirst().getCategoryIds()).containsExactly(6L);
    }

    @Test
    @DisplayName("Categorias - una fila sin categoria no busca ni crea categorias")
    void aRowWithoutCategoryDoesNotTouchCategories() {
        importCsv(HEADER + "TRUE_FALSE,Uno,true,,\n");

        verifyNoInteractions(repository, categoryService);
        assertThat(created.getFirst().getCategoryIds()).isNull();
    }

    @Test
    @DisplayName("Categorias - una subcategoria sin categoria y un nombre demasiado largo rechazan solo esa fila")
    void badCategoryNamesRejectTheRow() {
        final String longName = "x".repeat(ItemCategoryEntity.NAME_MAX_LENGTH + 1);
        final FileImport result = importCsv(HEADER + "TRUE_FALSE,Uno,true,,Pilas\nTRUE_FALSE,Dos,true," + longName
                + ",\nTRUE_FALSE,Tres,true,Ok," + longName + "\nTRUE_FALSE,Cuatro,true,,\n");

        assertThat(result.problems()).extracting(RowProblem::rowNumber, RowProblem::field, RowProblem::rule)
                .containsExactly(
                        tuple(2L, "category", ImportCategories.CATEGORY_REQUIRED),
                        tuple(3L, "category", ImportCategories.CATEGORY_TOO_LONG),
                        tuple(4L, "subcategory", ImportCategories.SUBCATEGORY_TOO_LONG));
        assertThat(result.added()).extracting(row -> row.rowNumber()).containsExactly(5L);
        verifyNoInteractions(categoryService);
    }

    @Test
    @DisplayName("Categorias - una categoria que el banco no deja crear rechaza solo sus filas, con la regla del banco")
    void aCategoryTheBankRejectsRejectsOnlyItsRows() {
        doThrow(new TheoryException(TheoryErrorCode.THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED,
                "name: item.category.limit_reached", Map.of("max", 100)))
                .when(categoryService).create(TestOrganizations.PRIMARY, "Llena", AUTHOR, COURSE, null);

        final FileImport result = importCsv(HEADER + "TRUE_FALSE,Uno,true,Llena,Sub\nTRUE_FALSE,Dos,true,Libre,\n"
                + "TRUE_FALSE,Tres,true,Llena,\n");

        assertThat(result.problems()).extracting(RowProblem::rowNumber, RowProblem::field, RowProblem::rule)
                .containsExactly(tuple(2L, "category", "item.category.limit_reached"),
                        tuple(4L, "category", "item.category.limit_reached"));
        assertThat(result.added()).extracting(row -> row.rowNumber()).containsExactly(3L);
        // La categoria rechazada se intenta una vez, no una por fila, y su subcategoria ni se intenta.
        verify(categoryService).create(TestOrganizations.PRIMARY, "Llena", AUTHOR, COURSE, null);
        verify(categoryService, never()).create(any(), eq("Sub"), anyString(), any(), any());
    }

    @Test
    @DisplayName("Categorias - si otra importacion crea la categoria en el medio, el choque de nombre la vuelve a buscar")
    void aConcurrentlyCreatedCategoryIsFoundAgain() {
        doAnswer(call -> {
            live.add(category(9L, "Carrera", null));
            throw new TheoryException(TheoryErrorCode.THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED, "name: item.category.name_taken");
        }).when(categoryService).create(TestOrganizations.PRIMARY, "Carrera", AUTHOR, COURSE, null);

        final FileImport result = importCsv(HEADER + "TRUE_FALSE,Uno,true,Carrera,\n");

        assertThat(result.problems()).isEmpty();
        assertThat(created.getFirst().getCategoryIds()).containsExactly(9L);
    }

    @Test
    @DisplayName("Categorias - un 503 del banco al crear la categoria corta la importacion en lugar de culpar a la fila")
    void aServerErrorCreatingTheCategoryIsNotARowProblem() {
        doThrow(new TheoryException(TheoryErrorCode.SERVICE_UNAVAILABLE, "Cursos no responde"))
                .when(categoryService).create(any(), anyString(), anyString(), any(), isNull());

        assertThatThrownBy(() -> importCsv(HEADER + "TRUE_FALSE,Uno,true,Nueva,\n")).isInstanceOf(TheoryException.class);
    }

    @Test
    @DisplayName("Categorias - una pregunta ya importada no crea su categoria: no cambia de lugar (HU84)")
    void anAlreadyImportedQuestionDoesNotCreateItsCategory() {
        when(importer.importedOrigins(any(), any(), any())).thenAnswer(call -> {
            final Collection<ItemOriginDto> origins = call.getArgument(1);
            return Set.of(origins.iterator().next().generationRequestId());
        });
        when(importer.importItem(any(), any(), any(), any()))
                .thenReturn(new ItemImport(ItemResponseDto.builder().itemId(3L).build(), false));

        final FileImport result = importCsv(HEADER + "TRUE_FALSE,Uno,true,Nueva,\n");

        assertThat(result.duplicates()).hasSize(1);
        verifyNoInteractions(categoryService);
    }

    @Test
    @DisplayName("Categorias - una pregunta repetida en el archivo no crea su categoria: va a duplicadas, como en la previsualizacion")
    void aRepeatedQuestionDoesNotCreateItsCategory() {
        when(importer.importItem(any(), any(), any(), any()))
                .thenReturn(new ItemImport(ItemResponseDto.builder().itemId(7L).build(), false));
        final FileImport result = importCsv(HEADER + "TRUE_FALSE,Uno,true,Redes,\nTRUE_FALSE,Uno,true,Otra,\n");

        assertThat(result.duplicates()).hasSize(1);
        verify(categoryService).create(TestOrganizations.PRIMARY, "Redes", AUTHOR, COURSE, null);
        verify(categoryService, never()).create(any(), eq("Otra"), anyString(), any(), any());
    }

    @Test
    @DisplayName("Categorias - la repetida de una pregunta rechazada por su categoria se rechaza igual, no se crea sin"
            + " categoria")
    void aRepeatOfARejectedQuestionIsRejectedToo() {
        doThrow(new TheoryException(TheoryErrorCode.THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED,
                "name: item.category.limit_reached", Map.of("max", 100)))
                .when(categoryService).create(TestOrganizations.PRIMARY, "Llena", AUTHOR, COURSE, null);

        final FileImport result = importCsv(HEADER + "TRUE_FALSE,Uno,true,Llena,\nTRUE_FALSE,Uno,true,Otra,\n");

        assertThat(result.problems()).extracting(RowProblem::rowNumber, RowProblem::field, RowProblem::rule)
                .containsExactly(tuple(2L, "category", "item.category.limit_reached"),
                        tuple(3L, "category", "item.category.limit_reached"));
        assertThat(result.added()).isEmpty();
        assertThat(created).isEmpty();
        verify(importer, never()).importItem(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Seleccion - solo se importan las filas elegidas, y el resumen cuenta solo esas")
    void onlyTheSelectedRowsAreImported() {
        final FileImport result = service.importFile(TestOrganizations.PRIMARY, CSV, bytes(HEADER
                + "TRUE_FALSE,Uno,true,,\nTRUE_FALSE,Dos,true,,\nTRUE_FALSE,Tres,true,,\n"), AUTHOR, COURSE, Set.of(2L, 4L));

        assertThat(result.processed()).isEqualTo(2);
        assertThat(result.added()).extracting(row -> row.rowNumber()).containsExactly(2L, 4L);
        assertThat(created).extracting(ItemRequestDto::getStatement).containsExactly("Uno", "Tres");
    }

    @Test
    @DisplayName("Seleccion - una seleccion vacia o con una fila que no esta en el archivo se rechaza entera")
    void anEmptyOrUnknownSelectionIsRejected() {
        final byte[] file = bytes(HEADER + "TRUE_FALSE,Uno,true,,\n");
        assertThatThrownBy(() -> service.importFile(TestOrganizations.PRIMARY, CSV, file, AUTHOR, COURSE, Set.of()))
                .isInstanceOfSatisfying(ResponseStatusException.class, rejected -> {
                    assertThat(rejected.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rejected.getReason()).isEqualTo("rows: item_import.rows.empty");
                });
        assertThatThrownBy(() -> service.importFile(TestOrganizations.PRIMARY, CSV, file, AUTHOR, COURSE, Set.of(2L, 9L, 7L)))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        rejected -> assertThat(rejected.getReason()).isEqualTo("rows: item_import.rows.unknown; rows: 7, 9"));
        verifyNoInteractions(importer);
    }

    @Test
    @DisplayName("Previsualizacion - dice el estado de cada pregunta y de sus categorias sin crear nada")
    void thePreviewTellsEachStatusWithoutCreatingAnything() {
        live.add(category(5L, "Redes", null));
        when(importer.importedOrigins(any(), any(), any())).thenAnswer(call -> {
            final Collection<ItemOriginDto> origins = call.getArgument(1);
            // La primera valida ("Uno") ya estaba importada.
            return Set.of(origins.iterator().next().generationRequestId());
        });

        final List<PreviewRow> rows = service.preview(TestOrganizations.PRIMARY, CSV, bytes(HEADER
                + "TRUE_FALSE,Uno,true,Redes,TCP\nTRUE_FALSE,Dos,true,Nueva,\nTRUE_FALSE,Dos,true,Nueva,\n"
                + "TRUE_FALSE,Tres,quizas,,\nTRUE_FALSE,Cuatro,true,,Huérfana\n"), AUTHOR, COURSE);

        assertThat(rows).extracting(PreviewRow::rowNumber, PreviewRow::status, row -> first(row).categoryStatus(),
                row -> first(row).subcategoryStatus()).containsExactly(
                tuple(2L, PreviewStatus.DUPLICATE, CategoryStatus.EXISTING, CategoryStatus.NEW),
                tuple(3L, PreviewStatus.VALID, CategoryStatus.NEW, null),
                tuple(4L, PreviewStatus.DUPLICATE, CategoryStatus.NEW, null),
                tuple(5L, PreviewStatus.INVALID, null, null),
                // La subcategoria huerfana no se crearia: no se informa NEW (revision del #210).
                tuple(6L, PreviewStatus.INVALID, null, null));
        assertThat(rows.get(3).categories()).isEmpty();
        assertThat(rows.get(3).problems()).extracting(RowProblem::rule).containsExactly(ItemRowMapper.CORRECT_VALUE_INVALID);
        assertThat(rows.get(4).problems()).extracting(RowProblem::rule).containsExactly(ImportCategories.CATEGORY_REQUIRED);
        assertThat(rows.get(1).request().getStatement()).isEqualTo("Dos");
        assertThat(rows.get(3).request().getStatement()).isEqualTo("Tres");
        verifyNoInteractions(categoryService);
        verify(importer, never()).importAllNew(any(), any(), any(), any());
        verify(importer, never()).importItem(any(), any(), any(), any());
        verify(importer, never()).importNew(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Previsualizacion - avisa que una categoria o subcategoria nueva ya no entra en el curso, sin crear nada")
    void thePreviewWarnsWhenANewCategoryWouldPassTheLimit() {
        // 98 categorias mas "Llena": 99 de 100.
        for (long id = 1; id < ItemCategoryServiceImpl.MAX_CATEGORIES_PER_COURSE - 1; id++) {
            live.add(category(id, "Existente " + id, null));
        }
        final long full = 500L;
        live.add(category(full, "Llena", null));
        for (long id = 1; id <= ItemCategoryServiceImpl.MAX_SUBCATEGORIES_PER_CATEGORY; id++) {
            live.add(category(full + id, "Sub " + id, full));
        }

        final List<PreviewRow> rows = service.preview(TestOrganizations.PRIMARY, CSV, bytes(HEADER
                + "TRUE_FALSE,Uno,true,Primera nueva,\nTRUE_FALSE,Dos,true,Segunda nueva,\n"
                + "TRUE_FALSE,Tres,true,primera NUEVA,\nTRUE_FALSE,Cuatro,true,Llena,Otra sub\n"
                + "TRUE_FALSE,Cinco,true,Llena,Sub 3\nTRUE_FALSE,Seis,true,Existente 7,Nueva sub\n"), AUTHOR, COURSE);

        // Entra una sola categoria nueva (99 + 1 = 100): la primera del archivo, tambien escrita de otra forma.
        assertThat(rows).extracting(PreviewRow::status).containsOnly(PreviewStatus.VALID);
        assertThat(rows.get(0).warnings()).isEmpty();
        assertThat(rows.get(1).warnings()).extracting(RowProblem::field, RowProblem::rule)
                .containsExactly(tuple("category", CategoryLimits.CATEGORY_LIMIT));
        assertThat(rows.get(2).warnings()).isEmpty();
        assertThat(rows.get(3).warnings()).extracting(RowProblem::field, RowProblem::rule)
                .containsExactly(tuple("subcategory", CategoryLimits.SUBCATEGORY_LIMIT));
        // Una subcategoria que ya existe no suma, y una categoria con lugar acepta subcategorias nuevas.
        assertThat(rows.get(4).warnings()).isEmpty();
        assertThat(rows.get(5).warnings()).isEmpty();
        verifyNoInteractions(categoryService);
    }

    @Test
    @DisplayName("Previsualizacion - una pregunta que no entra no ocupa cupo: la de abajo no recibe un aviso de mas")
    void aQuestionThatDoesNotFitDoesNotTakeRoom() {
        for (long id = 1; id < ItemCategoryServiceImpl.MAX_CATEGORIES_PER_COURSE; id++) {
            live.add(category(id, "Existente " + id, null));
        }
        final ItemFileImportServiceImpl json = new ItemFileImportServiceImpl(
                List.of(new JsonItemFileReader(JsonMapper.builder().build())), importer, mock(Validator.class),
                new ImportCategories(repository, categoryService), 200, 1_000_000);

        // Queda lugar para una sola nueva: la primera pregunta pide dos y no se importaria, asi que la segunda entra.
        final List<PreviewRow> rows = json.preview(TestOrganizations.PRIMARY, "respaldo.json", bytes("{\"schema_version\":1,"
                + "\"items\":[{\"type\":\"TRUE_FALSE\",\"statement\":\"Uno\",\"payload\":{},"
                + "\"criterion\":{\"correct_value\":true},\"categories\":[{\"category\":\"Primera\"},"
                + "{\"category\":\"Segunda\"}]},{\"type\":\"TRUE_FALSE\",\"statement\":\"Dos\",\"payload\":{},"
                + "\"criterion\":{\"correct_value\":true},\"categories\":[{\"category\":\"Tercera\"}]}]}"), AUTHOR, COURSE);

        assertThat(rows.get(0).warnings()).extracting(RowProblem::rule).containsExactly(CategoryLimits.CATEGORY_LIMIT);
        assertThat(rows.get(1).warnings()).isEmpty();
    }

    @Test
    @DisplayName("Categorias - la regla de un rechazo del banco se lee de su motivo, y uno sin regla es generico")
    void theRuleOfARejectionComesFromItsReason() {
        assertThat(ImportCategories.ruleOf(new TheoryException(TheoryErrorCode.THEORY_ITEM_CATEGORY_TOO_DEEP,
                "parent_id: item.category.too_deep"))).isEqualTo("item.category.too_deep");
        assertThat(ImportCategories.ruleOf(new TheoryException(TheoryErrorCode.THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED,
                "name: item.category.limit_reached; max: 100"))).isEqualTo("item.category.limit_reached");
        assertThat(ImportCategories.ruleOf(new TheoryException(TheoryErrorCode.THEORY_ITEM_CATEGORY_TOO_DEEP,
                "No se pudo"))).isEqualTo(ImportCategories.CATEGORY_REJECTED);
    }

    /** La primera categoria de una fila, o una vacia si no tiene: asi la tabla de arriba se lee igual para todas. */
    private static PreviewCategory first(final PreviewRow row) {
        return row.categories().isEmpty() ? new PreviewCategory(null, null, null, null) : row.categories().getFirst();
    }

    private FileImport importCsv(final String file) {
        return service.importFile(TestOrganizations.PRIMARY, CSV, bytes(file), AUTHOR, COURSE);
    }

    private static ItemCategoryEntity category(final Long id, final String name, final Long parentId) {
        final ItemCategoryEntity category = new ItemCategoryEntity(TestOrganizations.PRIMARY, COURSE, AUTHOR, name,
                Instant.parse("2026-11-10T12:00:00Z"));
        category.setId(id);
        category.setParentId(parentId);
        return category;
    }

    private static byte[] bytes(final String file) {
        return file.getBytes(StandardCharsets.UTF_8);
    }
}
