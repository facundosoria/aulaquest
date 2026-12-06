package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidWithdrawalResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.services.AuctionBidService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Student endpoint that registers a pending auction-bid attempt. */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/auctions")
@RequiredArgsConstructor
@Tag(name = "Auctions")
public class AuctionBidController {

    /** 202 body of a registered pending attempt, also answered on an idempotent replay. */
    private static final String ACCEPTED_RESPONSE_EXAMPLE = """
            {
              "attempt_id": 17,
              "auction_id": "b79e6bd3-4217-4a6c-bae9-739ce8db1831",
              "status": "PENDING",
              "requested_total_amount": 125.00,
              "sealed_phase": false,
              "created_at": "2026-10-21T12:00:00"
            }""";

    /** 200 body of a withdrawal, also answered on an idempotent replay. */
    private static final String WITHDRAWN_RESPONSE_EXAMPLE = """
            {
              "bid_id": 9,
              "auction_id": "b79e6bd3-4217-4a6c-bae9-739ce8db1831",
              "status": "WITHDRAWN",
              "amount": 125.00,
              "refund_pending": true,
              "withdrawn_at": "2026-10-21T12:00:00"
            }""";

    /** Application service that owns eligibility, admission and persistence. */
    private final AuctionBidService auctionBidService;

    /**
     * Registers an admitted bid request without starting its Accounting hold.
     * @param courseId course containing the auction
     * @param auctionId auction receiving the bid
     * @param request total and idempotency key
     * @param userId student identity injected by the gateway
     * @param organizationId organization of the caller, from the gateway
     * @return the stable pending attempt
     */
    @Operation(summary = "Registrar una oferta pendiente",
            description = "Valida la elegibilidad y las reglas de la subasta, y registra un intento PENDING. "
                    + "No crea ni modifica la puja confirmada y no solicita el hold a Accounting. "
                    + "Si el alumno retiró su oferta y la subasta permite volver a ofertar "
                    + "(allow_rebid_after_withdrawal), la nueva oferta es una entrada nueva, con su propia fila y su "
                    + "propio hold, y su mínimo es la base como en una primera oferta; mientras la liberación del "
                    + "retiro está pendiente responde 409 MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS. En una subasta que "
                    + "no lo permite, el retiro deja al alumno excluido (403 MARKET_AUCTION_BID_STUDENT_EXCLUDED).")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Intento de oferta pendiente registrado",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionBidResponseDto.class),
                            examples = @ExampleObject(value = ACCEPTED_RESPONSE_EXAMPLE))),
            @ApiResponse(responseCode = "400", description = "Cuerpo o monto inválido",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = "403", description = "Rol, matrícula, mercado o exclusión denegados",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class), examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                            ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = OpenApiExamples.COURSE_MARKET_DISABLED_403,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_BID_EXCLUDED_403,
                                            ref = OpenApiExamples.AUCTION_BID_EXCLUDED_403_REF)
                            })),
            @ApiResponse(responseCode = "404", description = "Subasta inexistente en el curso o de otra organización (mismo 404)",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = "409", description = "Regla de la subasta o idempotencia en conflicto",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.AUCTION_BID_PENDING_409,
                                            ref = OpenApiExamples.AUCTION_BID_PENDING_409_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_BID_IDEMPOTENCY_CONFLICT_409,
                                            ref = OpenApiExamples.AUCTION_BID_IDEMPOTENCY_CONFLICT_409_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_BID_BELOW_BASE_409,
                                            ref = OpenApiExamples.AUCTION_BID_BELOW_BASE_409_REF)
                            })),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.AUCTION_BID, legacyRoles = {"STUDENT"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PostMapping(value = "/{auctionId}/bids", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AuctionBidResponseDto> register(
            @PathVariable String courseId,
            @PathVariable UUID auctionId,
            @Valid @RequestBody AuctionBidRequestDto request,
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(auctionBidService.register(organizationId, courseId, auctionId, userId, request));
    }

    /**
     * Withdraws the student's confirmed bid from a blind auction.
     * @param courseId course containing the auction
     * @param auctionId auction the bid belongs to
     * @param userId student identity injected by the gateway
     * @param organizationId organization of the caller, from the gateway
     * @return the withdrawn bid and whether its refund is still pending
     */
    @Operation(summary = "Retirar una oferta confirmada",
            description = "Retira la oferta confirmada del alumno en una subasta a ciegas y en curso: "
                    + "lo excluye de volver a ofertar, salvo que la subasta lo permita "
                    + "(allow_rebid_after_withdrawal), y solicita la liberación del hold. "
                    + "Retira la oferta vigente del alumno; si ya no tiene una, repetir el retiro responde el último "
                    + "retiro sin otra exclusión ni otra liberación.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Oferta retirada",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionBidWithdrawalResponseDto.class),
                            examples = @ExampleObject(value = WITHDRAWN_RESPONSE_EXAMPLE))),
            @ApiResponse(responseCode = "403", description = "Rol, matrícula o mercado denegados",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class), examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                            ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = OpenApiExamples.COURSE_MARKET_DISABLED_403,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            })),
            @ApiResponse(responseCode = "404", description = "Subasta inexistente en el curso o de otra organización (mismo 404)",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = "409", description = "Retiro no admitido por el modo, el cobro a las ofertas perdedoras, "
                    + "la ventana o el estado",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.AUCTION_BID_WITHDRAWAL_MODE_409,
                                            ref = OpenApiExamples.AUCTION_BID_WITHDRAWAL_MODE_409_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_BID_WITHDRAWAL_LOSING_BIDS_PAY_409,
                                            ref = OpenApiExamples.AUCTION_BID_WITHDRAWAL_LOSING_BIDS_PAY_409_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_BID_WITHDRAWAL_CLOSED_409,
                                            ref = OpenApiExamples.AUCTION_BID_WITHDRAWAL_CLOSED_409_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_BID_NOT_WITHDRAWABLE_409,
                                            ref = OpenApiExamples.AUCTION_BID_NOT_WITHDRAWABLE_409_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_BID_PENDING_409,
                                            ref = OpenApiExamples.AUCTION_BID_PENDING_409_REF)
                            })),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.AUCTION_BID, legacyRoles = {"STUDENT"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @DeleteMapping(value = "/{auctionId}/bids", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AuctionBidWithdrawalResponseDto> withdraw(
            @PathVariable String courseId,
            @PathVariable UUID auctionId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId) {
        return ResponseEntity.ok(auctionBidService.withdraw(organizationId, courseId, auctionId, userId));
    }
}
