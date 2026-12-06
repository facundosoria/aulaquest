package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.security.Permissions;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposeContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.ComposedContentResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.ContentPageResponse;
import ar.edu.utn.frc.tup.p4.dtos.contents.EditContentRequest;
import ar.edu.utn.frc.tup.p4.dtos.contents.UpdateContentPointsRequest;
import ar.edu.utn.frc.tup.p4.models.IdempotentOperation;
import ar.edu.utn.frc.tup.p4.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.services.ContentCatalog;
import ar.edu.utn.frc.tup.p4.services.ContentComposer;
import ar.edu.utn.frc.tup.p4.services.ContentEditor;
import ar.edu.utn.frc.tup.p4.services.ContentPointsEditor;
import ar.edu.utn.frc.tup.p4.services.IdempotentCreation;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.Map;
import java.util.UUID;

/**
 * HU14 - El profesor compone un contenido teorico con preguntas de su banco.
 *
 * <p>El path sale de {@code app.paths.contents} y no de un literal: todavia no
 * sabemos si el gateway del G12 nos reenvia con el prefijo {@code /api} o sin el,
 * y cuando se sepa se cambia en un solo lugar.</p>
 */
@CoursesUnavailableResponse
@RestController
@RequestMapping("${app.paths.contents}")
public class ContentController {

    /** El codigo HTTP de un pedido invalido, como lo declara la documentacion de la API. */
    private static final String BAD_REQUEST = "400";

    /** El codigo HTTP de un llamador sin permiso, como lo declara la documentacion de la API. */
    private static final String FORBIDDEN = "403";

    /** El tamano de pagina que trae el listado cuando no se pide uno. */
    private static final String DEFAULT_PAGE_SIZE = "20";

    /** Quien compone de verdad: valida contra el banco, calcula y persiste. */
    private final ContentComposer composer;

    /** Quien lista: pagina los contenidos propios del profesor (HU60). */
    private final ContentCatalog catalog;

    /** Quien cambia los puntajes de un contenido ya compuesto (HU49). */
    private final ContentPointsEditor pointsEditor;

    /** HU112: the content must be of the caller's organization. */
    private final OrganizationGuard organizations;

    /** Quien crea la version nueva de un cuestionario. */
    private final ContentEditor contentEditor;

    /** Issue #180: the composition with an Idempotency-Key. */
    private final IdempotentCreation idempotentCreation;

    /**
     * Crea el controller.
     *
     * @param contentComposer quien compone el contenido
     * @param contentCatalog  quien lista los contenidos propios
     * @param editor          quien cambia los puntajes de un contenido
     * @param guard           HU112: the organization check of the content
     * @param quizEditor      quien edita las preguntas de un cuestionario sin intentos
     * @param idempotency     issue #180: the composition with an Idempotency-Key
     */
    public ContentController(final ContentComposer contentComposer, final ContentCatalog contentCatalog,
                             final ContentPointsEditor editor, final OrganizationGuard guard,
                             final ContentEditor quizEditor, final IdempotentCreation idempotency) {
        this.composer = contentComposer;
        this.catalog = contentCatalog;
        this.pointsEditor = editor;
        this.organizations = guard;
        this.contentEditor = quizEditor;
        this.idempotentCreation = idempotency;
    }

