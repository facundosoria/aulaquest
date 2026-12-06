package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.http.HttpStatus;
import jakarta.validation.Valid;
import ar.edu.utn.frc.tup.p4.services.ChestPurchaseService;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.order.ChestPurchaseRequestDto;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.MarketServiceScopes;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.chests.ChestStudentViewDto;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.ChestStudentQueryService;
import ar.edu.utn.frc.tup.p4.services.impl.ChestStudentAccessGate;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Chest endpoints of the student's catalog (US-12003 T03, DEC-032, DEC-035):
 * the published chests of the course with their prizes, the probabilities
 * when the professor shows them, and the purchases left in the period. The
 * controller authorizes every call with {@link ChestStudentAccessGate} before
 * the service opens its transaction: ADMIN and MS skip the enrollment, and
 * anyone else must be a student of the course.
 *
 * <p>The mappings declare no {@code produces}: with it, a request whose
 * {@code Accept} is not JSON skipped the literal {@code /catalog/chests} and
 * fell into the store's {@code /catalog/{itemId}}, answering 400 on
 * {@code itemId}. Without it the route always wins and an unsupported
 * {@code Accept} answers 406, as the store does.</p>
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/catalog/chests")
@RequiredArgsConstructor
@Tag(name = "Student Chests", description = "Cofres publicados del curso para el alumno (US-12003)")
public class CourseChestStudentController {

    /** JSON media type, reused across response documentation. */
    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    /** RFC 9457 problem+json media type, reused across error documentation. */
    private static final String PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON_VALUE;

    /** HTTP 200 OK response code. */
    private static final String OK_CODE = "200";

    /** HTTP status code for an accepted purchase. */
    private static final String ACCEPTED_CODE = "202";

    /** HTTP status code for a conflict. */
    private static final String CONFLICT_CODE = "409";

    /** HTTP status code for a business rule rejection. */
    private static final String UNPROCESSABLE_CODE = "422";

    /** HTTP 400 Bad Request response code. */
    private static final String BAD_REQUEST_CODE = "400";

    /** HTTP 401 Unauthorized response code. */
    private static final String UNAUTHORIZED_CODE = "401";

    /** HTTP 403 Forbidden response code. */
    private static final String FORBIDDEN_CODE = "403";

    /** HTTP 404 Not Found response code. */
    private static final String NOT_FOUND_CODE = "404";

    /** HTTP 503 Service Unavailable response code. */
    private static final String UNAVAILABLE_CODE = "503";

    /** Description of the courseId path variable. */
    private static final String COURSE_ID_DESCRIPTION = "Identificador del curso-cohorte";

    /** Example of the courseId path variable. */
    private static final String COURSE_ID_EXAMPLE = "COURSE_PROG4_2026";

    /** Description of the X-User-Id header. */
    private static final String USER_ID_DESCRIPTION = "ID del usuario inyectado por el API Gateway; "
            + "el cupo se calcula para este id";

    /** Example of the X-User-Id header. */
    private static final String USER_ID_EXAMPLE = "501";

    /** Name of the market disabled example. */
    private static final String MARKET_DISABLED_EXAMPLE = "Mercado deshabilitado";

    /** Shared part of both descriptions: what the student sees and who gets in. */
    private static final String VIEW_NOTES = " Cada premio trae su rareza y la configuración copiada; "
            + "probability (porcentaje con dos decimales, suma 100) solo viaja si el docente muestra las "
            + "probabilidades, y los premios que nunca pueden salir no aparecen. purchase_limit informa el "
            + "límite y lo que le queda en el período al X-User-Id. ADMIN y MS no necesitan matrícula; "
            + "STUDENT y GESTOR tienen que ser alumnos del curso.";

    /** Description of the 400 of the listing. */
    private static final String LIST_BAD_REQUEST_DESCRIPTION = "Falta la cabecera X-User-Id (missing-header)";

    /** Description of the 401 response. */
    private static final String UNAUTHORIZED_DESCRIPTION = "La petición no trae identidad validada por el Gateway";

    /** Description of the 403 response. */
    private static final String FORBIDDEN_DESCRIPTION = "El usuario no es alumno del curso o viene sin X-User-Id "
            + "(student-not-enrolled), o el mercado del curso no está habilitado (COURSE_MARKET_DISABLED)";

    /** Description of the 503 response. */
    private static final String UNAVAILABLE_DESCRIPTION =
            "El servicio de cursos no está disponible (course-service-unavailable)";

    /** Reading of the published chests. */
    private final ChestStudentQueryService queryService;

    /** Authorization against Cursos, outside the service transaction. */
    private final ChestStudentAccessGate accessGate;

    /** Chest purchase (US-12004 T04). */
    private final ChestPurchaseService purchaseService;

