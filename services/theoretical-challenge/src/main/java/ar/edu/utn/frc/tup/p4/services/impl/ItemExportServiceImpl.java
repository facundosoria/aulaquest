package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportCategory;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportCheckResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemExportQuestion;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryException;
import ar.edu.utn.frc.tup.p4.exceptions.TheoryErrorCode;
import ar.edu.utn.frc.tup.p4.models.ItemExportFilter;
import ar.edu.utn.frc.tup.p4.models.ItemCategoryPlace;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryLinkRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemCategoryRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemExportRepository;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.ItemExportService;
import ar.edu.utn.frc.tup.p4.services.ItemFileExporter;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.DeserializationFeature;

import java.time.Clock;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** HU114 - Aplica permisos antes de leer claves de correccion; no altera items ni auditorias. */
@Service
public class ItemExportServiceImpl implements ItemExportService {
    /** Una pregunta sin categoria. */
    private static final List<ItemExportCategory> NO_PLACE = List.of();
    /** CI-76: timestamp UTC valido tambien como nombre de archivo en Windows. */
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssSSS'Z'").withZone(ZoneOffset.UTC);
    /** Exportadores registrados por formato. */
    private final Map<String, ItemFileExporter> exporters;
    /** Consulta acotada del banco. */
    private final ItemExportRepository repository;
    /** Categorias privadas de HU110. */
    private final ItemCategoryRepository categories;
    /** Las categorias de cada pregunta, para exportarlas con ella. */
    private final ItemCategoryLinkRepository links;
    /** Pertenencia al curso de HU111. */
    private final CourseBankGuard guard;
    /** Mapper Jackson 3 del servicio. */
    private final ObjectReader reader;
    /** Reloj inyectable de CI-76. */
    private final Clock clock;

    /**
     * Registra las estrategias; un formato repetido impide arrancar en vez de elegir uno al azar.
     * @param formats estrategias disponibles
     * @param items consulta del banco
     * @param categoryRepository categorias activas
     * @param categoryLinks las categorias de cada pregunta
     * @param courseGuard permiso de lectura
     * @param objectMapper mapper del servicio
     * @param time reloj del servicio
     */
    public ItemExportServiceImpl(final List<ItemFileExporter> formats, final ItemExportRepository items,
                                 final ItemCategoryRepository categoryRepository,
                                 final ItemCategoryLinkRepository categoryLinks, final CourseBankGuard courseGuard,
                                 final ObjectMapper objectMapper, final Clock time) {
        exporters = formats.stream().collect(Collectors.toUnmodifiableMap(ItemFileExporter::format, Function.identity()));
        repository = items;
        categories = categoryRepository;
        links = categoryLinks;
        guard = courseGuard;
        reader = objectMapper.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
        clock = time;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public ExportFile export(final UUID organizationId, final String format, final ItemExportFilter filter, final String userId,
                              final boolean organizationAuditor) {
        final ItemFileExporter exporter = exporterOf(format);
        final Split split = split(exporter, questionsOf(organizationId, filter, userId, organizationAuditor));
        return new ExportFile("bank_items_export_" + TIMESTAMP.format(clock.instant()) + "." + exporter.format(),
                exporter.contentType(), exporter.export(split.exportable()));
    }

    /**
     * {@inheritDoc}
     */
    @Override
    @Transactional(readOnly = true)
    public ItemExportCheckResponse check(final UUID organizationId, final String format, final ItemExportFilter filter,
                                         final String userId, final boolean organizationAuditor) {
        final ItemFileExporter exporter = exporterOf(format);
        final Split split = split(exporter, questionsOf(organizationId, filter, userId, organizationAuditor));
        return new ItemExportCheckResponse(exporter.format(), split.exportable().size(), split.omitted());
    }

    private ItemFileExporter exporterOf(final String format) {
        final ItemFileExporter exporter = format == null ? null : exporters.get(format);
        if (exporter == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "format: item_export.format.unsupported");
        }
        return exporter;
    }

    /**
     * Separa las preguntas que el formato escribe de las que no. Cada una se prueba sola con las reglas del exportador
     * real, asi el motivo es exactamente el que daria la descarga.
     *
     * @param exporter  el exportador del formato
     * @param questions las preguntas autorizadas
     * @return las que entran, en orden, y las que no, con su motivo
     */
    private static Split split(final ItemFileExporter exporter, final List<ItemExportQuestion> questions) {
        final List<ItemExportQuestion> exportable = new ArrayList<>();
        final List<ItemExportCheckResponse.Omitted> omitted = new ArrayList<>();
        for (final ItemExportQuestion question : questions) {
            try {
                exporter.requireWritable(question);
                exportable.add(question);
            } catch (TheoryException rejected) {
                if (rejected.code() != TheoryErrorCode.THEORY_ITEM_EXPORT_NOT_REPRESENTABLE) {
                    throw rejected;
                }
                omitted.add(new ItemExportCheckResponse.Omitted(question.itemId(), question.statement(),
                        String.valueOf(rejected.params().get(ItemExportCompatibility.REASON))));
            }
        }
        return new Split(List.copyOf(exportable), List.copyOf(omitted));
    }