    /**
     * Compone un contenido. El profesor es el que trae el gateway, nunca uno que
     * venga en el body, y el modo de correccion lo calcula el servicio (CI-73).
     *
     * @param teacher quien llama, armado por el filtro de identidad
     * @param request las preguntas con su orden y su puntaje
     * @param idempotencyKey issue #180: optional key that makes a retry replay the original response
     * @return 201 con el contenido creado
     */
    @Operation(
            summary = "Componer un contenido teorico",
            description = "Arma un contenido con preguntas del banco propio del profesor. El puntaje total y el "
                    + "modo de correccion los calcula el servicio (CI-73): si el pedido trae 'correccion', se ignora. "
                    + "HU71: 'grade_scale' (10 o 100, 100 si no se envia) es solo de presentacion; los puntajes se "
                    + "envian siempre sobre 100 y tienen que sumar 100,00 tambien con escala 10. "
                    + "HU78: 'quiz_mode' WIZARD compone un cuestionario del mago (STANDARD si no se envia): "
                    + "cada pregunta tiene que ser de opcion multiple, con 4 opciones o mas, una sola correcta "
                    + "y sin penalizacion. "
                    + "HU51: 'course_cohort_id' (opcional) es la cohorte de Cursos donde se publica el desafio; se valida "
                    + "contra Cursos y no cambia al recomponer. Sirve para rechazar la edicion de sus preguntas cuando "
                    + "el curso se archiva.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "201", description = "Contenido creado",
                    content = @Content(schema = @Schema(implementation = ComposedContentResponse.class))),
            @ApiResponse(responseCode = BAD_REQUEST,
                    description = "El pedido no cumple el contrato, una pregunta esta dada de baja, o "
                            + "'grade_scale' no es un entero JSON (10.5, \"10\", true)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "401", description = "Falta la identidad de quien llama",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN,
                    description = "Quien llama no es profesor, alguna pregunta no esta en su banco, o (HU51) no es "
                            + "docente con escritura de la cohorte que manda en 'course_cohort_id' "
                            + "('course_cohort_id: content.course_cohort.not_member')",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409",
                    description = "Otro pedido esta componiendo el mismo desafio, o (HU51) se recompone el desafio con "
                            + "otra cohorte que la que ya tiene ('course_cohort_id: content.course_cohort.mismatch'), "
                            + "o (issue #180) el Idempotency-Key ya se uso con otro pedido "
                            + "(THEORY_IDEMPOTENCY_KEY_REUSED)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "503",
                    description = "HU51 (HU23): Cursos no respondio al validar 'course_cohort_id'; trae Retry-After",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "422",
                    description = "HU71: 'grade_scale' no es 10 ni 100 ('grade_scale: content.grade_scale.invalid'). "
                            + "HU49 y D-G: los puntajes se alejan de 100,00 mas de 0,005 x N, tope 0,05 "
                            + "('points: content.points.total_mismatch; "
                            + "sum: 99.90; tolerance: 0.015', con la suma actual y la tolerancia). "
                            + "HU78: 'quiz_mode' no es STANDARD ni WIZARD "
                            + "('quiz_mode: content.quiz_mode.invalid'), o en modo WIZARD una pregunta no cumple "
                            + "sus reglas: se nombra la primera ('items[1]: content.wizard.multiple_choice_only; "
                            + "item_version_id: 20'; tambien min_options, single_correct y penalty_not_allowed). "
                            + "En todos los casos no se crea nada",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PostMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<ComposedContentResponse> compose(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @Valid @RequestBody final ComposeContentRequest request,
            @Parameter(description = ItemController.IDEMPOTENCY_PARAM)
            @RequestHeader(value = IdempotentCreation.HEADER, required = false) final String idempotencyKey) {
        final ComposedContentResponse composed;
        if (idempotencyKey == null) {
            composed = composer.compose(teacher.organizationId(), teacher.id(), request);
        } else {
            composed = idempotentCreation.create(new IdempotentCreation.Call(teacher.organizationId(), teacher.id(),
                            IdempotentOperation.CONTENT_COMPOSE, idempotencyKey, Map.of("body", request)),
                    ComposedContentResponse.class, () -> new IdempotentCreation.Outcome<>(HttpStatus.CREATED,
                            composer.compose(teacher.organizationId(), teacher.id(), request))).body();
        }
        // El unico GET de un contenido es su vista de profesor: /contents/{id} no existe.
        final URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}/teacher-view")
                .buildAndExpand(composed.contentId())
                .toUri();
        return ResponseEntity.created(location).body(composed);
    }

