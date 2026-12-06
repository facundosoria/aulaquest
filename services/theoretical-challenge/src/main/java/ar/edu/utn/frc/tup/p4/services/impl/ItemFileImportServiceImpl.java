package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemOriginDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.services.ItemFileImportService;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader;
import ar.edu.utn.frc.tup.p4.services.ItemFileReader.FileEntry;
import ar.edu.utn.frc.tup.p4.services.ItemImportService;
import ar.edu.utn.frc.tup.p4.services.ItemImportService.ItemImport;
import ar.edu.utn.frc.tup.p4.services.impl.ImportCategories.Placement;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.ToLongFunction;

/**
 * HU93 (spike) - Importa las preguntas de un archivo, una por una, sobre el alta sin duplicados de HU84.
 *
 * <p>No sabe de formatos: elige el {@link ItemFileReader} por la extension del archivo, y lo que recibe son
 * pedidos de alta ya armados. Cada uno pasa por las reglas del alta manual y por {@link ItemImportService}.
 * Las extensiones admitidas son las de los lectores que haya: el mensaje de un formato no admitido se arma con
 * ellas, asi que un lector nuevo aparece ahi sin tocar esta clase.</p>
 *
 * <p>No es transaccional, como {@link ItemImportServiceImpl}: una pregunta que falla no deshace a las que ya
 * entraron (escenario 2 del spike). Lo que impide leer el archivo entero se rechaza antes de importar nada.</p>
 *
 * <p>HU108 (p95 menor a 3 segundos con 200 preguntas): las preguntas que no estaban importadas se crean en lotes
 * de {@link #BATCH_SIZE}, un lote por transaccion. Si un lote falla, sus preguntas se vuelven a importar una por
 * una, cada una en su transaccion, asi que el resultado de cada fila es el mismo que sin lotes. Las ya importadas
 * y las repetidas dentro del archivo siguen el camino completo de HU84.</p>
 */
@Slf4j
@Service
public class ItemFileImportServiceImpl implements ItemFileImportService {

    /** El campo de un rechazo del alta que no nombra ninguno. */
    static final String ROW_FIELD = "row";

    /** Un rechazo del alta que no dice que campo ni que regla (HU108, #11430). */
    static final String ROW_REJECTED = "item_import.row.rejected";

    /** Las preguntas nuevas de cada transaccion: el {@code hibernate.jdbc.batch_size} de la aplicacion. */
    static final int BATCH_SIZE = 50;

    /** El lector de cada extension y los topes del archivo. */
    private final ImportFile file;

    /** El alta de cada pregunta, sin repetir las ya importadas (HU84). */
    private final ItemImportService importer;

    /** La categoria y subcategoria de cada fila. */
    private final ImportCategories categories;

    /** El mismo validador que corre en el alta manual por {@code @Valid}. */
    private final Validator validator;

    /**
     * Crea el servicio.
     *
     * @param fileReaders   un lector por formato; Spring inyecta todos los que haya
     * @param itemImporter  el alta sin duplicados de HU84
     * @param beanValidator el validador de Bean Validation de la aplicacion
     * @param rowCategories la ubicacion de cada pregunta en su categoria
     * @param maxRows       el tope de preguntas por archivo, {@code app.import.max-questions}
     * @param sizeLimit     el tope de bytes por archivo, {@code app.import.max-bytes}
     * @throws IllegalStateException si dos lectores reclaman la misma extension
     */
    public ItemFileImportServiceImpl(final List<ItemFileReader> fileReaders, final ItemImportService itemImporter,
                                     final Validator beanValidator, final ImportCategories rowCategories,
                                     @Value("${app.import.max-questions}") final int maxRows,
                                     @Value("${app.import.max-bytes}") final long sizeLimit) {
        this.file = new ImportFile(fileReaders, maxRows, sizeLimit);
        this.importer = itemImporter;
        this.validator = beanValidator;
        this.categories = rowCategories;
    }