    private List<ItemExportQuestion> questionsOf(final UUID organizationId, final ItemExportFilter filter,
                                                 final String userId, final boolean organizationAuditor) {
        if (!organizationAuditor && filter.cohortId() != null) {
            guard.requireReader(organizationId, filter.cohortId(), userId);
        }
        requireCategory(organizationId, filter.categoryId(), userId, organizationAuditor);
        // La excepcion de HU114 solo abre el curso solicitado y autorizado, nunca otros cursos del docente.
        final String author = organizationAuditor || filter.cohortId() != null ? null : userId;
        final List<ItemVersionEntity> versions = readableVersions(organizationId, author, filter, userId);
        if (versions.size() > MAX_QUESTIONS) {
            throw new TheoryException(TheoryErrorCode.THEORY_ITEM_EXPORT_TOO_MANY_ITEMS,
                    "filter: item_export.too_many_items; max: " + MAX_QUESTIONS
                            + "; Aplicá filtros de curso, categoría o tipo para reducir la descarga",
                    Map.of("max", MAX_QUESTIONS));
        }
        final Map<Long, List<ItemExportCategory>> places = placesOf(versions);
        return versions.stream()
                .map(version -> questionOf(version, places.getOrDefault(version.getItem().getId(), NO_PLACE)))
                .toList();
    }

    /**
     * Las preguntas de una exportacion, separadas por si el formato las puede escribir.
     *
     * @param exportable las que entran
     * @param omitted    las que no, con su motivo
     */
    private record Split(List<ItemExportQuestion> exportable, List<ItemExportCheckResponse.Omitted> omitted) {
    }

    private List<ItemVersionEntity> readableVersions(final UUID organizationId, final String author,
                                                      final ItemExportFilter filter, final String userId) {
        final List<ItemVersionEntity> readable = new ArrayList<>();
        final Map<UUID, Boolean> courses = new HashMap<>();
        int page = 0;
        List<ItemVersionEntity> batch;
        do {
            batch = repository.findForExport(organizationId, author, filter.cohortId(), filter.categoryId(), filter.type(),
                    PageRequest.of(page++, MAX_QUESTIONS + 1));
            for (final ItemVersionEntity version : batch) {
                final UUID course = version.getItem().getCourseCohortId();
                if (author == null || course == null
                        || courses.computeIfAbsent(course, id -> canReadCourse(organizationId, id, userId))) {
                    readable.add(version);
                    if (readable.size() > MAX_QUESTIONS) {
                        return readable;
                    }
                }
            }
        } while (batch.size() > MAX_QUESTIONS);
        return readable;
    }

    private boolean canReadCourse(final UUID organizationId, final UUID course, final String userId) {
        try {
            guard.requireReader(organizationId, course, userId);
            return true;
        } catch (TheoryException denied) {
            if (denied.getStatusCode() != HttpStatus.FORBIDDEN) {
                throw denied;
            }
            return false;
        }
    }

    private void requireCategory(final UUID organizationId, final Long categoryId, final String userId,
                                 final boolean organizationAuditor) {
        // BAN-07: la categoria es del curso y la usa cualquier docente del curso; una personal anterior ya no sirve.
        if (categoryId != null && categories.findById(categoryId)
                .filter(category -> !category.isDeleted() && category.isOfCourse()
                        && organizationId.equals(category.getOrganizationId())
                        && (organizationAuditor || canReadCourse(organizationId, category.getCourseCohortId(), userId)))
                .isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "categoryId: item.category.not_found");
        }
    }

    /**
     * Las categorias de cada pregunta, con una sola consulta para todo el archivo: primero las subcategorias, despues
     * por nombre.
     *
     * <p>JSON, el respaldo completo, las escribe todas. La planilla y Moodle ponen cada pregunta en un solo lugar y
     * escriben la primera, que es donde la vuelve a poner la importacion.</p>
     *
     * @param versions las versiones que se exportan
     * @return las categorias por pregunta; las que no tienen categoria no estan
     */
    private Map<Long, List<ItemExportCategory>> placesOf(final List<ItemVersionEntity> versions) {
        if (versions.isEmpty()) {
            return Map.of();
        }
        final List<Long> itemIds = versions.stream().map(version -> version.getItem().getId()).toList();
        return links.findPlacesOf(itemIds).stream().collect(Collectors.groupingBy(ItemCategoryPlace::itemId,
                Collectors.mapping(ItemExportServiceImpl::categoryOf, Collectors.toList())));
    }

    /**
     * Una subcategoria va con su padre como categoria; una de primer nivel, sola.
     *
     * @param place la categoria de la pregunta como la lee la consulta
     * @return la categoria exportada
     */
    private static ItemExportCategory categoryOf(final ItemCategoryPlace place) {
        return place.parentName() == null ? new ItemExportCategory(place.name(), null)
                : new ItemExportCategory(place.parentName(), place.name());
    }

    private ItemExportQuestion questionOf(final ItemVersionEntity version, final List<ItemExportCategory> placed) {
        return new ItemExportQuestion(version.getItem().getId(), version.getId(), version.getVersionNumber(),
                version.getType(), version.getStatement(), reader.readTree(version.getPayload()),
                reader.readTree(version.getCriterion()), version.isAiCorrection(), List.copyOf(placed));
    }
}
