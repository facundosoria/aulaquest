package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemFileFormatResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemFileImportPreviewResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemFileImportResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.FileImport;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.ImportedRow;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.PreviewRow;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.PreviewStatus;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService.RowProblem;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * HU93 (spike) - Importar preguntas al banco desde un archivo.
 *
 * <p>HU108 la lleva a produccion con CSV y XLSX. El formato lo elige el servicio por la extension y el
 * controller no sabe de formatos. Responde 200 aunque haya filas rechazadas, porque la importacion es parcial
 * (escenario 2): el resumen dice que paso con cada fila. Solo responde 400 cuando el archivo entero no se
 * puede leer.</p>
 */
@CoursesUnavailableResponse
@RestController
@RequestMapping(value = "${app.endpoints.items}", produces = "application/json")
public class ItemFileImportController {

    /** La importacion fila por fila. */
    private final ItemFileImportService imports;

    /** HU111: se importa al banco de un curso del que el profesor es docente. */
    private final CourseBankGuard courseBankGuard;

    /**
     * Crea el controller.
     *
     * @param service el servicio de importacion
     * @param guard   HU111: la pertenencia del profesor al curso
     */
    public ItemFileImportController(final ItemFileImportService service, final CourseBankGuard guard) {
        this.imports = service;
        this.courseBankGuard = guard;
    }