    /**
     * Lists the published chests of the course for the student.
     *
     * @param courseId course of the chests
     * @param userId user from the Gateway, whose quota is reported
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal
     * @return the chests, each one shaped as the detail
     */
    @Operation(summary = "Listar los cofres publicados del curso",
            description = "Cofres publicados y no descartados del curso que se pueden sortear, ordenados por id; "
                    + "cada uno trae lo mismo que el detalle." + VIEW_NOTES)
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Cofres del curso; lista vacía si no hay",
                    content = @Content(mediaType = JSON,
                            array = @ArraySchema(schema = @Schema(implementation = ChestStudentViewDto.class)))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = LIST_BAD_REQUEST_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)})),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.STORE_READ, legacyRoles = {"STUDENT", "ADMIN", "GESTOR"},
            serviceScopes = MarketServiceScopes.CATALOG_READ)
    @PreAuthorize(ServiceCallerGuard.PRE_AUTHORIZE)
    @GetMapping
    public ResponseEntity<List<ChestStudentViewDto>> listChests(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = USER_ID_DESCRIPTION, required = true, example = USER_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication) {
        accessGate.require(courseId, userId, rolesOf(authentication));
        return ResponseEntity.ok(queryService.list(organizationId, courseId, userId));
    }

    /**
     * Reads one published chest of the course for the student.
     *
     * @param courseId course of the chest
     * @param chestId chest to read
     * @param userId user from the Gateway, whose quota is reported
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal
     * @return the chest with its prizes
     */
    @Operation(summary = "Ver un cofre publicado del curso",
            description = "Devuelve el cofre si está publicado, no fue descartado y se puede sortear." + VIEW_NOTES
                    + " El acceso se revisa antes de buscar el cofre: sin acceso la respuesta es 403 con "
                    + "cualquier id.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Cofre del curso",
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = ChestStudentViewDto.class))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = "Falta la cabecera X-User-Id "
                    + "(missing-header) o chestId no es un número (invalid-path-parameter)",
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)})),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = "El cofre no existe, es de otro curso, "
                    + "fue descartado, no está publicado o no se puede sortear (chest-not-found)",
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CHEST_NOT_FOUND_404,
                                    ref = OpenApiExamples.CHEST_NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.STORE_READ, legacyRoles = {"STUDENT", "ADMIN", "GESTOR"},
            serviceScopes = MarketServiceScopes.CATALOG_READ)
    @PreAuthorize(ServiceCallerGuard.PRE_AUTHORIZE)
    @GetMapping("/{chestId}")
    public ResponseEntity<ChestStudentViewDto> getChest(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = "Identificador del cofre", required = true, example = "1")
            @PathVariable Long chestId,
            @Parameter(description = USER_ID_DESCRIPTION, required = true, example = USER_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication) {
        accessGate.require(courseId, userId, rolesOf(authentication));
        return ResponseEntity.ok(queryService.detail(organizationId, courseId, chestId, userId));
    }

    /**
     * Buys a published chest of the course (US-12004 T04 / Task #12019).
     *
     * @param courseId course of the chest
     * @param chestId chest to buy
     * @param request idempotency key of the purchase
     * @param userId the buyer, from the Gateway
     * @param organizationId organization of the buyer, from the Gateway
     * @return the accepted order, without its prize
     */
    @Operation(summary = "Comprar un cofre del curso",
            description = "Valida que el alumno pertenezca al curso, bloquea el cofre, controla el límite por alumno "
                    + "y período, sortea el premio y guarda la orden con el resultado. Después pide el hold por el "
                    + "precio del cofre. Con la misma idempotency_key devuelve la misma orden sin volver a sortear. "
                    + "La respuesta no trae el premio: se ve en el SSE GET /orders/stream/{orderId} y en "
                    + "GET /orders/{orderId} recién cuando la orden está CONFIRMED.")
    @ApiResponses({
            @ApiResponse(responseCode = ACCEPTED_CODE, description = "Orden de cofre aceptada (order_kind CHEST)",
                    content = @Content(mediaType = JSON,
                            schema = @Schema(implementation = PurchaseOrderResponseDto.class))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = "Falta idempotency_key o la cabecera "
                    + "X-User-Id, o chestId no es un número",
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = MARKET_DISABLED_EXAMPLE,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)})),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = "El cofre no existe, es de otro curso, "
                    + "fue descartado, no está publicado o no tiene nada que sortear (chest-not-found)",
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CHEST_NOT_FOUND_404,
                                    ref = OpenApiExamples.CHEST_NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = CONFLICT_CODE, description = "La idempotency_key ya se usó para otra "
                    + "compra (idempotency-key-conflict) o el cofre tiene un boost por tiempo entre sus premios "
                    + "y todavía no está disponible (ttl-boost-unavailable)",
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409,
                                    ref = OpenApiExamples.CONFLICT_409_REF))),
            @ApiResponse(responseCode = UNPROCESSABLE_CODE, description = "El alumno ya compró el máximo de este "
                    + "cofre en el período (MARKET_CHEST_LIMIT_REACHED); no se crea la orden ni el hold",
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNPROCESSABLE_ENTITY_422,
                                    ref = OpenApiExamples.UNPROCESSABLE_ENTITY_422_REF))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = PROBLEM_JSON, schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.ORDER_PURCHASE, legacyRoles = {"STUDENT", "ADMIN", "GESTOR"},
            serviceScopes = MarketServiceScopes.CATALOG_READ)
    @PreAuthorize(ServiceCallerGuard.PRE_AUTHORIZE)
    @PostMapping(value = "/{chestId}/orders", produces = JSON)
    public ResponseEntity<PurchaseOrderResponseDto> createOrder(
            @Parameter(description = COURSE_ID_DESCRIPTION, required = true, example = COURSE_ID_EXAMPLE)
            @PathVariable String courseId,
            @Parameter(description = "Identificador del cofre", required = true, example = "1")
            @PathVariable Long chestId,
            @Valid @RequestBody ChestPurchaseRequestDto request,
            @Parameter(description = USER_ID_DESCRIPTION, required = true, example = USER_ID_EXAMPLE)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(purchaseService.createOrder(organizationId, courseId, userId, chestId, request));
    }

    /**
     * Reads the roles of the gateway principal.
     *
     * @param authentication gateway principal, {@code null} when absent
     * @return its roles, empty when there is no principal
     */
    private static Set<UserRole> rolesOf(Authentication authentication) {
        return authentication == null ? Set.of() : UserRole.fromAuthorities(authentication.getAuthorities());
    }
}
