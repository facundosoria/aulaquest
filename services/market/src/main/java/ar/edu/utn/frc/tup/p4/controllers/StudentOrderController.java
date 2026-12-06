package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderSummaryDto;
import ar.edu.utn.frc.tup.p4.services.OrderCancellationService;
import ar.edu.utn.frc.tup.p4.services.StudentOrderQueryService;
import ar.edu.utn.frc.tup.p4.services.impl.StudentOrderAccessGate;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Controller providing the student's own purchase history: the paginated
 * listing scoped to one course, and the detail of a single order (US-140).
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/orders")
@RequiredArgsConstructor
@Tag(name = "Student Orders", description = "Endpoints for students to consult their own purchases")
public class StudentOrderController {

    /**
     * Swagger description of the gateway identity header.
     */
    private static final String USER_ID_DESCRIPTION = "ID del usuario inyectado por el API Gateway";

    /**
     * Swagger description of the 400 response for a missing {@code X-User-Id}.
     */
    private static final String MISSING_USER_ID_DESCRIPTION = "Falta la cabecera X-User-Id inyectada por el Gateway";

    /**
     * Swagger description of the 401 response for a request without gateway identity.
     */
    private static final String NOT_AUTHENTICATED_DESCRIPTION = "La petición no trae identidad validada por el Gateway";

    /**
     * Swagger description of the 403 response of the course checks.
     */
    private static final String FORBIDDEN_DESCRIPTION = "El alumno no está matriculado en el curso o el Mercado del "
            + "curso no está habilitado (COURSE_MARKET_DISABLED: cohorte DRAFT, ARCHIVED, desactivada o inexistente)";

    /**
     * Swagger description of the 503 response when Cursos gives no decision.
     */
    private static final String SERVICE_UNAVAILABLE_DESCRIPTION =
            "El servicio de cursos no está disponible (type course-service-unavailable)";

    /**
     * Largest page the listing will serve; a larger request is clamped to it.
     */
    private static final int MAX_PAGE_SIZE = 100;

    /**
     * Entity property the listing is always ordered by.
     */
    private static final String SORT_PROPERTY = "createdAt";

    /**
     * Service resolving the student's purchase history.
     */
    private final StudentOrderQueryService studentOrderQueryService;

    /**
     * Service cancelling in-progress purchases.
     */
    private final OrderCancellationService orderCancellationService;

    /**
     * Gate requiring an enabled course market and a student of the course.
     */
    private final StudentOrderAccessGate accessGate;