    /**
     * Importa al banco del profesor las preguntas de un archivo.
     *
     * @param professor el profesor, de la identidad del gateway
     * @param file      el archivo
     * @param cohortId  HU111: el curso del banco al que se importa
     * @param rows      las filas elegidas en la previsualizacion, o {@code null} para importar todas
     * @return 200 con el resumen de cada fila
     */
    @Operation(
            summary = "Importar preguntas al banco desde CSV, XLSX, JSON, Moodle XML o GIFT (HU93, HU108, HU109, HU114)",
            description = "Crea en el banco del profesor una pregunta por fila, o por pregunta de Moodle. El formato sale "
                    + "de la extension: .json es el respaldo exportado con schema_version=1 e items; conserva payload y "
                    + "criterion, ignora ids y versiones de origen y valida cada pregunta como en el alta manual. "
                    + ".xml es Moodle XML; .gift y .txt son GIFT (solo UTF-8). En Moodle, multichoice de "
                    + "una correcta, truefalse, shortanswer, numerical, essay, matching (una subpregunta sin texto es un "
                    + "distractor) y ordering de todo o nada se importan; lo que el banco no representa "
                    + "igual (varias correctas, fracciones parciales, imagenes...) se rechaza con item_import.moodle.*, "
                    + "los enunciados en HTML se guardan como texto, el XML no admite DOCTYPE, row_number es la posicion "
                    + "de la pregunta y question_name su nombre de Moodle. "
                    + "En una planilla: .csv o .xlsx (primera hoja, el valor de cada celda y nunca la formula; un numero "
                    + "escrito como texto que se lee distinto en espanol y en ingles, como 1.000, se rechaza con "
                    + "item_import.number.ambiguous, y una celda con error de Excel con item_import.cell.error). La "
                    + "plantilla esta en GET /items/imports/template. Tipos de una planilla: MULTIPLE_CHOICE, "
                    + "TRUE_FALSE, SHORT_ANSWER, NUMERIC, OPEN_ANSWER, MATCHING y ORDERING. Columnas: type, statement, "
                    + "option_1 a option_6, correct_option (desde 1), correct_value (true/false), accepted_answers "
                    + "(separadas por |), numeric_answer, tolerance, instructions, matching_pairs (izquierda -> derecha, "
                    + "separados por |), matching_distractors, ordering_items (en el orden correcto, separados por |), "
                    + "category, subcategory, rubric (rubrica de texto de una abierta) y ai_correction (true/false, "
                    + "HU123; otro valor: item_import.ai_correction.invalid). Categoria y subcategoria son "
                    + "opcionales en todos los formatos (en JSON, categories: todas las de la pregunta, cada una con "
                    + "category y subcategory; en Moodle XML y GIFT "
                    + "la categoria de Moodle, sin $course$ ni top, sus dos primeros niveles): se buscan por nombre en el "
                    + "banco del curso sin distinguir mayusculas y la que no existe se crea al importar, con las reglas "
                    + "del alta de categorias. Una subcategoria sin categoria se rechaza con "
                    + "item_import.subcategory.category_required y una categoria que no se puede crear rechaza solo sus "
                    + "filas. Una pregunta que ya estaba importada no cambia de categoria. ?rows=2,5 importa solo esas "
                    + "filas de la previsualizacion (POST /items/imports/preview); sin rows se importan todas. "
                    + "En un CSV, separador ',' o ';', que tambien fija los "
                    + "numeros: con ';' el punto es de miles y la coma decimal (1.234,5); con ',' al reves (1,234.5). "
                    + "Una pregunta importada queda con origin.source FILE (HU108). La importacion "
                    + "es parcial: una "
                    + "fila invalida se informa con su motivo y las demas se importan. Una pregunta importada antes "
                    + "no se repite: se informa en 'duplicates' con su id (HU84). Responde 200 aunque haya filas "
                    + "rechazadas. HU111: ?cohortId= es obligatorio y las preguntas quedan en ese curso; el profesor "
                    + "tiene que ser docente del curso con escritura (403 si no, 503 si Cursos no responde). Se "
                    + "valida una vez, antes de leer el archivo.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Resumen de la importacion, fila por fila",
                    content = @Content(schema = @Schema(implementation = ItemFileImportResponse.class))),
            @ApiResponse(responseCode = "400", description = "El archivo entero no se puede leer: vacio "
                    + "('file: item_import.file.empty'), formato no admitido "
                    + "('file: item_import.format.unsupported; allowed: csv, gift, json, txt, xlsx, xml'), muy grande "
                    + "('file: item_import.file.too_large'), un CSV, JSON o GIFT que no esta en UTF-8 "
                    + "('file: item_import.file.encoding': guardar como 'CSV UTF-8'), mal formado, un XLSX que no se "
                    + "puede abrir (incluido un zip bomb), un XML con DOCTYPE o que no es de Moodle, o un GIFT sin preguntas "
                    + "('file: item_import.file.malformed'), un JSON mal formado o con version de esquema no admitida, "
                    + "sin las columnas obligatorias "
                    + "('file: item_import.header.missing; columns: type'), con columnas que no existen "
                    + "('file: item_import.header.unknown; columns: ...') o con mas filas que el maximo "
                    + "('file: item_import.too_many_rows; max: 200'). Tambien con rows vacio "
                    + "('rows: item_import.rows.empty') o con una fila que no esta en el archivo "
                    + "('rows: item_import.rows.unknown; rows: 7')",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping(value = "/imports", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<ItemFileImportResponse> importFile(
            @AuthenticationPrincipal final GatewayPrincipal professor,
            @RequestParam(ItemFileImportService.FILE_FIELD) final MultipartFile file,
            @Parameter(description = ItemController.COHORT_PARAM) @RequestParam final UUID cohortId,
            @Parameter(description = "Las filas elegidas en la previsualizacion, separadas por coma; sin el parametro "
                    + "se importan todas. Las repetidas se cuentan solo entre las elegidas: si una fila marcada "
                    + "DUPLICATE por repetir otra de mas arriba se elige sin esa otra, se importa como nueva",
                    example = "2,5,8")
            @RequestParam(name = ItemFileImportService.ROWS_FIELD, required = false) final Set<Long> rows) {
        courseBankGuard.requireWriter(professor.organizationId(), cohortId, professor.id());
        final FileImport result = imports.importFile(professor.organizationId(), file.getOriginalFilename(),
                bytesOf(file), professor.id(), cohortId, rows);
        return ResponseEntity.ok(responseOf(result));
    }

    /**
     * Lee y valida el archivo sin crear preguntas ni categorias, para que el profesor elija cuales importar.
     *
     * @param professor el profesor, de la identidad del gateway
     * @param file      el archivo
     * @param cohortId  HU111: el curso del banco al que se importaria
     * @return 200 con cada pregunta del archivo y su estado
     */
    @Operation(
            summary = "Previsualizar la importacion de un archivo de preguntas",
            description = "Lee el archivo con las mismas reglas que POST /items/imports y devuelve cada pregunta con su "
                    + "estado, sin crear preguntas ni categorias: VALID (se puede importar), DUPLICATE (ya esta en el "
                    + "banco o aparece antes en el archivo) o INVALID (con sus errores, como en la importacion). Dice "
                    + "tambien si la categoria y la subcategoria ya existen en el banco del curso (EXISTING) o se crean "
                    + "al importar (NEW), y en 'warnings' si una categoria o subcategoria nueva ya no entraria en el "
                    + "curso (limite de 100 categorias por curso y 20 subcategorias por categoria) importando todas las "
                    + "validas. Para importar las elegidas se manda el mismo archivo a POST /items/imports con "
                    + "?rows= y sus row_number. ?cohortId= es obligatorio y el profesor tiene que ser docente del curso "
                    + "con escritura (403 si no, 503 si Cursos no responde).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Cada pregunta del archivo con su estado",
                    content = @Content(schema = @Schema(implementation = ItemFileImportPreviewResponse.class))),
            @ApiResponse(responseCode = "400", description = "El archivo entero no se puede leer, con los mismos motivos "
                    + "que POST /items/imports",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping(value = "/imports/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<ItemFileImportPreviewResponse> previewFile(
            @AuthenticationPrincipal final GatewayPrincipal professor,
            @RequestParam(ItemFileImportService.FILE_FIELD) final MultipartFile file,
            @Parameter(description = ItemController.COHORT_PARAM) @RequestParam final UUID cohortId) {
        courseBankGuard.requireWriter(professor.organizationId(), cohortId, professor.id());
        final List<PreviewRow> rows = imports.preview(professor.organizationId(), file.getOriginalFilename(),
                bytesOf(file), professor.id(), cohortId);
        return ResponseEntity.ok(new ItemFileImportPreviewResponse(rows.size(), count(rows, PreviewStatus.VALID),
                count(rows, PreviewStatus.DUPLICATE), count(rows, PreviewStatus.INVALID),
                rows.stream().map(ItemFileImportController::rowOf).toList()));
    }

    /**
     * Los formatos de archivo y los tipos de pregunta que importa y exporta cada uno.
     *
     * @return 200 con un formato por nombre
     */
    @Operation(
            summary = "Formatos de archivo y tipos de pregunta de cada uno",
            description = "Lo que entra en cada formato, para mostrarlo antes de importar o exportar. Cada formato "
                    + "importa y exporta los mismos tipos: CSV y XLSX los cinco simples mas MATCHING y ORDERING; "
                    + "Moodle XML lo mismo; GIFT lo mismo sin ORDERING, porque no tiene sintaxis para ordenar; JSON, "
                    + "el respaldo completo, todos los que se pueden dar de alta. 'format' es el de GET /items/exports "
                    + "y 'extensions' las que acepta POST /items/imports.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Un formato por nombre",
                    content = @Content(array = @ArraySchema(schema = @Schema(implementation = ItemFileFormatResponse.class))))
    })
    @GetMapping("/imports/formats")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<List<ItemFileFormatResponse>> formats() {
        return ResponseEntity.ok(imports.formats().stream()
                .map(format -> new ItemFileFormatResponse(format.format(), format.extensions(), format.types()))
                .toList());
    }

    private static int count(final List<PreviewRow> rows, final PreviewStatus status) {
        return (int) rows.stream().filter(row -> row.status() == status).count();
    }

    private static ItemFileImportPreviewResponse.Row rowOf(final PreviewRow row) {
        final ItemRequestDto request = row.request();
        return new ItemFileImportPreviewResponse.Row(row.rowNumber(), row.name(), row.status(),
                request == null ? null : request.getType(), request == null ? null : request.getStatement(),
                request == null ? null : request.getPayload(), request == null ? null : request.getCriterion(),
                row.categories().stream().map(category -> new ItemFileImportPreviewResponse.Category(category.category(),
                        category.subcategory(), category.categoryStatus(), category.subcategoryStatus())).toList(),
                row.problems().stream().map(ItemFileImportController::errorOf).toList(),
                row.warnings().stream().map(ItemFileImportController::errorOf).toList());
    }

    private static ItemFileImportResponse responseOf(final FileImport result) {
        final List<ItemFileImportResponse.RowError> errors = result.problems().stream()
                .map(ItemFileImportController::errorOf)
                .toList();
        return new ItemFileImportResponse(result.processed(), result.added().size(), result.duplicates().size(),
                result.rejected(), rowsOf(result.added()), rowsOf(result.duplicates()), errors);
    }

    private static ItemFileImportResponse.RowError errorOf(final RowProblem problem) {
        return new ItemFileImportResponse.RowError(problem.rowNumber(), problem.field(),
                ValidationErrors.codeOfRule(problem.rule()), Map.of("rule", problem.rule()), problem.name());
    }

    private static List<ItemFileImportResponse.ImportedRow> rowsOf(final List<ImportedRow> rows) {
        return rows.stream()
                .map(row -> new ItemFileImportResponse.ImportedRow(row.rowNumber(), row.itemId()))
                .toList();
    }

    private static byte[] bytesOf(final MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }
}
