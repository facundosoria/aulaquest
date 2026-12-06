package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionCancelRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionCloseRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionOpenRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionScheduleRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLifecycleService;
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
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

/**
 * HTTP entry point to schedule, open now, cancel and close auctions
 * (US-8394 T02, US-8397, audit F1-001).
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/auctions")
@RequiredArgsConstructor
@Tag(name = "Auctions")
public class AuctionLifecycleController {

    /** HTTP 200 OK response code. */
    private static final String OK_CODE = "200";

    /** HTTP 400 Bad Request response code. */
    private static final String BAD_REQUEST_CODE = "400";

    /** HTTP 401 Unauthorized response code. */
    private static final String UNAUTHORIZED_CODE = "401";

    /** HTTP 403 Forbidden response code. */
    private static final String FORBIDDEN_CODE = "403";

    /** HTTP 404 Not Found response code. */
    private static final String NOT_FOUND_CODE = "404";

    /** HTTP 409 Conflict response code. */
    private static final String CONFLICT_CODE = "409";

    /** HTTP 503 Service Unavailable response code. */
    private static final String UNAVAILABLE_CODE = "503";

    /** HTTP 500 Internal Server Error response code. */
    private static final String SERVER_ERROR_CODE = "500";

    /** Description of the 401 answer of every lifecycle command. */
    private static final String UNAUTHORIZED_DESCRIPTION = "Identity required";

    /** Description of the 403 answer of every lifecycle command. */
    private static final String FORBIDDEN_DESCRIPTION = "Course write access or market denied";

    /** Description of the 404 answer of every lifecycle command. */
    private static final String NOT_FOUND_DESCRIPTION = "Auction not found in the course";

    /** Description of the 503 answer of every lifecycle command. */
    private static final String UNAVAILABLE_DESCRIPTION = "Courses unavailable";

    /** Description of the 500 answer of every lifecycle command. */
    private static final String SERVER_ERROR_DESCRIPTION = "Unexpected server failure";

    /** Legacy professor role allowed to run the lifecycle commands. */
    private static final String PROFESSOR = "PROFESSOR";

    /** Legacy gestor role allowed to run the lifecycle commands. */
    private static final String GESTOR = "GESTOR";

    /** Legacy administrator role allowed to run the lifecycle commands. */
    private static final String ADMIN = "ADMIN";

    /** Example of a scheduled auction response. */
    private static final String SCHEDULED_RESPONSE_EXAMPLE = """
            {"id":"b79e6bd3-4217-4a6c-bae9-739ce8db1831",\
            "course_id":"course-1","created_by":"prof-1",\
            "status":"SCHEDULED","mode":"VISIBLE",\
            "starts_at":null,"ends_at":null,\
            "final_phase_minutes":5,"min_increment":1,"losing_bids_pay":false,"allow_rebid_after_withdrawal":false,\
            "base_amount":10,"source_catalog_offer_id":null,\
            "snapshot_frozen":false,"lot":{"template_id":"shield",\
            "item_type":"SHIELD","name":"Shield","description":null,\
            "configuration":{"charges":2,\
            "applicable_challenges":"ALL","usable_in_exams":true}},\
            "duration_minutes":120,"scheduled_start_at":"2026-10-25T09:00:00","version":1}
            """;

    /** Example of a draft opened now. */
    private static final String OPENED_RESPONSE_EXAMPLE = """
            {"id":"b79e6bd3-4217-4a6c-bae9-739ce8db1831",\
            "course_id":"course-1","created_by":"prof-1",\
            "status":"OPEN","mode":"VISIBLE",\
            "starts_at":"2026-10-25T09:00:00","ends_at":"2026-10-25T11:00:00",\
            "final_phase_minutes":5,"min_increment":1,"losing_bids_pay":false,"allow_rebid_after_withdrawal":false,\
            "base_amount":10,"source_catalog_offer_id":null,\
            "snapshot_frozen":true,"lot":{"template_id":"shield",\
            "item_type":"SHIELD","name":"Shield","description":null,\
            "configuration":{"charges":2,\
            "applicable_challenges":"ALL","usable_in_exams":true}},\
            "duration_minutes":120,"scheduled_start_at":null,"version":2}
            """;

    /** Example of a cancelled auction response. */
    private static final String CANCELLED_RESPONSE_EXAMPLE = """
            {"id":"b79e6bd3-4217-4a6c-bae9-739ce8db1831",\
            "course_id":"course-1","created_by":"prof-1",\
            "status":"CANCELLED","mode":"VISIBLE",\
            "starts_at":null,"ends_at":null,\
            "final_phase_minutes":5,"min_increment":1,"losing_bids_pay":false,"allow_rebid_after_withdrawal":false,\
            "base_amount":10,"source_catalog_offer_id":null,\
            "snapshot_frozen":false,"lot":{"template_id":"shield",\
            "item_type":"SHIELD","name":"Shield","description":null,\
            "configuration":{"charges":2,\
            "applicable_challenges":"ALL","usable_in_exams":true}},\
            "duration_minutes":120,"scheduled_start_at":"2026-10-25T09:00:00","version":2}
            """;

    /** Example of a manually closed auction response, evaluating its winner. */
    private static final String CLOSED_RESPONSE_EXAMPLE = """
            {"id":"b79e6bd3-4217-4a6c-bae9-739ce8db1831",\
            "course_id":"course-1","created_by":"prof-1",\
            "status":"EVALUATING_WINNER","mode":"VISIBLE",\
            "starts_at":"2026-10-25T09:00:00","ends_at":"2026-10-25T11:00:00",\
            "final_phase_minutes":5,"min_increment":1,"losing_bids_pay":false,"allow_rebid_after_withdrawal":false,\
            "base_amount":10,"source_catalog_offer_id":null,\
            "snapshot_frozen":true,"lot":{"template_id":"shield",\
            "item_type":"SHIELD","name":"Shield","description":null,\
            "configuration":{"charges":2,\
            "applicable_challenges":"ALL","usable_in_exams":true}},\
            "duration_minutes":120,"scheduled_start_at":"2026-10-25T09:00:00","version":4}
            """;

    /** Scheduling, opening now, cancellation and manual close use cases. */
    private final AuctionLifecycleService lifecycleService;

    /**
     * Schedules a complete draft for a future opening.
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param body scheduled start and mandatory version
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal
     * @return scheduled auction
     */
    @Operation(summary = "Schedule an auction draft",
            description = "Only a DRAFT that is complete under the direct-launch rules can be scheduled. "
                    + "scheduled_start_at must be in the future and scheduled_start_at + duration_minutes must "
                    + "not pass the cohort cutoff. The body must carry the version last read.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Auction scheduled",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionResponseDto.class),
                            examples = @ExampleObject(value = SCHEDULED_RESPONSE_EXAMPLE))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = "Missing or invalid start or version, incomplete "
                    + "draft, start not in the future, or auction ending after the cohort cutoff",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF))),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = NOT_FOUND_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = CONFLICT_CODE, description = "Stale version, or the auction is not a draft",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409,
                                    ref = OpenApiExamples.CONFLICT_409_REF))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF))),
            @ApiResponse(responseCode = SERVER_ERROR_CODE, description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.INTERNAL_ERROR_500,
                                    ref = OpenApiExamples.INTERNAL_ERROR_500_REF)))
    })
    @PostMapping(path = "/{auctionId}/schedule", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_WRITE, legacyRoles = {PROFESSOR, GESTOR, ADMIN})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<AuctionResponseDto> schedule(@PathVariable String courseId, @PathVariable UUID auctionId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(schema = @Schema(implementation = AuctionScheduleRequestDto.class)))
            @RequestBody JsonNode body, @CallerOrganization UUID organizationId, Authentication authentication) {
        return ResponseEntity.ok(lifecycleService.schedule(organizationId, courseId, auctionId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities()), body));
    }

    /**
     * Opens a complete draft right away instead of scheduling it.
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param body mandatory version
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal
     * @return opened auction
     */
    @Operation(summary = "Open an auction draft now",
            description = "Moves a DRAFT that is complete under the direct-launch rules to OPEN now: starts_at is "
                    + "the opening moment, ends_at adds duration_minutes, and the item snapshot freezes. The base "
                    + "template of the lot must still be active (MARKET_TEMPLATE_NOT_FOUND otherwise) and "
                    + "now + duration_minutes must not pass the cohort cutoff (MARKET_AUCTION_ENDS_AFTER_COHORT). "
                    + "AUCTION_OPENED is announced as with any other opening. The body must carry the version "
                    + "last read.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Auction opened",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionResponseDto.class),
                            examples = @ExampleObject(value = OPENED_RESPONSE_EXAMPLE))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = "Missing or invalid version, unknown field, incomplete "
                    + "draft, inactive base template, or auction ending after the cohort cutoff",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF))),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = NOT_FOUND_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = CONFLICT_CODE, description = "Stale version, or the auction is not a draft",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409,
                                    ref = OpenApiExamples.CONFLICT_409_REF))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF))),
            @ApiResponse(responseCode = SERVER_ERROR_CODE, description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.INTERNAL_ERROR_500,
                                    ref = OpenApiExamples.INTERNAL_ERROR_500_REF)))
    })
    @PostMapping(path = "/{auctionId}/open", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_WRITE, legacyRoles = {PROFESSOR, GESTOR, ADMIN})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<AuctionResponseDto> open(@PathVariable String courseId, @PathVariable UUID auctionId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(schema = @Schema(implementation = AuctionOpenRequestDto.class)))
            @RequestBody JsonNode body, @CallerOrganization UUID organizationId, Authentication authentication) {
        return ResponseEntity.ok(lifecycleService.open(organizationId, courseId, auctionId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities()), body));
    }

    /**
     * Cancels a draft, scheduled or open auction, keeping its row; an open
     * one asks one {@code AUCTION_CANCELLED} release per bidder.
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param body mandatory version
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal
     * @return cancelled auction
     */
    @Operation(summary = "Cancel a draft, scheduled or open auction",
            description = "Moves a DRAFT, SCHEDULED or OPEN auction to CANCELLED and keeps the row. Cancelling "
                    + "an OPEN auction requests one HOLD_RELEASE_REQUESTED with AUCTION_CANCELLED per bidder "
                    + "whose hold Accounting granted (DEC-014). An auction already cancelled or whose closure "
                    + "started answers 409 and releases nothing again. The body must carry the version last read.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Auction cancelled",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionResponseDto.class),
                            examples = @ExampleObject(value = CANCELLED_RESPONSE_EXAMPLE))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = "Missing or invalid version, or unknown field",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF))),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = NOT_FOUND_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = CONFLICT_CODE,
                    description = "Stale version, or the auction is not a draft, scheduled or open",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409,
                                    ref = OpenApiExamples.CONFLICT_409_REF))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF))),
            @ApiResponse(responseCode = SERVER_ERROR_CODE, description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.INTERNAL_ERROR_500,
                                    ref = OpenApiExamples.INTERNAL_ERROR_500_REF)))
    })
    @PostMapping(path = "/{auctionId}/cancel", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_WRITE, legacyRoles = {PROFESSOR, GESTOR, ADMIN})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<AuctionResponseDto> cancel(@PathVariable String courseId, @PathVariable UUID auctionId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(schema = @Schema(implementation = AuctionCancelRequestDto.class)))
            @RequestBody JsonNode body, @CallerOrganization UUID organizationId, Authentication authentication) {
        return ResponseEntity.ok(lifecycleService.cancel(organizationId, courseId, auctionId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities()), body));
    }

    /**
     * Closes an open auction before its scheduled end, with the same
     * settlement as the expiry sweep: winner evaluation when a confirmed bid
     * exists, deserted otherwise.
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param body mandatory version
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal
     * @return auction after closing
     */
    @Operation(summary = "Close an open auction before its end",
            description = "Ends the bidding of an OPEN auction now. With a confirmed bid it moves to "
                    + "EVALUATING_WINNER and the usual winner evaluation, settlement and loser release take "
                    + "over; without one it becomes MARKED_DESERTED. ends_at keeps the scheduled end; "
                    + "the closing moment is recorded internally and not exposed. "
                    + "A bid whose hold Accounting grants afterwards is returned, and a hold increase answered "
                    + "afterwards is not applied. A stale version, an auction that is not OPEN, or a bid or "
                    + "increase still waiting for Accounting (MARKET_AUCTION_CLOSE_PENDING_BIDS, retry in a "
                    + "few seconds) answers 409. The body must carry the version last read.")
    @ApiResponses({
            @ApiResponse(responseCode = OK_CODE, description = "Auction closed",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionResponseDto.class),
                            examples = @ExampleObject(value = CLOSED_RESPONSE_EXAMPLE))),
            @ApiResponse(responseCode = BAD_REQUEST_CODE, description = "Missing or invalid version, or unknown field",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = UNAUTHORIZED_CODE, description = UNAUTHORIZED_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = FORBIDDEN_CODE, description = FORBIDDEN_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF))),
            @ApiResponse(responseCode = NOT_FOUND_CODE, description = NOT_FOUND_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = CONFLICT_CODE,
                    description = "Stale version, auction not open, or bids pending confirmation (retry shortly)",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409,
                                    ref = OpenApiExamples.CONFLICT_409_REF))),
            @ApiResponse(responseCode = UNAVAILABLE_CODE, description = UNAVAILABLE_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF))),
            @ApiResponse(responseCode = SERVER_ERROR_CODE, description = SERVER_ERROR_DESCRIPTION,
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.INTERNAL_ERROR_500,
                                    ref = OpenApiExamples.INTERNAL_ERROR_500_REF)))
    })
    @PostMapping(path = "/{auctionId}/close", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_WRITE, legacyRoles = {PROFESSOR, GESTOR, ADMIN})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<AuctionResponseDto> close(@PathVariable String courseId, @PathVariable UUID auctionId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(schema = @Schema(implementation = AuctionCloseRequestDto.class)))
            @RequestBody JsonNode body, @CallerOrganization UUID organizationId, Authentication authentication) {
        return ResponseEntity.ok(lifecycleService.close(organizationId, courseId, auctionId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities()), body));
    }
}
