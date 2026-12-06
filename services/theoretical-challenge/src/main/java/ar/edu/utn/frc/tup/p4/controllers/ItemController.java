package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategoriesRequest;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemCategorySummary;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemImpactResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemGradePreviewResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemsGradePreviewRequest;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemSummaryResponse;
import ar.edu.utn.frc.tup.p4.dtos.item.ItemUsageResponse;
import ar.edu.utn.frc.tup.p4.models.ItemBankQuery;
import ar.edu.utn.frc.tup.p4.models.ItemCategoryFilter;
import ar.edu.utn.frc.tup.p4.models.ItemType;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.models.IdempotentOperation;
import ar.edu.utn.frc.tup.p4.services.CourseBankGuard;
import ar.edu.utn.frc.tup.p4.services.IdempotentCreation;
import ar.edu.utn.frc.tup.p4.services.IdempotentCreation.Outcome;
import ar.edu.utn.frc.tup.p4.services.ItemCategoryService;
import ar.edu.utn.frc.tup.p4.services.ItemImportService;
import ar.edu.utn.frc.tup.p4.services.ItemImportService.ItemImport;
import ar.edu.utn.frc.tup.p4.services.ItemService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Controller para la gestion de items versionados del banco de preguntas (HU10).
 *
 * <p>El path base sale de property para desacoplar el enrutamiento del gateway (Sprint 0).</p>
 *
 * <p>Issue #204: los permisos del banco admiten profesores y gestores. La pertenencia al curso y la
 * escritura las decide Cursos en cada solicitud; el rol global no habilita bancos ajenos. Se conserva
 * el 404 de las preguntas ajenas para no revelar su existencia. HU18: alumnos y microservicios
 * no acceden a las operaciones de personas.</p>
 */
@CoursesUnavailableResponse
@RestController
@RequestMapping("${app.endpoints.items}")
@RequiredArgsConstructor
@Validated
public class ItemController {


    /** Codigos que repiten las anotaciones de la documentacion. */
    private static final String OK = "200";
    /** Item inexistente, ajeno o dado de baja (HU11). */
    private static final String NOT_FOUND = "404";
    /** Datos o parametros invalidos. */
    private static final String BAD_REQUEST = "400";

    /** Codigo HTTP 409 de las respuestas documentadas. */
    private static final String CONFLICT = "409";

    /** Codigo HTTP de un pedido que se entiende pero no se puede procesar. */
    private static final String UNPROCESSABLE = "422";

    /** Tamano maximo de pagina admitido en el listado (HU58). */
    private static final int MAX_PAGE_SIZE = 50;

    /** HU111: el curso en el que se crea la pregunta. */
    static final String COHORT_PARAM = "HU111: el curso del banco. Obligatorio: una pregunta del banco solo se crea "
            + "dentro de un curso, del que el profesor tiene que ser docente con escritura segun Cursos (Tema 02)";

    /** Servicio de items del banco de preguntas. */
    private final ItemService itemService;

    /** HU84: alta sin duplicados de los items que vienen del generador de Tema 07. */
    private final ItemImportService itemImportService;

    /** HU110: las categorias de cada pregunta. */
    private final ItemCategoryService itemCategoryService;

    /** HU111: solo un docente del curso usa el banco de ese curso. */
    private final CourseBankGuard courseBankGuard;

    /** Issue #180: the creation with an Idempotency-Key. */
    private final IdempotentCreation idempotentCreation;

    /** Issue #180: how the Idempotency-Key header is documented. */
    static final String IDEMPOTENCY_PARAM = "Issue #180: optional, 8 to 128 visible ASCII characters. A retry with "
            + "the same key and the same request replays the original response and status without creating "
            + "anything; the same key with a different request answers 409 THEORY_IDEMPOTENCY_KEY_REUSED. "
            + "The key is scoped per organization, caller and endpoint";