    /**
     * Importa las preguntas del archivo una por una; ver {@link ItemFileImportService#importFile}.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param fileName el nombre del archivo, del que sale el formato
     * @param content  el contenido del archivo
     * @param authorId el profesor que importa
     * @param cohortId HU111: el curso del banco
     * @param selectedRows las filas elegidas, o {@code null} para todas
     * @return lo que paso con cada pregunta
     */
    @Override
    public FileImport importFile(final UUID organizationId, final String fileName, final byte[] content,
                                 final String authorId, final UUID cohortId, final Set<Long> selectedRows) {
        final ItemFileReader reader = file.readerFor(fileName, content);
        final List<FileEntry> entries = ImportFile.selected(file.read(reader, content), selectedRows);
        final Outcome outcome = new Outcome();
        final List<FileEntry> valid = new ArrayList<>();
        for (final FileEntry entry : entries) {
            final List<RowProblem> problems = problemsOf(entry, reader);
            if (problems.isEmpty()) {
                valid.add(entry);
            } else {
                outcome.problems.addAll(problems);
            }
        }
        // HU108: los origin que ya estaban se leen de una vez. La primera vez que aparece una pregunta que no
        // estaba, va a un lote; una que ya estaba, o que se repite mas abajo, sigue el camino completo de HU84.
        final Set<UUID> known = knownOrigins(organizationId, valid, authorId);
        final List<FileEntry> placed = placed(organizationId, authorId, cohortId, valid, known, outcome.problems);
        final Split split = split(placed, known);
        final RowImport rows = new RowImport(organizationId, reader, authorId, cohortId, outcome);
        importInBatches(split.fresh(), rows);
        // Despues de los lotes, para que una pregunta repetida encuentre la que se creo mas arriba.
        split.repeated().forEach(entry -> importOne(entry, true, rows));
        log.info("[HU93] Importacion de {} de {}: {} preguntas, {} creadas, {} existentes, {} con problemas",
                ImportFile.extensionOf(fileName), authorId, entries.size(), outcome.added.size(), outcome.duplicates.size(),
                outcome.problems.size());
        return outcome.toFileImport(entries.size());
    }

    /**
     * La previsualizacion; ver {@link ItemFileImportService#preview}. Usa las mismas validaciones que la importacion,
     * asi que una pregunta valida aca solo puede fallar al importar si cambio el banco en el medio.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param fileName el nombre del archivo, del que sale el formato
     * @param content  el contenido del archivo
     * @param authorId el profesor que importa
     * @param cohortId HU111: el curso del banco
     * @return cada pregunta del archivo, en orden, con su estado
     */
    @Override
    public List<PreviewRow> preview(final UUID organizationId, final String fileName, final byte[] content,
                                    final String authorId, final UUID cohortId) {
        final ItemFileReader reader = file.readerFor(fileName, content);
        final List<FileEntry> entries = file.read(reader, content);
        final Map<Long, List<RowProblem>> problems = new HashMap<>();
        final List<FileEntry> valid = new ArrayList<>();
        for (final FileEntry entry : entries) {
            problems.put(entry.rowNumber(), problemsOf(entry, reader));
            if (problems.get(entry.rowNumber()).isEmpty()) {
                valid.add(entry);
            }
        }
        final Set<UUID> known = knownOrigins(organizationId, valid, authorId);
        final ImportCategories.Book book = categories.book(organizationId, cohortId);
        final Set<UUID> seen = new HashSet<>();
        final Map<Long, PreviewStatus> statuses = new HashMap<>();
        final List<FileEntry> creating = new ArrayList<>();
        for (final FileEntry entry : entries) {
            final PreviewStatus status = problems.get(entry.rowNumber()).isEmpty() ? statusOf(entry, known, seen)
                    : PreviewStatus.INVALID;
            statuses.put(entry.rowNumber(), status);
            if (status == PreviewStatus.VALID) {
                creating.add(entry);
            }
        }
        final Map<Long, List<RowProblem>> warnings = CategoryLimits.warnings(book, creating);
        final List<PreviewRow> rows = new ArrayList<>();
        for (final FileEntry entry : entries) {
            rows.add(new PreviewRow(entry.rowNumber(), entry.name(), entry.request(),
                    entry.categories().stream().map(book::preview).toList(), statuses.get(entry.rowNumber()),
                    problems.get(entry.rowNumber()), warnings.getOrDefault(entry.rowNumber(), List.of())));
        }
        log.info("[Importacion] Previsualizacion de {} de {}: {} preguntas", ImportFile.extensionOf(fileName), authorId,
                rows.size());
        return rows;
    }

