package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.MarketServiceScopes;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.order.OrderStatusEventDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.order.PurchaseOrderResponseDto;
import ar.edu.utn.frc.tup.p4.services.PurchaseOrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Set;
import java.util.UUID;

/**
 * Controller handling purchase order creation and its SSE progress stream.
 * Stays thin: validates, delegates to {@link PurchaseOrderService}, and maps
 * (AD2). One controller keeps both endpoints together even though the
 * stream path is not nested under {@code courses/{courseId}}.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}")
@RequiredArgsConstructor
@Tag(name = "Market Orders", description = "Endpoints for initiating and managing marketplace purchase orders")
public class PurchaseOrderController {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(PurchaseOrderController.class);

    /**
     * SSE event name carrying the order's current state (AD10).
     */
    private static final String ORDER_STATUS_EVENT_NAME = "order-status";

    /**
     * Reconnection delay (ms) for the SSE stream.
     * Prevents the browser's default 3s EventSource delay.
     */
    static final long SSE_RECONNECT_TIME_MS = 200L;

    /**
     * RFC 9457 problem+json media type, for OpenAPI error response documentation.
     */
    private static final String PROBLEM_JSON = "application/problem+json";

    /**
     * Authorities exempt from the stream's ownership check (item 1 / FD1):
     * these roles may read any order, not only their own.
     */
    private static final Set<String> PRIVILEGED_READ_AUTHORITIES = Set.of("ROLE_ADMIN", "ROLE_GESTOR", "ROLE_MS");

    /**
     * Service orchestrating order creation and the owned-order read.
     */
    private final PurchaseOrderService purchaseOrderService;

    /**
     * Initiates a purchase order for a catalog item within a course.
     *
     * <p>Validates that the requesting student is actively enrolled in the course
     * (US-1036), resolves and gates the catalog offer (course scope, active,
     * stock, publication expiry), snapshots the price, and persists the order
     * at {@code CREATED}.</p>
     *
     * @param courseId course cohort identifier
     * @param request purchase request payload
     * @param userId requesting student ID injected by the API Gateway
     * @param organizationId organization of the caller, from the gateway
     * @return response with 202 Accepted and the persisted order details
     */
    @Operation(
            summary = "Iniciar orden de compra en el mercado",
            description = "Valida que el alumno pertenezca al curso (US-1036), resuelve y valida la oferta del "
                    + "catálogo, y persiste la orden en estado CREATED. En ofertas de vidas, antes de crear el hold "
                    + "verifica contra Accounting que la compra no supere el tope de vidas (PAR-12, US-6268)."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "202",
                    description = "Orden aceptada e iniciada para procesamiento",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = PurchaseOrderResponseDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "La solicitud contiene campos inválidos (p. ej. offerId u idempotencyKey ausentes)",
                    content = @Content(
                            mediaType = PROBLEM_JSON,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF))
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "El alumno no está matriculado en el curso o se dio de baja "
                            + "(student-not-enrolled; sus compras anteriores no cambian) "
                            + "o el Mercado del curso no está habilitado "
                            + "(COURSE_MARKET_DISABLED: cohorte DRAFT, ARCHIVED, desactivada o inexistente)",
                    content = @Content(
                            mediaType = PROBLEM_JSON,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403, ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = "Alumno no matriculado o dado de baja",
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = "Mercado deshabilitado",
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            })
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "La oferta no existe, fue eliminada, o pertenece a otro curso",
                    content = @Content(
                            mediaType = PROBLEM_JSON,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404, ref = OpenApiExamples.NOT_FOUND_404_REF))
            ),
            @ApiResponse(
                    responseCode = "409",
                    description = "La oferta no está publicada, caducó, no tiene stock disponible, o la "
                            + "idempotencyKey ya fue usada para una compra distinta",
                    content = @Content(
                            mediaType = PROBLEM_JSON,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409, ref = OpenApiExamples.CONFLICT_409_REF))
            ),
            @ApiResponse(
                    responseCode = "422",
                    description = "Compra de vidas rechazada: supera el tope de vidas (error LIFE_CAP_REACHED); "
                            + "no se crea la orden ni el hold y no se cobra nada",
                    content = @Content(
                            mediaType = PROBLEM_JSON,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(

                                    name = OpenApiExamples.UNPROCESSABLE_ENTITY_422,

                                    ref = OpenApiExamples.UNPROCESSABLE_ENTITY_422_REF))
            ),
            @ApiResponse(
                    responseCode = "503",
                    description = "El servicio de cursos, o Accounting al verificar las vidas, no está disponible "
                            + "o excedió el tiempo límite de respuesta",
                    content = @Content(
                            mediaType = PROBLEM_JSON,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(

                                    name = OpenApiExamples.SERVICE_UNAVAILABLE_503,

                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF))
            )
    })
    @RequirePermission(value = MarketPermissions.ORDER_PURCHASE, legacyRoles = {"STUDENT", "ADMIN", "GESTOR"},
            serviceScopes = MarketServiceScopes.CATALOG_READ)
    @PreAuthorize(ServiceCallerGuard.PRE_AUTHORIZE)
    @PostMapping(value = "/courses/{courseId}/orders", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PurchaseOrderResponseDto> createOrder(
            @Parameter(description = "Identificador del curso-cohorte", required = true, example = "COURSE_PROG4_2026")
            @PathVariable String courseId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(
                            examples = @ExampleObject(
                                    name = "Ejemplo de Compra",
                                    value = "{\n"
                                            + "  \"offer_id\": 1,\n"
                                            + "  \"idempotency_key\": \"a1b2c3d4-e5f6-7890\"\n"
                                            + "}"
                            )
                    )
            )
            @Valid @RequestBody PurchaseOrderRequestDto request,
            @Parameter(description = "ID del usuario inyectado por el API Gateway", example = "usr-student-002")
            @RequestHeader(value = IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId) {

        PurchaseOrderResponseDto response = purchaseOrderService.createOrder(organizationId, courseId, userId, request);

        return ResponseEntity.status(HttpStatus.ACCEPTED).body(response);
    }

    /**
     * Streams the current state of a persisted order.
     *
     * <p>Resolves and authorizes the order <strong>before</strong> creating the
     * {@link SseEmitter} (AD8), so every failure is a normal RFC 9457 response.
     * On success, emits exactly one {@code order-status} event carrying the
     * order's current state and completes immediately (P7/N2). Since US-138 T03
     * Slice 2 (HD8), the frame also carries {@code reason} and {@code message}
     * when the status is {@code REJECTED_INSUFFICIENT_FUNDS}, or only
     * {@code message} when it is {@code EXPIRED}; no other status carries them.</p>
     *
     * <p>Identity and roles come only from the {@link Authentication} built by
     * {@code GatewayIdentityFilter}, never from a raw {@code X-User-Id} header
     * (item 1 / FD1). ADMIN, GESTOR and MS may stream any order of the caller's
     * organization; everyone else must own it.</p>
     *
     * @param orderId persisted order identifier
     * @param organizationId organization of the caller, from the gateway
     * @param authentication the caller's identity and roles, from the gateway
     * @return an {@link SseEmitter} that emits one event and completes
     */
    @Operation(
            summary = "Seguir el progreso de una orden de compra en tiempo real",
            description = "Emite el estado actual de la orden y completa el stream de inmediato. ADMIN, GESTOR y MS "
                    + "pueden seguir cualquier orden; STUDENT solo la propia, y solo si el Mercado del curso de la orden "
                    + "está habilitado y sigue siendo alumno de ese curso. Si la orden fue rechazada por saldo "
                    + "insuficiente, el frame incluye 'reason' y 'message'; si expiró la reserva de monedas, incluye "
                    + "solo 'message'; para cualquier otro estado, ninguno de los dos campos está presente."
    )
    @ApiResponses(value = {
            @ApiResponse(
                    responseCode = "200",
                    description = "Un único evento 'order-status' con el estado actual de la orden (y, según el "
                            + "estado, 'reason'/'message'), seguido del cierre del stream",
                    content = @Content(
                            mediaType = "text/event-stream",
                            schema = @Schema(implementation = OrderStatusEventDto.class)
                    )
            ),
            @ApiResponse(
                    responseCode = "400",
                    description = "El orderId no es un valor numérico válido",
                    content = @Content(
                            mediaType = PROBLEM_JSON,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400, ref = OpenApiExamples.BAD_REQUEST_400_REF))
            ),
            @ApiResponse(
                    responseCode = "403",
                    description = "La orden pertenece a otro alumno y el solicitante no tiene un rol privilegiado, o el "
                            + "alumno dueño ya no está matriculado en el curso o el Mercado del curso no está habilitado",
                    content = @Content(
                            mediaType = PROBLEM_JSON,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403, ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = OpenApiExamples.COURSE_MARKET_DISABLED_403,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            })
            ),
            @ApiResponse(
                    responseCode = "404",
                    description = "No existe una orden con el orderId indicado",
                    content = @Content(
                            mediaType = PROBLEM_JSON,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404, ref = OpenApiExamples.NOT_FOUND_404_REF))
            ),
            @ApiResponse(
                    responseCode = "503",
                    description = "El servicio de cursos no está disponible al validar al alumno dueño de la orden",
                    content = @Content(
                            mediaType = PROBLEM_JSON,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF))
            )
    })
    @RequirePermission(value = MarketPermissions.ORDER_STREAM, legacyRoles = {"STUDENT", "ADMIN", "GESTOR"},
            serviceScopes = MarketServiceScopes.CATALOG_READ)
    @PreAuthorize(ServiceCallerGuard.PRE_AUTHORIZE)
    @GetMapping("/orders/stream/{orderId}")
    public SseEmitter streamOrder(
            @Parameter(description = "Identificador numérico de la orden persistida", required = true, example = "42")
            @PathVariable Long orderId,
            @CallerOrganization UUID organizationId,
            Authentication authentication) {

        boolean privileged = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(PRIVILEGED_READ_AUTHORITIES::contains);

        OrderStatusEventDto order = privileged
                ? purchaseOrderService.findOrder(organizationId, orderId)
                : purchaseOrderService.findOwnedOrder(organizationId, orderId, authentication.getName());

        SseEmitter emitter = new SseEmitter();
        try {
            emitter.send(SseEmitter.event()
                    .name(ORDER_STATUS_EVENT_NAME)
                    .reconnectTime(SSE_RECONNECT_TIME_MS)
                    .data(order));
            emitter.complete();
        } catch (IOException ex) {
            LOGGER.warn("Failed to send SSE order-status event for orderId={}: {}", orderId, ex.getMessage());
            emitter.completeWithError(ex);
        }
        return emitter;
    }
}