    /**
     * Lists the authenticated student's purchases in one course, newest first.
     *
     * @param courseId course cohort whose purchases are requested
     * @param orderRefs optional canonical order reference UUIDs, repeatable (#437)
     * @param page zero-based page index
     * @param size page size, clamped to {@link #MAX_PAGE_SIZE}
     * @param userId requesting student ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @return one page of purchase-history entries
     */
    @Operation(
            summary = "Consultar mis compras del curso",
            description = "Devuelve el historial paginado de compras del alumno autenticado en un curso, "
                    + "de la más reciente a la más antigua (US-140). Permite filtrar opcionalmente por order_ref, "
                    + "repetible (order_ref=a&order_ref=b) o separado por comas en un solo order_ref (no ambas "
                    + "formas a la vez), hasta 100 valores distintos: "
                    + "devuelve solo esas órdenes del alumno en el curso; las que no existen o no son suyas no "
                    + "aparecen. "
                    + "Exige que el Mercado del curso esté habilitado y que el usuario sea alumno del curso."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Historial recuperado con éxito",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = PageResponseDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "Falta el parámetro obligatorio courseId o la cabecera X-User-Id, un order_ref no es "
                            + "un UUID o se piden más de 100 order_ref distintos",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401, ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = OpenApiExamples.COURSE_MARKET_DISABLED_403,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = "503",
                    description = SERVICE_UNAVAILABLE_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)
                    )
            )
    })
    @RequirePermission(value = MarketPermissions.ORDER_READ, legacyRoles = {"STUDENT"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping
    public ResponseEntity<PageResponseDto<OrderSummaryDto>> getMyOrders(
            @Parameter(description = "Identificador del curso-cohorte", required = true, example = "COURSE_PROG4_2026")
            @RequestParam String courseId,
            @Parameter(description = "Filtro opcional por referencia canónica UUID de la orden; repetible o "
                    + "separado por comas en un solo order_ref (no ambas formas a la vez), hasta 100 valores "
                    + "distintos",
                    example = "598b00cf-d186-422b-b1c6-3cee1e1a41c2")
            @RequestParam(value = "order_ref", required = false) List<UUID> orderRefs,
            @Parameter(description = "Índice de página, base cero", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Cantidad de compras por página", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = USER_ID_DESCRIPTION, required = true)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId) {

        accessGate.require(courseId, userId);
        Pageable pageable = PageRequest.of(page, Math.min(size, MAX_PAGE_SIZE),
                Sort.by(Sort.Direction.DESC, SORT_PROPERTY));

        Page<OrderSummaryDto> orders = orderRefs != null && !orderRefs.isEmpty()
                ? studentOrderQueryService.getStudentOrders(organizationId, userId, courseId, orderRefs, pageable)
                : studentOrderQueryService.getStudentOrders(organizationId, userId, courseId, pageable);
        return ResponseEntity.ok(PageResponseDto.from(orders));
    }

    /**
     * Retrieves the detail of one purchase owned by the authenticated student.
     *
     * @param orderId identifier of the requested order
     *                (numeric ID or canonical UUID string)
     * @param userId requesting student ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @return the purchase detail
     */
    @Operation(
            summary = "Consultar el detalle de una compra propia",
            description = "Devuelve el detalle de una compra del alumno autenticado por ID numérico o UUID order_ref. "
                    + "Una orden inexistente, ajena o dada de baja responde 404 de forma indistinguible (US-140, RF-USR-07). "
                    + "Exige que el Mercado del curso de la orden esté habilitado y que el usuario siga siendo "
                    + "alumno de ese curso."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Compra recuperada con éxito",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = OrderDetailDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "La compra no existe, no pertenece al alumno o fue dada de baja",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404, ref = OpenApiExamples.NOT_FOUND_404_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = MISSING_USER_ID_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401, ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = OpenApiExamples.COURSE_MARKET_DISABLED_403,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = "503",
                    description = SERVICE_UNAVAILABLE_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)
                    )
            )
    })
    @RequirePermission(value = MarketPermissions.ORDER_READ, legacyRoles = {"STUDENT"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping("/{orderId}")
    public ResponseEntity<OrderDetailDto> getMyOrderDetail(
            @Parameter(description = "Identificador de la compra (ID numérico o UUID canonical order_ref)",
                    required = true, example = "42")
            @PathVariable String orderId,
            @Parameter(description = USER_ID_DESCRIPTION, required = true)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId) {

        return ResponseEntity.ok(studentOrderQueryService.getStudentOrderDetail(organizationId, orderId, userId));
    }

    /**
     * Cancels an in-progress purchase owned by the authenticated student.
     *
     * @param orderId identifier of the order to cancel
     * @param userId requesting student ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @return the cancelled purchase detail
     */
    @Operation(
            summary = "Cancelar una compra en curso",
            description = "Cancela una compra en curso del alumno autenticado. Si la orden ya avanzó "
                    + "más allá de la ventana de cancelación (ITEM_PROVISIONED o terminal), responde "
                    + "409 ORDER_NOT_CANCELLABLE. Una orden inexistente, ajena o dada de baja responde "
                    + "404 de forma indistinguible (US-9733). Exige que el Mercado del curso de la orden esté "
                    + "habilitado y que el usuario siga siendo alumno de ese curso."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Compra cancelada con éxito",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = OrderDetailDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = MISSING_USER_ID_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "401",
                    description = NOT_AUTHENTICATED_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "La compra no existe, no pertenece al alumno o fue dada de baja",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "409",
                    description = "La orden no se puede cancelar porque ya avanzó más allá de la ventana de cancelación",
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.ORDER_NOT_CANCELLABLE_409,
                                    ref = OpenApiExamples.ORDER_NOT_CANCELLABLE_409_REF)
                    )
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = FORBIDDEN_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = OpenApiExamples.COURSE_MARKET_DISABLED_403,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            }
                    )
            ),
            @ApiResponse(
                    responseCode = "503",
                    description = SERVICE_UNAVAILABLE_DESCRIPTION,
                    content = @Content(
                            mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)
                    )
            )
    })
    @RequirePermission(value = MarketPermissions.ORDER_CANCEL, legacyRoles = {"STUDENT"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PostMapping("/{orderId}/cancel")
    public ResponseEntity<OrderDetailDto> cancelMyOrder(
            @Parameter(description = "Identificador de la compra a cancelar", required = true, example = "42")
            @PathVariable Long orderId,
            @Parameter(description = USER_ID_DESCRIPTION, required = true)
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId) {

        return ResponseEntity.ok(orderCancellationService.cancelOrder(organizationId, orderId, userId));
    }
}