    /**
     * Los formatos de {@link ItemFileTypes}, con las extensiones de los lectores que hay; ver
     * {@link ItemFileImportService#formats}.
     *
     * @return un formato por nombre, en el orden de la tabla
     */
    @Override
    public List<FileFormat> formats() {
        return ItemFileTypes.BY_FORMAT.entrySet().stream()
                .map(format -> new FileFormat(format.getKey(), file.extensionsOf(format.getKey()),
                        List.copyOf(format.getValue())))
                .filter(format -> !format.extensions().isEmpty())
                .toList();
    }

    /**
     * Si una pregunta valida se crearia: no si ya estaba importada o si aparece antes en el archivo (HU84).
     *
     * @param entry la pregunta, sin problemas
     * @param known los origin que el profesor ya importo
     * @param seen  los origin de las preguntas validas anteriores del archivo
     * @return {@code VALID} o {@code DUPLICATE}
     */
    private static PreviewStatus statusOf(final FileEntry entry, final Set<UUID> known, final Set<UUID> seen) {
        final UUID origin = originOf(entry).generationRequestId();
        return seen.add(origin) && !known.contains(origin) ? PreviewStatus.VALID : PreviewStatus.DUPLICATE;
    }


    /**
     * Ubica en su categoria cada pregunta que se va a crear, creando las categorias que falten. Una pregunta que ya
     * estaba importada no se toca (HU84), asi que no se crea su categoria; una cuya categoria no se pudo crear no se
     * importa, y el resto sigue.
     *
     * @param organizationId HU112: the caller's organization
     * @param authorId       el profesor que importa
     * @param cohortId       el curso del banco
     * @param valid          las preguntas validas, en el orden del archivo
     * @param known          los origin que el profesor ya importo
     * @param problems       donde se anota el rechazo de una categoria
     * @return las preguntas que siguen, con las categorias puestas en su pedido
     */
    private List<FileEntry> placed(final UUID organizationId, final String authorId, final UUID cohortId,
                                   final List<FileEntry> valid, final Set<UUID> known, final List<RowProblem> problems) {
        // Como en la previsualizacion: una pregunta repetida en el archivo no crea categorias, va a duplicadas.
        final Set<UUID> seen = new HashSet<>();
        final List<FileEntry> toPlace = valid.stream()
                .filter(entry -> {
                    final UUID origin = originOf(entry).generationRequestId();
                    return seen.add(origin) && !known.contains(origin) && !entry.categories().isEmpty();
                })
                .toList();
        if (toPlace.isEmpty()) {
            return valid;
        }
        final Map<Long, Placement> placements = categories.place(organizationId, authorId, cohortId, toPlace);
        final List<FileEntry> placed = new ArrayList<>();
        // Una repetida de una pregunta rechazada se rechaza igual: si no, al faltar la primera se crearia sin categoria.
        final Map<UUID, Placement> refused = new HashMap<>();
        for (final FileEntry entry : valid) {
            final UUID origin = originOf(entry).generationRequestId();
            final Placement placement = placements.getOrDefault(entry.rowNumber(), refused.get(origin));
            if (placement == null) {
                placed.add(entry);
            } else if (placement.rule() != null) {
                refused.putIfAbsent(origin, placement);
                problems.add(new RowProblem(entry.rowNumber(), placement.field(), placement.rule(), entry.name()));
            } else {
                entry.request().setCategoryIds(placement.categoryIds());
                placed.add(entry);
            }
        }
        return placed;
    }

