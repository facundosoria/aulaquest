package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategorySummary;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemImpactResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.QuestionEdit;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemGradePreviewResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemOriginDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemUsageResponse;
import ar.edu.utn.frc.tup.p4.entities.ItemAuditEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemEntity;
import ar.edu.utn.frc.tup.p4.entities.ItemVersionEntity;
import ar.edu.utn.frc.tup.p4.events.RecalculationRequired;
import ar.edu.utn.frc.tup.p4.exceptions.FieldRuleViolationException;
import ar.edu.utn.frc.tup.p4.models.AuditOperation;
import ar.edu.utn.frc.tup.p4.models.EditClassification;
import ar.edu.utn.frc.tup.p4.models.ItemBankQuery;
import ar.edu.utn.frc.tup.p4.models.ItemBankRow;
import ar.edu.utn.frc.tup.p4.models.ItemCategoryFilter;
import ar.edu.utn.frc.tup.p4.models.ItemOriginSource;
import ar.edu.utn.frc.tup.p4.models.ItemVersionView;
import ar.edu.utn.frc.tup.p4.repositories.ItemAuditRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemRepository;
import ar.edu.utn.frc.tup.p4.repositories.ItemVersionRepository;
import ar.edu.utn.frc.tup.p4.security.OwnershipDeniedException;
import ar.edu.utn.frc.tup.p4.services.ItemCategoryService;
import ar.edu.utn.frc.tup.p4.services.ItemService;
import ar.edu.utn.frc.tup.p4.validation.impl.ItemPayloadNormalizer;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.JsonNodeFactory;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * CI-76 - Las fechas se modelan como Instant y persisten como timestamptz.
 *
 * <p>Implementacion del servicio de gestion de items versionados del banco de preguntas
 * (HU10, HU12).</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class ItemServiceImpl implements ItemService {

    /** HU111: el campo de la cohorte de origen del generador. */
    static final String ORIGIN_COURSE_FIELD = "origin.course_cohort_id";

    /** HU111: la cohorte de origen del generador no es el curso en el que se carga la pregunta. */
    static final String ORIGIN_COURSE_MISMATCH = "item.origin.course_mismatch";

    /** Repositorio de persistencia de items. */
    private final ItemRepository itemRepository;

    /** Repositorio de persistencia de versiones de items. */
    private final ItemVersionRepository itemVersionRepository;

    /** Persistence access to the audit trail (HU11). */
    private final ItemAuditRepository itemAuditRepository;

    /** Para leer el {@code payload} y el {@code criterion} guardados como texto JSON (HU12). */
    private final ObjectMapper objectMapper;

    /** El reloj UTC de la aplicacion, en microsegundos como la base. */
    private final Clock clock;

    /** CI-67: decide si una edicion es errata o recalculo (HU48). */
    private final ItemEditClassifier editClassifier;

    /**
     * Lo que impide guardar la edicion: curso archivado (HU51), CI-73, el mago (HU52), la opcion reutilizada
     * (HU48) y la confirmacion del recalculo (HU51).
     */
    private final ItemEditGuards editGuards;

    /** D23: el cambio de tipo no se admite con intentos abiertos, ni al guardar ni al simular. */
    private final OpenAttemptTypeGuard openAttemptTypeGuard;

    /** HU51 (CI-66): cuantas entregas y que contenidos tocaria la edicion. */
    private final RecalculationImpactEstimator impactEstimator;

    /** D23: simula notas sobre las entregas, sin asentar cambios. */
    private final RecalculationGradePreview gradePreview;

    /** D23 (D-B): las copias de versiones mas viejas que la edicion del cuestionario tambien corrige. */
    private final EarlierQuestionCopies earlierCopies;

    /** Publica el pedido de recalculo que consume HU53, en la misma transaccion. */
    private final ApplicationEventPublisher events;

    /** HU110: las categorias del profesor de cada pregunta del banco. */
    private final ItemCategoryService itemCategoryService;

    /** Quien puede editar una pregunta: su curso, o el curso del cuestionario si es una copia. */
    private final ItemEditAccess editAccess;

    /** Quien puede leer o dar de baja una pregunta del banco: su curso, o su autor si no tiene. */
    private final BankItemAccess bankAccess;

    /** BAN-03: relee la pregunta despues de bloquearla. */
    private final EntityManager entityManager;

    /**
     * Da de alta un nuevo item y su primera version inmutable (CA1).
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param request datos del enunciado
     * @param authorId identificador del profesor
     * @param cohortId HU111: el curso del banco
     * @return ItemResponseDto con itemId e itemVersionId creados
     */
    @Override
    public ItemResponseDto createItem(final UUID organizationId, final ItemRequestDto request, final String authorId,
                                      final UUID cohortId) {
        final Instant now = clock.instant();
        final ItemEntity item = new ItemEntity(Objects.requireNonNull(organizationId, "organizationId"), authorId, now);
        item.setCourseCohortId(Objects.requireNonNull(cohortId, "cohortId"));
        item.setInBank(!Boolean.FALSE.equals(request.getInBank()));
        final ItemOriginDto origin = request.getOrigin();
        if (origin != null) {
            requireSameCourse(origin.courseCohortId(), cohortId);
            item.setOriginGenerationRequestId(origin.generationRequestId());
            item.setOriginPosition(origin.position());
            // HU108: solo la importacion de archivos arma el origen con FILE; lo que llega por el wire (HU84) es del
            // generador, porque el pedido nunca trae source.
            item.setOriginSource(origin.source() == null ? ItemOriginSource.GENERATOR : origin.source());
            // HU111: la cohorte de origen ya no queda vacia; si el front no la manda, es la del curso.
            item.setOriginCourseCohortId(cohortId);
        }
        // HU48 (FIX-5): cada opcion nace con su id, aunque el front no lo mande.
        final JsonNode normalizedPayload = OptionIdAssigner.assign(request.getType(),
                ItemPayloadNormalizer.normalize(request.getPayload()), List.of());
        final JsonNode normalizedCriterion = criterionToStore(request.getCriterion());
        final ItemVersionEntity initialVersion = item.addVersion(request.getStatement(), request.getType(),
                normalizedPayload.toString(), normalizedCriterion.toString(), now, AiCorrectionDefault.onCreate(request));

        final ItemEntity savedItem = itemRepository.save(item);
        final ItemVersionEntity savedVersion = savedItem.getLatestVersion() != null
                ? savedItem.getLatestVersion()
                : initialVersion;
        // HU110: una categoria ajena o de mas hace fallar el alta entera, sin dejar la pregunta creada.
        if (request.getCategoryIds() != null && !request.getCategoryIds().isEmpty()) {
            itemCategoryService.assignToNewItem(organizationId, savedItem.getId(), request.getCategoryIds(), authorId,
                    cohortId);
        }

        recordAudit(savedItem.getId(), authorId, AuditOperation.CREATE);
        return toDto(savedItem, savedVersion);
    }

    /**
     * Edita un item generando una version nueva correlativa sin modificar las anteriores (CA2, CA3).
     *
     * <p>HU48 (CI-67, CI-73): antes de crear la version se completan los ids de opcion, se rechaza
     * con 409 la edicion que reutiliza un id con otro significado o que haria esperar a un profesor
     * en un contenido inmediato, y se clasifica comparando con la version vigente. Un rechazo no crea
     * version ni auditoria. Si es un recalculo, se publica {@link RecalculationRequired} en la misma
     * transaccion. La clasificacion nunca sale del pedido.</p>
     *
     * <p>HU51: tampoco se edita una pregunta de un curso archivado (409, CI-54), y un recalculo sin
     * {@code recalculation_confirmed} se rechaza con 428 (CI-66). La confirmacion va despues de los 409:
     * solo se le pide al profesor confirmar una edicion que se podria guardar.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId id inmutable del item
     * @param request nuevos datos del enunciado
     * @param authorId identificador del profesor
     * @return ItemResponseDto con el mismo itemId, el nuevo itemVersionId y la clasificacion
     */
    @Override
    public ItemResponseDto updateItem(final UUID organizationId, final Long itemId, final ItemRequestDto request,
                                      final String authorId) {
        // HU11/HU112: an item of another author, of another organization or already deleted is not found (404).
        final ItemEntity item = itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(itemId, organizationId)
                .orElseThrow(() -> itemNotFound(itemId, authorId));
        // BAN-03: desafio antes que pregunta, el orden de JpaContentEditor.edit; si no, los dos guardados se traban.
        editAccess.requireEditable(item, authorId);
        itemRepository.lockForEdit(itemId);
        entityManager.refresh(item);
        if (item.isDeleted()) {
            throw itemNotFound(itemId, authorId);
        }
        // Con la pregunta releida: los desafios ya estan bloqueados por esta transaccion, no se espera de nuevo.
        editAccess.requireEditable(item, authorId);

        final Proposal proposal = propose(item, request);
        editGuards.rejectUneditable(itemId, proposal.history(), proposal.edited(), proposal.classification(), false);
        final EditClassification classification = proposal.classification();
        editGuards.requireConfirmation(classification, request.getRecalculationConfirmed());
        final ItemVersionEntity previous = item.getLatestVersion();

        final Instant now = clock.instant();
        // HU123: ausente en la edicion, la marca de la version anterior se conserva.
        final ItemVersionEntity newVersion = item.addVersion(request.getStatement(), request.getType(),
                proposal.payload().toString(), proposal.criterion().toString(), now,
                AiCorrectionDefault.onEdit(request, previous));
        // HU89: lo que el profesor publico ya no es lo que hay; si quiere compartir la version
        // nueva, la vuelve a publicar.
        item.withdraw();

        final ItemEntity savedItem = saveEdition(item);
        final ItemVersionEntity savedVersion = savedItem.getLatestVersion() != null
                ? savedItem.getLatestVersion()
                : newVersion;

        recordAudit(savedItem.getId(), authorId, AuditOperation.UPDATE);
        log.info("[HU48] Edicion de la pregunta {} (version {}) clasificada como {}",
                savedItem.getId(), savedVersion.getVersionNumber(), classification);
        if (classification == EditClassification.RECALCULATION) {
            events.publishEvent(new RecalculationRequired(savedItem.getId(),
                    previous == null ? null : previous.getId(), savedVersion.getId(), authorId,
                    request.getReason(), now));
        }
        final ItemResponseDto response = toDto(savedItem, savedVersion);
        response.setEditClassification(classification);
        return response;
    }

    /**
     * HU51 (CI-66, CI-72, CA1): lo que cambiaria la edicion si se guardara, sin guardar nada.
     *
     * <p>Arma la version propuesta con el mismo codigo que {@link #updateItem} y corre los mismos rechazos
     * (sin bloquear: es un aviso), asi el profesor ve un 409 antes del modal y no despues. No crea version,
     * auditoria ni recalculo, ni publica eventos.</p>
     *
     * @param itemId   la pregunta
     * @param request  la edicion propuesta
     * @param authorId el profesor
     * @return la clasificacion, las entregas estimadas, las respuestas que vuelven a la cola y los contenidos
     */
    @Override
    @Transactional(readOnly = true)
    public ItemImpactResponse previewImpact(final UUID organizationId, final Long itemId,
                                            final ItemRequestDto request, final String authorId) {
        final ItemEntity item = itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(itemId, organizationId)
                .orElseThrow(() -> itemNotFound(itemId, authorId));
        editAccess.requireSimulable(item, authorId);
        final Proposal proposal = propose(item, request);
        editGuards.rejectUneditable(itemId, proposal.history(), proposal.edited(), proposal.classification(), true);
        final Set<Long> versionIds = item.getVersions().stream().map(ItemVersionEntity::getId)
                .collect(Collectors.toSet());
        final ItemImpactResponse own = impactEstimator.estimate(itemId, versionIds, proposal.classification());
        // D-B: el PUT del cuestionario corrige tambien las copias anteriores con intentos; el aviso las cuenta.
        ItemImpactResponse impact = own;
        for (final Proposed earlier : earlierProposals(organizationId, item, request)) {
            final Set<Long> earlierVersions = earlier.item().getVersions().stream().map(ItemVersionEntity::getId)
                    .collect(Collectors.toSet());
            impact = RecalculationImpactEstimator.merge(impact, impactEstimator.estimate(earlier.item().getId(),
                    earlierVersions, earlier.proposal().classification()));
        }
        return impact;
    }

    /** D23 - Las ediciones de un guardado, con los mismos guards que el PUT, simuladas en conjunto. */
    @Override
    @Transactional(readOnly = true)
    public ItemGradePreviewResponse previewGrades(final UUID organizationId, final List<QuestionEdit> edits,
                                                  final BigDecimal passThreshold, final String authorId) {
        final List<RecalculationGradePreview.Edit> proposals = new ArrayList<>();
        for (final QuestionEdit edit : edits) {
            final ItemEntity item = itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(edit.itemId(), organizationId)
                    .orElseThrow(() -> itemNotFound(edit.itemId(), authorId));
            editAccess.requireSimulable(item, authorId);
            final Proposal proposal = propose(item, edit.question());
            editGuards.rejectUneditable(edit.itemId(), proposal.history(), proposal.edited(),
                    proposal.classification(), true);
            proposals.add(new RecalculationGradePreview.Edit(item, proposal.edited(), proposal.classification()));
            // D-B: el PUT corrige tambien las copias mas viejas con intentos; la vista previa las simula.
            for (final Proposed earlier : earlierProposals(organizationId, item, edit.question())) {
                proposals.add(new RecalculationGradePreview.Edit(earlier.item(), earlier.proposal().edited(),
                        earlier.proposal().classification()));
            }
        }
        // La vista previa responde lo mismo que el PUT: un cambio de tipo con intentos abiertos es 409 (D23).
        openAttemptTypeGuard.requireSameTypeWherever(organizationId, edits);
        return gradePreview.estimate(organizationId, proposals, passThreshold);
    }

    /**
     * Obtiene los datos de la version vigente de un item.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId id del item
     * @param authorId identificador del autor
     * @return ItemResponseDto con la version activa
     */
    @Override
    @Transactional(readOnly = true)
    public ItemResponseDto getItem(final UUID organizationId, final Long itemId, final String authorId) {
        // HU11/HU112: an item of another course, of another organization or already deleted is not found (404).
        final ItemEntity item = itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(itemId, organizationId)
                .orElseThrow(() -> itemNotFound(itemId, authorId));
        bankAccess.requireReadable(item, authorId);

        final ItemVersionEntity latestVersion = item.getLatestVersion();
        if (latestVersion == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "la pregunta " + itemId + " no tiene versiones");
        }

        return toDto(item, latestVersion);
    }

    /**
     * HU108: los pedidos de generacion del lote que el profesor ya importo; ver
     * {@link ItemService#importedOrigins}.
     *
     * @param organizationId       HU112: the caller's organization
     * @param authorId             identificador del profesor
     * @param position             la posicion del origen
     * @param generationRequestIds los pedidos de generacion del lote
     * @return los pedidos que ya tienen un item vivo del profesor
     */
    @Override
    @Transactional(readOnly = true)
    public Set<UUID> importedOrigins(final UUID organizationId, final String authorId, final Integer position,
                                     final Collection<UUID> generationRequestIds) {
        if (generationRequestIds.isEmpty()) {
            return Set.of();
        }
        return itemRepository.findImportedOrigins(organizationId, authorId, position, generationRequestIds);
    }

    /**
     * HU84: el item vivo del profesor que ya salio de esa pregunta del generador.
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param origin   el pedido de generacion y la posicion de la pregunta
     * @param authorId identificador del profesor
     * @param cohortId HU111: el curso del banco en el que se importa
     * @return el item con su version vigente, o vacio si todavia no se importo
     */
    @Override
    @Transactional
    public Optional<ItemResponseDto> findImported(final UUID organizationId, final ItemOriginDto origin,
                                                  final String authorId, final UUID cohortId) {
        requireSameCourse(origin.courseCohortId(), cohortId);
        return itemRepository
                .findByOrganizationIdAndAuthorIdAndOriginGenerationRequestIdAndOriginPositionAndDeletedAtIsNull(
                        organizationId, authorId, origin.generationRequestId(), origin.position())
                .map(item -> {
                    // HU111: ya importada en el banco de otro curso; devolverla diria que quedo en este.
                    // Las anteriores a HU111 no tienen curso y se devuelven como antes (#11691).
                    if (item.getCourseCohortId() != null) {
                        requireSameCourse(item.getCourseCohortId(), cohortId);
                    }
                    // HU91: un item importado sin cohorte la recibe al reimportarlo (auditado, HU34); es la del curso.
                    // Solo si ya esta en un curso: a uno anterior a HU111 se le asigna en #11691, no aca.
                    if (item.getCourseCohortId() != null && item.completeOriginCohort(cohortId)) {
                        recordAudit(item.getId(), authorId, AuditOperation.UPDATE);
                    }
                    return toDto(item, item.getLatestVersion());
                });
    }

    /**
     * HU111: la pregunta generada para un curso no se carga en el banco de otro.
     *
     * @param generated la cohorte del pedido de generacion o de la pregunta ya importada, o {@code null}
     * @param cohortId  el curso en el que se carga
     * @throws FieldRuleViolationException 400 si son cursos distintos; HU108 (#11430): con el campo y la regla como
     *                                     datos, para la importacion de archivos
     */
    private static void requireSameCourse(final UUID generated, final UUID cohortId) {
        if (generated != null && !generated.equals(cohortId)) {
            throw new FieldRuleViolationException(HttpStatus.BAD_REQUEST, ORIGIN_COURSE_FIELD, ORIGIN_COURSE_MISMATCH);
        }
    }

    /**
     * Lista una pagina de los items del autor con su version vigente, opcionalmente
     * filtrada por tipo y por busqueda, ordenada (CA4, HU11 CA1 + HU58).
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param authorId identificador del autor
     * @param query    los filtros, el orden y la pagina pedidos
     * @return la pagina de items (sin criterion) con la version vigente de cada uno y sus totales
     */
    @Override
    @Transactional(readOnly = true)
    public PageResponseDto<ItemSummaryResponse> listItems(final UUID organizationId, final String authorId,
                                                          final ItemBankQuery query) {
        final ItemCategoryFilter category = query.category();
        if (category.categoryId() != null && category.onlyUncategorized()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "categoryId: no se combina con uncategorized=true");
        }
        if (category.categoryId() != null) {
            // HU110 (escenario 5): filtrar por una categoria ajena da el 404 de una pregunta ajena. BAN-07: la del
            // curso que se lista sirve, sea de quien sea.
            itemCategoryService.requireVisible(organizationId, category.categoryId(), authorId, query.cohortId());
        }
        PageOffsets.requireFits(query.page(), query.size());
        final Pageable pageable = PageRequest.of(query.page(), query.size(), ItemListingQuery.sort(query.sort()));
        final Page<ItemBankRow> rows = itemRepository.searchBankSummaries(organizationId, authorId, query.type(),
                ItemListingQuery.likePattern(query.q()), category, query.cohortId(), pageable);
        // Una sola consulta mas por pagina, no una por fila.
        final Map<Long, List<ItemCategorySummary>> categories = itemCategoryService.categoriesOf(
                rows.getContent().stream().map(ItemBankRow::itemId).toList());
        return PageResponseDto.of(rows.map(row ->
                ItemSummaryResponse.of(row, categories.getOrDefault(row.itemId(), List.of()))));
    }

    /**
     * CI-72 - Los contenidos en los que se copio una pregunta del banco (HU50).
     *
     * <p>Solo para preguntas del banco: una copia no esta en "Mi banco", asi que se
     * responde 404 igual que ante una pregunta ajena o dada de baja (HU11, D8).</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId   la pregunta del banco
     * @param authorId el profesor dueno de la pregunta
     * @return una fila por copia, del contenido mas nuevo al mas viejo
     */
    @Override
    @Transactional(readOnly = true)
    public List<ItemUsageResponse> listUsages(final UUID organizationId, final Long itemId, final String authorId) {
        final ItemEntity item = itemRepository.findByIdAndOrganizationIdAndDeletedAtIsNull(itemId, organizationId)
                .filter(found -> !found.isCopy())
                .orElseThrow(() -> itemNotFound(itemId, authorId));
        bankAccess.requireReadable(item, authorId);
        return itemRepository.findCopiesOf(itemId, authorId);
    }

    /**
     * Logically deletes a bank item, marking the deletion instant (HU11 CA2).
     *
     * <p>Atomic and idempotent: a single {@code UPDATE ... WHERE deleted_at IS NULL}
     * transitions the item, so two concurrent deletions neither both mark it nor
     * write two audit entries. Only the call that actually deletes it audits, once.
     * An item of another course (or of another author, when it has no course) or an unknown id gives 404.</p>
     *
     * <p>HU50 (CI-72): la copia de un contenido no se da de baja (409). Su contenido la
     * sigue usando, y una vez dada de baja ya no se podria editar para arreglarla.</p>
     *
     * @param organizationId HU112: the caller's organization, from the validated gateway context
     * @param itemId   identity of the item to delete
     * @param authorId the caller: a teacher of the item's course, or its author when it has none
     */
    @Override
    public void deleteItem(final UUID organizationId, final Long itemId, final String authorId) {
        itemRepository.lockForEdit(itemId);
        final ItemEntity item = itemRepository.findByIdAndOrganizationId(itemId, organizationId)
                .orElseThrow(() -> itemNotFound(itemId, authorId));
        bankAccess.requireWritable(item, authorId);
        final int marked = itemRepository.markDeleted(itemId, organizationId, clock.instant());
        if (marked > 0) {
            recordAudit(itemId, authorId, AuditOperation.DELETE);
            return;
        }
        if (item.isCopy()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "la pregunta " + itemId
                    + " es la copia de un cuestionario: se edita ahi y no se da de baja");
        }
        // Already deleted: idempotent, nothing else to do and no new audit entry.
    }

    /**
     * Guarda la version nueva en el momento, para que un choque se vea aca y no al commitear.
     *
     * <p>El numero de version sale de contar las que hay: si dos ediciones de la misma pregunta
     * llegan a la vez, las dos calculan el mismo y la base rechaza a la segunda por
     * {@code uq_item_version}. Eso es un 409 que se arregla releyendo, no un 500 (HU11).</p>
     *
     * @param item la pregunta con su version nueva agregada
     * @return la pregunta guardada
     */
    private ItemEntity saveEdition(final ItemEntity item) {
        try {
            return itemRepository.saveAndFlush(item);
        } catch (DataIntegrityViolationException ex) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "otra edicion de la pregunta " + item.getId() + " se guardo primero; recargala y volve a editar", ex);
        }
    }

    /**
     * La version que dejaria la edicion, sin guardarla: los ids de opcion completos, la clave normalizada y
     * la clasificacion contra la vigente. La usan el {@code PUT} y la vista del impacto (HU51), para que el
     * aviso y el guardado clasifiquen con el mismo codigo.
     *
     * @param item    la pregunta, con su historial
     * @param request la edicion
     * @return la propuesta
     */
    private Proposal propose(final ItemEntity item, final ItemRequestDto request) {
        final List<ItemVersionView> history = item.getVersions().stream().map(this::view).toList();
        final JsonNode normalizedPayload = OptionIdAssigner.assign(request.getType(),
                ItemPayloadNormalizer.normalize(request.getPayload()), history);
        final JsonNode normalizedCriterion = criterionToStore(request.getCriterion());
        final ItemVersionView edited = new ItemVersionView(request.getType(), request.getStatement(),
                normalizedPayload, normalizedCriterion);
        // La clasificacion es pura y va antes de los guards: el del mago (HU52, opcion C) solo frena
        // las ediciones que cambian la correccion.
        final EditClassification classification = history.isEmpty()
                ? EditClassification.RECALCULATION
                : editClassifier.classify(history.getLast(), edited);
        return new Proposal(history, normalizedPayload, normalizedCriterion, edited, classification);
    }

    /**
     * D23 (D-B): la edicion propuesta sobre cada copia anterior con intentos, con los mismos rechazos que corre
     * {@link #updateItem} sobre ellas en el PUT (curso archivado, CI-73, HU52, opciones reutilizadas HU48 con el
     * historial de cada copia). Asi la vista previa responde el mismo 409 que el PUT y no uno que nombra una
     * pregunta que el profesor no vio.
     *
     * @param organizationId HU112: the caller's organization
     * @param copy           la copia que nombra la edicion
     * @param request        la edicion
     * @return la propuesta de cada copia anterior, ya validada
     */
    private List<Proposed> earlierProposals(final UUID organizationId, final ItemEntity copy,
                                            final ItemRequestDto request) {
        final List<Proposed> proposed = new ArrayList<>();
        for (final ItemEntity earlier : earlierCopies.withAttempts(organizationId, copy)) {
            final Proposal proposal = propose(earlier, request);
            editGuards.rejectUneditable(earlier.getId(), proposal.history(), proposal.edited(),
                    proposal.classification(), true);
            proposed.add(new Proposed(earlier, proposal));
        }
        return proposed;
    }

    /**
     * Una copia anterior con la edicion propuesta sobre ella.
     *
     * @param item     la copia
     * @param proposal la propuesta, clasificada contra el historial de la copia
     */
    private record Proposed(ItemEntity item, Proposal proposal) {
    }

    /**
     * HU18-D3/HU11: distingue pertenencia para la metrica sin cambiar el 404 publico.
     * HU11/HU50: preguntas inexistentes, ajenas, dadas de baja o copias responden el mismo 404
     * para no revelar su existencia ni permitir administrar copias desde el banco.
     * Solo relee el item despues de que la consulta autorizada haya rechazado el acceso.
     * @param itemId identificador solicitado
     * @param authorId profesor que solicita el recurso
     * @return el mismo error publico para preguntas ajenas e inexistentes
     */
    private ResponseStatusException itemNotFound(final Long itemId, final String authorId) {
        final String message = "no existe la pregunta " + itemId;
        final boolean foreignItem = itemRepository.findById(itemId)
                .filter(item -> !authorId.equals(item.getAuthorId())).isPresent();
        return foreignItem
                ? new OwnershipDeniedException(HttpStatus.NOT_FOUND, message)
                : new ResponseStatusException(HttpStatus.NOT_FOUND, message);
    }

    /**
     * El {@code criterion} tal como se guarda: normalizado a snake_case, o un objeto vacio
     * si no vino.
     *
     * <p>Solo la respuesta abierta llega hasta aca sin criterio (HU13, CA3); a los demas
     * tipos ya los freno {@code ItemPayloadConsistentValidator}. Se guarda {@code {}} y no
     * {@code NULL} porque la columna es {@code NOT NULL} y "sin rubrica" no es un dato que
     * falte: es una rubrica vacia.</p>
     *
     * @param criterion el criterio del request, o {@code null}
     * @return el criterio a persistir, nunca {@code null}
     */
    private static JsonNode criterionToStore(final JsonNode criterion) {
        if (criterion == null || criterion.isNull()) {
            return JsonNodeFactory.instance.objectNode();
        }
        return ItemPayloadNormalizer.normalize(criterion);
    }

    /**
     * La version guardada como la comparan las reglas de edicion (HU48).
     *
     * @param version la version persistida
     * @return su payload y su clave ya leidos como JSON
     */
    @SuppressWarnings("PMD.UnusedPrivateMethod")
    private ItemVersionView view(final ItemVersionEntity version) {
        return new ItemVersionView(version.getType(), version.getStatement(), parseJson(version.getPayload()),
                parseJson(version.getCriterion()));
    }

    private void recordAudit(final Long itemId, final String authorId, final AuditOperation operation) {
        itemAuditRepository.save(new ItemAuditEntity(itemId, authorId, operation, clock.instant()));
    }

    private ItemResponseDto toDto(final ItemEntity item, final ItemVersionEntity version) {
        return ItemResponseDto.builder()
                .itemId(item.getId())
                .itemVersionId(version != null ? version.getId() : null)
                .versionNumber(version != null ? version.getVersionNumber() : null)
                .statement(version != null ? version.getStatement() : null)
                .type(version != null ? version.getType() : null)
                .payload(version != null ? parseJson(version.getPayload()) : null)
                .criterion(version != null ? parseJson(version.getCriterion()) : null)
                .aiCorrection(version != null && version.isAiCorrection())
                .authorId(item.getAuthorId())
                .totalVersions(item.getVersions().size())
                .createdAt(version != null ? version.getCreatedAt() : item.getCreatedAt())
                .origin(item.getOriginGenerationRequestId() != null
                        ? new ItemOriginDto(item.getOriginGenerationRequestId(), item.getOriginPosition(),
                                item.getOriginCourseCohortId(), item.getOriginSource())
                        : null)
                .sharingId(item.getSharingId())
                .sharedAt(item.getSharedAt())
                .categories(itemCategoryService.categoriesOf(List.of(item.getId()))
                        .getOrDefault(item.getId(), List.of()))
                .build();
    }

    /**
     * Relee como {@link JsonNode} el {@code payload}/{@code criterion} que se guardo como texto (HU12).
     *
     * <p>El texto siempre viene de {@link JsonNode#toString()} sobre lo que ya valido
     * {@code ItemPayloadConsistentValidator} al entrar. Jackson 3 hace de
     * {@code JacksonException} una excepcion unchecked, asi que un dato corrupto en la
     * base se propaga solo, sin necesidad de capturarla aca.</p>
     *
     * @param raw el texto JSON persistido
     * @return el arbol JSON equivalente
     */
    private JsonNode parseJson(final String raw) {
        return objectMapper.readTree(raw);
    }

    /**
     * Una edicion armada y clasificada, todavia sin guardar.
     *
     * @param history        las versiones que ya tiene la pregunta
     * @param payload        el payload normalizado, con los ids de opcion
     * @param criterion      la clave normalizada
     * @param edited         la version propuesta
     * @param classification errata o recalculo
     */
    private record Proposal(List<ItemVersionView> history, JsonNode payload, JsonNode criterion,
                            ItemVersionView edited, EditClassification classification) {
    }
}