    /**
     * Lista "Mis cuestionarios": los contenidos propios del profesor, del mas
     * nuevo al mas viejo (HU60 CA1).
     *
     * @param teacher quien llama, armado por el filtro de identidad
     * @param cohortId curso; sin curso lista las copias propias del marketplace
     * @param page    la pagina pedida, desde 0
     * @param size    el tamano de pagina pedido
     * @return 200 con la pagina de contenidos propios
     */
    @Operation(
            summary = "Listar los contenidos propios",
            description = "Devuelve los contenidos del profesor que llama, paginados y del mas nuevo al mas viejo. "
                    + "Nunca incluye contenidos de otro profesor.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Pagina de contenidos propios",
                    content = @Content(schema = @Schema(implementation = ContentPageResponse.class))),
            @ApiResponse(responseCode = BAD_REQUEST, description = "Pagina o tamano de pagina invalidos",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "401", description = "Falta la identidad de quien llama",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Quien llama no es profesor",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @GetMapping
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_READ,
            legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR, Permissions.ADMIN})
    public ResponseEntity<ContentPageResponse> list(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @RequestParam(required = false) final UUID cohortId,
            @Parameter(description = "Pagina pedida, desde 0") @RequestParam(defaultValue = "0") final int page,
            @Parameter(description = "Tamano de pagina pedido")
            @RequestParam(defaultValue = DEFAULT_PAGE_SIZE) final int size) {
        return ResponseEntity.ok(catalog.listCourse(teacher.organizationId(), teacher.id(), cohortId, page, size));
    }

    /**
     * Cambia los puntajes de un contenido ya compuesto, con la misma regla que al
     * componer: sumar exactamente 100,00 (HU49, CI-69).
     *
     * @param teacher   quien llama, armado por el filtro de identidad
     * @param contentId el contenido
     * @param request   el puntaje nuevo de cada pregunta
     * @return 200 con el contenido y su puntaje total
     */
    @Operation(
            summary = "Cambiar los puntajes de un contenido",
            description = "HU49: reemplaza el puntaje de todas las preguntas de un contenido propio. Tienen que venir "
                    + "todas, una vez cada una, con el item_version_id de la vista del profesor (desde HU50, el de la "
                    + "copia), y sumar exactamente 100,00 (CI-69). No admite intentos abiertos. "
                    + "HU53: si hay entregas, encola su recalculo y conserva la nota vigente hasta confirmar.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Puntajes guardados",
                    content = @Content(schema = @Schema(implementation = ComposedContentResponse.class))),
            @ApiResponse(responseCode = BAD_REQUEST,
                    description = "El pedido no cumple el contrato: un puntaje que falta, no es mayor a 0, tiene mas "
                            + "de 2 decimales, o una pregunta repetida",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "401", description = "Falta la identidad de quien llama",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Quien llama no es profesor, o el contenido es de otro",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "El contenido no existe",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409",
                    description = "El contenido tiene intentos abiertos ('content.points.has_attempts'): "
                            + "los alumnos ya vieron los puntajes de antes. No se modifica nada",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "422",
                    description = "Los puntajes se alejan de 100,00 mas de 0,005 x N, tope 0,05 "
                            + "('points: content.points.total_mismatch; sum: "
                            + "99.90; tolerance: 0.015'), o no son exactamente las preguntas del contenido "
                            + "('items: content.points.questions_mismatch'). No se modifica nada",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PutMapping("/{contentId}/points")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<ComposedContentResponse> updatePoints(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @Parameter(description = "El contenido") @PathVariable final UUID contentId,
            @Valid @RequestBody final UpdateContentPointsRequest request) {
        organizations.requireContent(teacher, contentId);
        return ResponseEntity.ok(pointsEditor.updatePoints(teacher.id(), contentId, request));
    }

    /**
     * Edita el cuestionario vigente de un desafio: preguntas, orden, puntajes y configuracion.
     *
     * @param teacher   quien llama, armado por el filtro de identidad
     * @param contentId el contenido vigente que se edita
     * @param request   el cuestionario completo, igual que al componer, y las preguntas guardadas que cambiaron
     * @return 200 con el contenido nuevo (cambia el id: la edicion recompone)
     */
    @Operation(
            summary = "Editar el cuestionario de un desafio",
            description = "Reemplaza las preguntas, el orden, los puntajes y la configuracion del cuestionario vigente: "
                    + "'content' lleva el mismo cuerpo que al componer, con las mismas reglas, y 'question_edits' los "
                    + "cambios de las preguntas ya guardadas (sus copias), con las reglas de editar una pregunta del "
                    + "banco. Todo se aplica junto: un rechazo no cambia nada. Crea una version nueva (otro "
                    + "content_id) que reciben los intentos que se abran despues; los intentos abiertos y las "
                    + "entregas siguen con la suya. El contenido anterior se da de baja solo si no tenia intentos.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "El contenido nuevo",
                    content = @Content(schema = @Schema(implementation = ComposedContentResponse.class))),
            @ApiResponse(responseCode = BAD_REQUEST, description = "El challenge_id no es el del contenido, o una "
                    + "pregunta de question_edits no es del cuestionario o ya no esta en items",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = FORBIDDEN, description = "Quien llama no es el profesor dueno del contenido",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "404", description = "El contenido no existe",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "409",
                    description = "El contenido ya no es el vigente del desafio porque otra edicion lo reemplazo",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "422", description = "Las mismas validaciones que al componer y que al "
                    + "editar una pregunta del banco",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class))),
            @ApiResponse(responseCode = "428", description = "Una pregunta editada cambia la correccion y falta "
                    + "recalculation_confirmed, como al editarla en el banco (CI-66)",
                    content = @Content(schema = @Schema(implementation = ErrorApi.class)))
    })
    @PutMapping("/{contentId}")
    @PreAuthorize(Permissions.PERSON)
    @RequirePermission(value = Permissions.CONTENT_WRITE, legacyRoles = {Permissions.PROFESSOR, Permissions.GESTOR})
    public ResponseEntity<ComposedContentResponse> edit(
            @AuthenticationPrincipal final GatewayPrincipal teacher,
            @Parameter(description = "El contenido vigente") @PathVariable final UUID contentId,
            @Valid @RequestBody final EditContentRequest request) {
        organizations.requireContent(teacher, contentId);
        return ResponseEntity.ok(contentEditor.edit(teacher.organizationId(), teacher.id(), contentId, request));
    }
}