    /**
     * Crea las preguntas nuevas de a {@link #BATCH_SIZE} por transaccion. Un lote que falla no deja nada creado,
     * asi que sus preguntas se importan de nuevo una por una: cada fila termina con su propio resultado.
     *
     * @param fresh las preguntas que no estaban importadas, cada una una sola vez
     * @param rows  el pedido y lo que va pasando con cada fila
     */
    private void importInBatches(final List<FileEntry> fresh, final RowImport rows) {
        for (int from = 0; from < fresh.size(); from += BATCH_SIZE) {
            final List<FileEntry> batch = fresh.subList(from, Math.min(from + BATCH_SIZE, fresh.size()));
            try {
                final List<ItemImport> imported = importer.importAllNew(rows.organizationId(),
                        batch.stream().map(FileEntry::request).toList(), rows.authorId(), rows.cohortId());
                for (int index = 0; index < batch.size(); index++) {
                    rows.outcome().record(batch.get(index), imported.get(index));
                }
            } catch (DataAccessException | ResponseStatusException failed) {
                log.info("[HU108] Un lote de {} preguntas no entro ({}): se importan una por una",
                        batch.size(), failed.getClass().getSimpleName());
                batch.forEach(entry -> importOne(entry, false, rows));
            }
        }
    }

    /**
     * Importa una pregunta en su propia transaccion. Una que ya estaba va por el camino completo de HU84, con sus
     * controles de curso y de cohorte; una nueva se crea sin buscarla antes.
     *
     * @param entry la pregunta, ya validada
     * @param known si la pregunta ya estaba importada o aparecio mas arriba en el archivo
     * @param rows  el pedido y lo que va pasando con cada fila
     */
    private void importOne(final FileEntry entry, final boolean known, final RowImport rows) {
        final List<RowProblem> problems = rows.outcome().problems;
        try {
            final ItemImport imported = known
                    ? importer.importItem(rows.organizationId(), entry.request(), rows.authorId(), rows.cohortId())
                    : importer.importNew(rows.organizationId(), entry.request(), rows.authorId(), rows.cohortId());
            rows.outcome().record(entry, imported);
        } catch (FieldRuleViolationException rejected) {
            // HU108 (#11430): una regla del alta que no es de Bean Validation llega con su campo y su regla como datos.
            problems.add(new RowProblem(entry.rowNumber(), rows.reader().fieldName(rejected.field()), rejected.rule(),
                    entry.name()));
        } catch (ResponseStatusException rejected) {
            // Un rechazo sin campo ni regla: la fila no se importa, y el detalle queda en el log, no en la respuesta.
            log.warn("[HU108] El alta rechazo la fila {}: {}", entry.rowNumber(), rejected.getReason());
            problems.add(new RowProblem(entry.rowNumber(), ROW_FIELD, ROW_REJECTED, entry.name()));
        }
    }

    /**
     * Las mismas reglas que el alta manual, con el campo nombrado como lo ve el profesor en su archivo.
     *
     * <p>Se ordenan por campo para que el resultado sea estable: Bean Validation no garantiza el orden.</p>
     *
     * @param entry  la pregunta armada
     * @param reader el lector del formato, que sabe nombrar los campos
     * @return los problemas, vacio si cumple todas las reglas
     */
    private List<RowProblem> violationsOf(final FileEntry entry, final ItemFileReader reader) {
        if (!entry.problems().isEmpty()) {
            return entry.problems();
        }
        return validator.validate(entry.request()).stream()
                .map(violation -> new RowProblem(entry.rowNumber(), reader.fieldName(pathOf(violation)),
                        violation.getMessage(), entry.name()))
                .sorted(Comparator.comparing(RowProblem::field).thenComparing(RowProblem::rule))
                .toList();
    }

    /**
     * HU108: separa las preguntas que van a un lote de las que siguen el camino completo de HU84.
     *
     * @param valid las preguntas validas, en el orden del archivo
     * @param known los pedidos de generacion que el profesor ya importo
     * @return las nuevas (primera vez en el archivo y no importadas) y el resto
     */
    private static Split split(final List<FileEntry> valid, final Set<UUID> known) {
        final Set<UUID> seen = new HashSet<>();
        final List<FileEntry> fresh = new ArrayList<>();
        final List<FileEntry> repeated = new ArrayList<>();
        for (final FileEntry entry : valid) {
            final UUID origin = originOf(entry).generationRequestId();
            if (seen.add(origin) && !known.contains(origin)) {
                fresh.add(entry);
            } else {
                repeated.add(entry);
            }
        }
        return new Split(fresh, repeated);
    }

