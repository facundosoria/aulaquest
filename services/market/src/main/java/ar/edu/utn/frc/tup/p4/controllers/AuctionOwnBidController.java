package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionOwnBidResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.services.AuctionOwnBidService;
import io.swagger.v3.oas.annotations.Operation;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Student endpoint that returns the student's own bid in an auction. */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/auctions")
@RequiredArgsConstructor
@Tag(name = "Auctions")
public class AuctionOwnBidController {

    /** 200 body of the student's own bid. */
    private static final String OWN_BID_RESPONSE_EXAMPLE = """
            {
              "bid_id": 9,
              "auction_id": "b79e6bd3-4217-4a6c-bae9-739ce8db1831",
              "status": "ACTIVE",
              "amount": 125.00,
              "hold_id": "hld-abc123",
              "hold_expires_at": "2026-10-25T12:00:00",
              "created_at": "2026-10-21T12:00:00",
              "withdrawn_at": null
            }""";

    /** Service that resolves the authenticated student's own bid. */
    private final AuctionOwnBidService auctionOwnBidService;

    /**
     * Returns the authenticated student's bid in the auction.
     * Phase-aware privacy: only the student's own bid is returned.
     *
     * @param courseId course containing the auction
     * @param auctionId auction the bid belongs to
     * @param userId student identity injected by the gateway
     * @param organizationId organization of the caller, from the gateway
     * @return the student's confirmed bid; a missing one is a coded 404
     */
    @Operation(summary = "Consultar la propia oferta en una subasta",
            description = "Devuelve la oferta confirmada y vigente del alumno autenticado en la subasta; si retiró "
                    + "su oferta y todavía no volvió a ofertar, responde 404. "
                    + "Privacidad por fase: solo se expone la propia oferta, nunca la de otros alumnos.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Oferta propia del alumno",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionOwnBidResponseDto.class),
                            examples = @ExampleObject(value = OWN_BID_RESPONSE_EXAMPLE))),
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
            @ApiResponse(responseCode = "404",
                    description = "Subasta inexistente en el curso, o el alumno no tiene una oferta confirmada",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class), examples = {
                                    @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                            ref = OpenApiExamples.NOT_FOUND_404_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_OWN_BID_NOT_FOUND_404,
                                            ref = OpenApiExamples.AUCTION_OWN_BID_NOT_FOUND_404_REF)
                            })),
            @ApiResponse(responseCode = "503", description = "Cursos no disponible",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.AUCTION_BID, legacyRoles = {"STUDENT"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping("/{auctionId}/bids/mine")
    public ResponseEntity<AuctionOwnBidResponseDto> getOwnBid(
            @PathVariable String courseId,
            @PathVariable UUID auctionId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId) {
        return ResponseEntity.ok(auctionOwnBidService.getOwnBid(organizationId, courseId, auctionId, userId));
    }
}
