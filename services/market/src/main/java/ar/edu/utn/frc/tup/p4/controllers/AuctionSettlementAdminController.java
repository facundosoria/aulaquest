package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionSettlementAdminResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.services.AuctionSettlementAdminService;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * Audited administrator recovery of failed auction settlement. Both actions need
 * {@code market.auction-settlement.write} (only the administrator packs hold it;
 * ADMIN is the legacy role) and no service may call them.
 */
@RestController
@RequiredArgsConstructor
@RequestMapping("${app.api.private-path:/api/market}/admin/auctions/{auctionId}/settlement")
@Tag(name = "Auction settlement administration")
public class AuctionSettlementAdminController {

    /** Transactional administration use cases. */
    private final AuctionSettlementAdminService service;

    /**
     * Retry a failed settlement through an audited, idempotent action.
     * @param auctionId auction identifier
     * @param actorId validated administrator identity
     * @param organizationId organization the administrator acts in; an auction of
     *     another one is not found
     * @return accepted action and current settlement summary
     */
    @Operation(summary = "Retry auction settlement",
            description = "Renews failed step budgets; repeated requests do not dispatch duplicate commands. "
                    + "Confirmed steps remain terminal and a recovery already scheduled is left untouched. "
                    + "While the auction is being cancelled it only renews failed releases.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Recovery accepted, including an idempotent repeat",
                    content = @Content(schema = @Schema(implementation = AuctionSettlementAdminResponseDto.class))),
            @ApiResponse(responseCode = "400", description = "Invalid auction identifier or identity",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = "401", description = "Identity required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "Permission market.auction-settlement.write required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF))),
            @ApiResponse(responseCode = "404", description = "Unknown auction",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = "409", description = "Settlement state or safety guard prevents this action",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409,
                                    ref = OpenApiExamples.CONFLICT_409_REF))),
            @ApiResponse(responseCode = "500", description = "Unexpected server failure",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.INTERNAL_ERROR_500,
                                    ref = OpenApiExamples.INTERNAL_ERROR_500_REF)))
    })
    @RequirePermission(value = MarketPermissions.AUCTION_SETTLEMENT_WRITE, legacyRoles = {"ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PostMapping(path = "/retry", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AuctionSettlementAdminResponseDto> retry(@PathVariable UUID auctionId,
            @RequestHeader(IdentityHeaders.USER_ID) String actorId, @CallerOrganization UUID organizationId) {
        return ResponseEntity.accepted().body(service.retry(organizationId, auctionId, actorId));
    }

    /**
     * Cancel a failed settlement through an audited, idempotent action.
     * @param auctionId auction identifier
     * @param actorId validated administrator identity
     * @param organizationId organization the administrator acts in; an auction of
     *     another one is not found
     * @return accepted action and current settlement summary
     */
    @Operation(summary = "Cancel auction settlement",
            description = "Releases all remaining holds with AUCTION_CANCELLED after definitive charge failure. "
                    + "Returns 409 when charge outcome is uncertain, charge confirmed, or item delivery started; "
                    + "reconcile or retry settlement. Cancellation completes after all release confirmations.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Recovery accepted, including an idempotent repeat",
                    content = @Content(schema = @Schema(implementation = AuctionSettlementAdminResponseDto.class))),
            @ApiResponse(responseCode = "400", description = "Invalid auction identifier or identity",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = "401", description = "Identity required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "Permission market.auction-settlement.write required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF))),
            @ApiResponse(responseCode = "404", description = "Unknown auction",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = "409", description = "Settlement state or safety guard prevents this action",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409,
                                    ref = OpenApiExamples.CONFLICT_409_REF))),
            @ApiResponse(responseCode = "500", description = "Unexpected server failure",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.INTERNAL_ERROR_500,
                                    ref = OpenApiExamples.INTERNAL_ERROR_500_REF)))
    })
    @RequirePermission(value = MarketPermissions.AUCTION_SETTLEMENT_WRITE, legacyRoles = {"ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @PostMapping(path = "/cancel", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<AuctionSettlementAdminResponseDto> cancel(@PathVariable UUID auctionId,
            @RequestHeader(IdentityHeaders.USER_ID) String actorId, @CallerOrganization UUID organizationId) {
        return ResponseEntity.accepted().body(service.cancel(organizationId, auctionId, actorId));
    }
}