    /**
     * Los problemas de una pregunta: los de su formato o las reglas del alta, y los de su categoria.
     *
     * @param entry  la pregunta leida
     * @param reader el lector del formato
     * @return todos sus problemas, vacio si se puede importar
     */
    private List<RowProblem> problemsOf(final FileEntry entry, final ItemFileReader reader) {
        final List<RowProblem> problems = new ArrayList<>(violationsOf(entry, reader));
        problems.addAll(ImportCategories.problemsOf(entry));
        return problems;
    }

    private Set<UUID> knownOrigins(final UUID organizationId, final List<FileEntry> valid, final String authorId) {
        return valid.isEmpty() ? Set.of() : importer.importedOrigins(organizationId, originsOf(valid), authorId);
    }

    private static List<ItemOriginDto> originsOf(final List<FileEntry> entries) {
        return entries.stream().map(ItemFileImportServiceImpl::originOf).toList();
    }

    /**
     * HU108: el origin de una pregunta ya validada, que es lo que evita repetirla (HU84). Todo lector arma el pedido
     * con {@code ItemRowMapper.requestOf}, que lo pone siempre (ver {@link ItemFileReader#read}); si un lector nuevo no
     * lo hiciera, la importacion se corta aca con el motivo y no mas abajo con un {@link NullPointerException}.
     *
     * @param entry la pregunta, sin problemas
     * @return su origin
     * @throws IllegalStateException si el lector no armo el origin
     */
    private static ItemOriginDto originOf(final FileEntry entry) {
        final ItemOriginDto origin = entry.request().getOrigin();
        if (origin == null) {
            throw new IllegalStateException("HU108: el lector no armo el origin de la pregunta " + entry.rowNumber());
        }
        return origin;
    }

    @SuppressWarnings("PMD.UnusedPrivateMethod")
    private static String pathOf(final ConstraintViolation<ItemRequestDto> violation) {
        return violation.getPropertyPath().toString();
    }

    /**
     * Lo que acompana a cada fila del archivo mientras se importa.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param reader   el lector del formato, que sabe nombrar los campos
     * @param authorId el profesor que importa
     * @param cohortId HU111: el curso del banco
     * @param outcome  lo que va pasando con cada fila
     */
    private record RowImport(UUID organizationId, ItemFileReader reader, String authorId, UUID cohortId, Outcome outcome) {
    }

    /**
     * Las preguntas validas de un archivo, separadas por el camino que siguen.
     *
     * @param fresh    las que no estaban importadas, cada una una sola vez: van en lotes
     * @param repeated las ya importadas y las que se repiten mas abajo: van por el camino de HU84
     */
    private record Split(List<FileEntry> fresh, List<FileEntry> repeated) {
    }

    /** Lo que paso con las filas de un archivo, a medida que se importan. */
    private static final class Outcome {

        /** Las filas que crearon una pregunta. */
        private final List<ImportedRow> added = new ArrayList<>();

        /** Las filas cuya pregunta ya estaba en el banco. */
        private final List<ImportedRow> duplicates = new ArrayList<>();

        /** Los problemas de las filas que no se importaron. */
        private final List<RowProblem> problems = new ArrayList<>();

        private void record(final FileEntry entry, final ItemImport imported) {
            final ImportedRow row = new ImportedRow(entry.rowNumber(), imported.item().getItemId());
            (imported.created() ? added : duplicates).add(row);
        }

        /**
         * El resultado, en el orden del archivo: los lotes y las repetidas no se importan en ese orden. El orden es
         * estable, asi que los problemas de una misma fila quedan como los ordeno {@link #violationsOf}.
         *
         * @param processed las preguntas que tenia el archivo
         * @return el resultado de la importacion
         */
        private FileImport toFileImport(final int processed) {
            return new FileImport(processed, byRow(added, ImportedRow::rowNumber), byRow(duplicates, ImportedRow::rowNumber),
                    byRow(problems, RowProblem::rowNumber));
        }

        private static <T> List<T> byRow(final List<T> rows, final ToLongFunction<T> rowNumber) {
            return rows.stream().sorted(Comparator.comparingLong(rowNumber)).toList();
        }
    }
}