    /**
     * Da de alta un nuevo item con su primera version.
     *
     * <p>HU84: con {@code origin}, si el profesor ya importo esa pregunta del generador, responde
     * 200 con el item existente en lugar de crear otro. Asi el front puede repetir una importacion
     * cortada sin dejar preguntas repetidas.</p>
     *
     * <p>HU111: la pregunta nace en el curso {@code cohortId}, del que el profesor tiene que ser docente.</p>
     *
     * @param request datos del enunciado
     * @param principal identidad inyectada por el filtro del gateway
     * @param cohortId HU111: el curso del banco
     * @param idempotencyKey issue #180: optional key that makes a retry replay the original response
     * @return 201 Created con el item nuevo, o 200 OK con el que ya estaba importado
     */
    @Operation(summary = "Crear nuevo item", description = "Crea un item y su primera version en el banco. "
            + "HU84: con origin, si el profesor ya tiene un item no borrado con ese origen, responde 200 con ese "
            + "item y no crea otro. HU111: ?cohortId= es obligatorio y la pregunta queda en ese curso; el "
            + "profesor tiene que ser docente del curso con escritura (403 si no, 503 si Cursos no responde).")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Item creado exitosamente",
                    content = @Content(schema = @Schema(implementation = ItemResponseDto.class))),
            @ApiResponse(responseCode = OK, description = "HU84: la pregunta de ese origen ya estaba importada; "
                    + "devuelve el item existente sin modificarlo",
                    content = @Content(schema = @Schema(implementation = ItemResponseDto.class))),
            @ApiResponse(responseCode = BAD_REQUEST, description = "Datos invalidos",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNPROCESSABLE, description = "Tipo de pregunta diferido (CONVERSATION, "
                    + "STRUCTURED_DEBATE): message \"type: item.type.deferred\" (HU13)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "Issue #180: the Idempotency-Key was already used "
                    + "with a different request (THEORY_IDEMPOTENCY_KEY_REUSED)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "401", description = "No autenticado",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<ItemResponseDto> createItem(
            @Valid @RequestBody final ItemRequestDto request,
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @Parameter(description = COHORT_PARAM) @RequestParam final UUID cohortId,
            @Parameter(description = IDEMPOTENCY_PARAM)
            @RequestHeader(value = IdempotentCreation.HEADER, required = false) final String idempotencyKey) {
        courseBankGuard.requireWriter(principal.organizationId(), cohortId, principal.id());
        if (idempotencyKey == null) {
            final Outcome<ItemResponseDto> outcome = create(principal, request, cohortId);
            return ResponseEntity.status(outcome.status()).body(outcome.body());
        }
        final Map<String, Object> fingerprinted = new LinkedHashMap<>();
        fingerprinted.put("cohort_id", cohortId);
        fingerprinted.put("body", request);
        final Outcome<ItemResponseDto> outcome = idempotentCreation.create(new IdempotentCreation.Call(
                principal.organizationId(), principal.id(), IdempotentOperation.ITEM_CREATE, idempotencyKey,
                fingerprinted), ItemResponseDto.class, () -> create(principal, request, cohortId));
        return ResponseEntity.status(outcome.status()).body(outcome.body());
    }

    private Outcome<ItemResponseDto> create(final GatewayPrincipal principal, final ItemRequestDto request,
                                            final UUID cohortId) {
        if (request.getOrigin() != null) {
            final ItemImport imported = itemImportService.importItem(principal.organizationId(), request, principal.id(), cohortId);
            return new Outcome<>(imported.created() ? HttpStatus.CREATED : HttpStatus.OK, imported.item());
        }
        return new Outcome<>(HttpStatus.CREATED,
                itemService.createItem(principal.organizationId(), request, principal.id(), cohortId));
    }

    /**
     * Edita un item existente generando una nueva version inmutable de su contenido.
     *
     * @param itemId id inmutable del item
     * @param request nuevos datos del enunciado
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 OK con el ItemResponseDto actualizado
     */
    @Operation(summary = "Editar item", description = "Crea una nueva version del item preservando las anteriores")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Nueva version creada exitosamente",
                    content = @Content(schema = @Schema(implementation = ItemResponseDto.class))),
            @ApiResponse(responseCode = BAD_REQUEST, description = "Datos invalidos",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "La edicion no se puede hacer sobre esta pregunta y "
                    + "no se crea version: hace falta una pregunta nueva. Reutiliza el id de una opcion con otro "
                    + "significado (\"payload.option_ids: item.edit.option_id_reused\", HU48); la convierte en una "
                    + "pregunta que corrige un profesor dentro de un contenido inmediato "
                    + "(\"type: item.edit.teacher_review_in_immediate_content\", CI-73); en un cuestionario del mago, "
                    + "rompe sus reglas (\"quiz_mode: content.wizard.single_correct\" y las demas claves de la "
                    + "composicion) o cambia la correccion de una pregunta que un intento abierto ya confirmo "
                    + "(\"quiz_mode: content.wizard.attempts_in_progress\", HU52 opcion C); o la pregunta esta en un "
                    + "contenido de un curso archivado (\"course_cohort_id: item.edit.course_archived\", HU51, CI-54)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "428", description = "HU51 (CI-66): la edicion recalcula y no trae "
                    + "\"recalculation_confirmed\": true. No se crea version. message "
                    + "\"recalculation_confirmed: item.edit.recalculation_confirmation_required\"; antes hay que "
                    + "mostrar el impacto (POST /items/{itemId}/impact) y pedir la confirmacion",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNPROCESSABLE, description = "Tipo de pregunta diferido (CONVERSATION, "
                    + "STRUCTURED_DEBATE): message \"type: item.type.deferred\" (HU13)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "Item no encontrado",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PutMapping("/{itemId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<ItemResponseDto> updateItem(
            @PathVariable final Long itemId,
            @Valid @RequestBody final ItemRequestDto request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        final ItemResponseDto response = itemService.updateItem(principal.organizationId(), itemId, request, principal.id());
        return ResponseEntity.ok(response);
    }

    /**
     * HU51 (CI-66, CI-72, CA1): lo que cambiaria una edicion si se guardara, sin guardar nada.
     *
     * @param itemId    id del item
     * @param request   la edicion propuesta, el mismo cuerpo que el {@code PUT}
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 OK con la clasificacion, las entregas estimadas y los contenidos afectados
     */
    @Operation(summary = "Ver el impacto de una edicion",
            description = "HU51: clasifica la edicion propuesta (HU48) y estima a cuantas entregas y a que contenidos "
                    + "afectaria, sin crear version, auditoria ni recalculo. La cantidad es una estimacion: HU53 cuenta "
                    + "las reales al guardar. Responde los mismos 409 que el PUT, asi el front los muestra antes de "
                    + "pedir la confirmacion. La lista de contenidos trae curso y cantidad de entregas, nunca alumnos.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Impacto estimado",
                    content = @Content(schema = @Schema(implementation = ItemImpactResponse.class))),
            @ApiResponse(responseCode = BAD_REQUEST, description = "Datos invalidos",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "La edicion no se podria guardar, con las mismas claves "
                    + "que el PUT (curso archivado, CI-73, mago, opcion reutilizada)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNPROCESSABLE, description = "Tipo de pregunta diferido (HU13)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "Item no encontrado",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping("/{itemId}/impact")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<ItemImpactResponse> previewImpact(
            @PathVariable final Long itemId,
            @Valid @RequestBody final ItemRequestDto request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(itemService.previewImpact(principal.organizationId(), itemId, request,
                principal.id()));
    }

    /**
     * D23 - Vista previa conjunta: las notas que dejarian todas las ediciones de un guardado juntas.
     * @param request las preguntas editadas y el umbral opcional del Motor
     * @param principal identidad del gateway
     * @return conteos y una fila por entrega afectada
     */
    @Operation(summary = "Simular notas de varias ediciones juntas", description = "D23: calcula el efecto de todas las "
            + "claves propuestas de un mismo guardado a la vez, sin guardar nada. Una entrega afectada por dos "
            + "ediciones aparece una sola vez y con la nota que le queda. Una nota total fijada a mano se informa "
            + "como MANUAL_TOTAL y no cuenta en suben ni bajan.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = BAD_REQUEST, description = "Ediciones o umbral invalidos",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = OK, description = "Notas simuladas",
                    content = @Content(schema = @Schema(implementation = ItemGradePreviewResponse.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "Pregunta inexistente o de otro profesor",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = CONFLICT, description = "Alguna edicion propuesta no se puede guardar",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping("/impact-preview")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<ItemGradePreviewResponse> previewGrades(
            @Valid @RequestBody final ItemsGradePreviewRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(itemService.previewGrades(principal.organizationId(), request.questionEdits(),
                request.passThreshold(), principal.id()));
    }

    /**
     * Obtiene los datos de la version vigente de un item.
     *
     * @param itemId id del item
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 OK con el item y su version vigente
     */
    @Operation(summary = "Obtener item", description = "Obtiene los datos de la version vigente de un item")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Item encontrado",
                    content = @Content(schema = @Schema(implementation = ItemResponseDto.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "Item no encontrado",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/{itemId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<ItemResponseDto> getItem(
            @PathVariable final Long itemId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        final ItemResponseDto response = itemService.getItem(principal.organizationId(), itemId, principal.id());
        return ResponseEntity.ok(response);
    }

    /**
     * Lista una pagina de los items del autor autenticado con sus versiones vigentes,
     * opcionalmente filtrados por tipo (HU58).
     *
     * @param principal identidad inyectada por el filtro del gateway
     * @param type      tipo por el que filtrar la version vigente, o ausente para todos
     * @param q         busqueda sobre el enunciado vigente, o ausente para no filtrar
     * @param sort      orden como {@code campo,dir}, o ausente para el orden por defecto
     * @param filter    HU110/HU111: filtros del banco por categoria ({@code categoryId}/{@code uncategorized})
     *                  y por curso ({@code cohortId}), o ninguno para todas
     * @param page      numero de pagina, base 0
     * @param size      tamano de pagina, entre 1 y {@value #MAX_PAGE_SIZE}
     * @return 200 OK con la pagina de items y sus totales
     */
    @Operation(summary = "Listar items paginados",
            description = "Lista una pagina de los items del profesor con su version vigente; "
                    + "?type= filtra por tipo, ?q= busca en el enunciado, "
                    + "?sort=campo,dir ordena (valores aceptados: item_id, statement, type, version_number, updated_at), "
                    + "y ?page=/?size= paginan del lado del servidor. HU110: ?categoryId= deja solo las preguntas de "
                    + "esa categoria y ?uncategorized=true solo las que no tienen ninguna; cada fila trae sus categories. "
                    + "HU111: ?cohortId= deja solo las preguntas de ese curso, del que el profesor tiene que ser docente "
                    + "(403 si no, 503 si Cursos no responde); cada fila trae su course_cohort_id")
    @ApiResponses(value = {
            // Sin schema explicito: springdoc toma PageResponseDto<ItemSummaryResponse> del metodo y
            // publica los campos de cada item (used_in_contents incluido), que el generico borrado perdia.
            @ApiResponse(responseCode = OK, description = "Pagina de items con totales"),
            @ApiResponse(responseCode = BAD_REQUEST, description = "Tipo invalido o paginacion fuera de rango. Un tipo "
                    + "diferido (CONVERSATION, STRUCTURED_DEBATE) en ?type= tambien es 400 y no 422: el filtro solo "
                    + "acepta tipos del banco, y el 422 de HU13 es para el alta y la edicion. HU110: tambien categoryId "
                    + "junto con uncategorized=true",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "HU110: categoryId no es una categoria del profesor "
                    + "(inexistente, ajena o borrada)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<PageResponseDto<ItemSummaryResponse>> listItems(
            @AuthenticationPrincipal final GatewayPrincipal principal,
            @RequestParam(required = false) final ItemType type,
            @RequestParam(required = false) final String q,
            @RequestParam(required = false) final String sort,
            @ParameterObject final ItemCategoryFilter filter,
            @RequestParam(defaultValue = "0")
            @Min(value = 0, message = "debe ser mayor o igual a 0") final int page,
            @RequestParam(defaultValue = "10")
            @Min(value = 1, message = "debe ser mayor o igual a 1")
            @Max(value = MAX_PAGE_SIZE, message = "no puede superar " + MAX_PAGE_SIZE) final int size) {
        if (filter.cohortId() != null) {
            courseBankGuard.requireReader(principal.organizationId(), filter.cohortId(), principal.id());
        }
        return ResponseEntity.ok(itemService.listItems(principal.organizationId(), principal.id(),
                new ItemBankQuery(type, q, sort, filter, filter.cohortId(), page, size)));
    }

    /**
     * HU110: reemplaza las categorias de una pregunta del banco sin crear una version nueva.
     *
     * @param itemId    la pregunta del banco del profesor
     * @param request   el conjunto completo de categorias
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 OK con las categorias que quedaron
     */
    @Operation(summary = "Cambiar las categorias de una pregunta",
            description = "HU110: reemplaza el conjunto completo de categorias de la pregunta; la lista vacia la deja "
                    + "sin categoria. No crea una version ni toca las notas ni los contenidos que la usan.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Las categorias que quedaron, por nombre"),
            @ApiResponse(responseCode = BAD_REQUEST, description = "Falta category_ids o tiene un elemento nulo",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "La pregunta o alguna categoria no es del profesor "
                    + "(inexistente, ajena, borrada o, la pregunta, una copia de un contenido); no se cambia nada",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = UNPROCESSABLE, description = "Mas de 20 categorias distintas: code "
                    + "THEORY_ITEM_CATEGORY_LIMIT_EXCEEDED, params.max",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PutMapping("/{itemId}/categories")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<List<ItemCategorySummary>> assignCategories(
            @PathVariable final Long itemId,
            @Valid @RequestBody final ItemCategoriesRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(itemCategoryService.assign(principal.organizationId(), itemId, request.categoryIds(),
                principal.id()));
    }

    /**
     * CI-72 - En que contenidos se copio una pregunta del banco (HU50).
     *
     * @param itemId    la pregunta del banco
     * @param principal identidad inyectada por el filtro del gateway
     * @return 200 OK con una fila por copia; vacia si la pregunta no se uso
     */
    @Operation(summary = "Listar los contenidos que copiaron una pregunta",
            description = "HU50: al componer, cada pregunta se copia y el contenido usa la copia. Arreglar la pregunta "
                    + "en el banco no cambia esas copias; esta lista dice cuales son, para editarlas en su contenido")
    @ApiResponses(value = {
            @ApiResponse(responseCode = OK, description = "Las copias de la pregunta, del contenido mas nuevo "
                    + "al mas viejo"),
            @ApiResponse(responseCode = NOT_FOUND, description = "La pregunta no esta en el banco del profesor: no existe, "
                    + "es de otro profesor, esta dada de baja o es una copia",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping("/{itemId}/contents")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_READ, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<List<ItemUsageResponse>> listUsages(
            @PathVariable final Long itemId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(itemService.listUsages(principal.organizationId(), itemId, principal.id()));
    }

    /**
     * Logically deletes an owned item, keeping the row for referenced versions (HU11).
     *
     * @param itemId    id of the item to delete
     * @param principal identity injected by the gateway filter
     * @return 204 No Content
     */
    @Operation(summary = "Logically delete an item",
            description = "Marks the item as deleted so it leaves the listing, without physical delete. "
                    + "HU11/HU20: es una baja logica (deleted_at), conserva las versiones que ya usaron contenidos y "
                    + "evaluaciones, y deja su fila DELETE en item_audit (HU34). Es idempotente; un item inexistente "
                    + "o de otro profesor da 404 igual, para no revelar que ids existen.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "204", description = "Item logically deleted"),
            @ApiResponse(responseCode = CONFLICT, description = "HU50: el item es la copia de un cuestionario; "
                    + "se edita en su cuestionario y no se da de baja",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = NOT_FOUND, description = "Item not found",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @DeleteMapping("/{itemId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.ITEM_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<Void> deleteItem(
            @PathVariable final Long itemId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        itemService.deleteItem(principal.organizationId(), itemId, principal.id());
        return ResponseEntity.noContent().build();
    }
}
