package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionBidHistoryItemDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionDraftQuery;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionListItemDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionManageQuery;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.common.PageResponseDto;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionStaffQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** HTTP entry point of the staff reads of pre-opening auctions (US-8394 T02). */
@RestController
@SuppressWarnings("PMD.AvoidDuplicateLiterals") // status codes and legacyRoles repeat across the staff reads
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/auctions")
@RequiredArgsConstructor
@Tag(name = "Auctions")
public class AuctionStaffQueryController {

    /** Example of an auction response read by staff. */
    private static final String AUCTION_EXAMPLE = """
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

    /** Example of one page of the listing. */
    private static final String PAGE_EXAMPLE = """
            {"content":[{"id":"b79e6bd3-4217-4a6c-bae9-739ce8db1831",\
            "course_id":"course-1","created_by":"prof-1","status":"SCHEDULED","mode":"VISIBLE",\
            "starts_at":null,"ends_at":null,"final_phase_minutes":5,"min_increment":1,"base_amount":10,\
            "losing_bids_pay":false,\
            "allow_rebid_after_withdrawal":false,"source_catalog_offer_id":null,"snapshot_frozen":false,"lot":{"template_id":"shield",\
            "item_type":"SHIELD","name":"Shield","description":null,\
            "configuration":{"charges":2,"applicable_challenges":"ALL","usable_in_exams":true}},\
            "duration_minutes":120,"scheduled_start_at":"2026-10-25T09:00:00","version":1}],\
            "page":{"size":20,"number":0,"total_elements":1,"total_pages":1}}
            """;
    /** Example of one page of the history listing. */
    private static final String HISTORY_PAGE_EXAMPLE = """
            {"content":[{"id":"b79e6bd3-4217-4a6c-bae9-739ce8db1831",\
            "course_id":"course-1","created_by":"prof-1","status":"CLOSED","mode":"VISIBLE",\
            "starts_at":"2026-10-25T09:00:00","ends_at":"2026-10-25T11:00:00",\
            "final_phase_minutes":5,"min_increment":1,"base_amount":10,\
            "losing_bids_pay":false,\
            "allow_rebid_after_withdrawal":false,"source_catalog_offer_id":null,"snapshot_frozen":true,"lot":{"template_id":"shield",\
            "item_type":"SHIELD","name":"Shield","description":null,\
            "configuration":{"charges":2,"applicable_challenges":"ALL","usable_in_exams":true}},\
            "duration_minutes":120,"scheduled_start_at":"2026-10-25T09:00:00","version":2}],\
            "page":{"size":20,"number":0,"total_elements":1,"total_pages":1}}
            """;

    /** Example of one page of the bid history of an auction. */
    private static final String BIDS_PAGE_EXAMPLE = """
            {"content":[{"bid_id":31,"student_id":"u-123","display_name":"Ana Pérez",\
            "amount":120.00,"placed_at":"2026-10-30T14:05:12","status":"ACTIVE"}],\
            "page":{"size":20,"number":0,"total_elements":1,"total_pages":1}}
            """;

    /** Staff read use cases. */
    private final AuctionStaffQueryService queryService;

    /**
     * Lists every auction of a course, filtered, ordered and paged by the
     * database: the professor's auction section.
     * @param courseId cohort to consult
     * @param page zero-based page index
     * @param size page size, clamped to the maximum
     * @param sort ordering of the page
     * @param status optional state group
     * @param mode optional auction mode
     * @param q optional lot name search
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal
     * @return one page of auctions
     */
    @Operation(summary = "List every auction of a course for its staff",
            description = "Paged, for course staff (PROFESSOR_READ_ONLY and GESTOR included) and ADMIN. Every state "
                    + "of the course in one list, filtered by state group, mode and lot name, so the professor "
                    + "screen never reads the whole list. The default order (schedule) puts OPEN first by nearest "
                    + "close, then SCHEDULED by nearest opening, then DRAFT, then the ended and cancelled ones "
                    + "latest first; the identity is always the final tiebreaker so pages are stable. An OPEN "
                    + "auction carries best_bid and in_final_phase as the open listing shows them to staff.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Page of auctions",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = PageResponseDto.class),
                            examples = @ExampleObject(value = PAGE_EXAMPLE))),
            @ApiResponse(responseCode = "400", description = "Unknown sort, status or mode, negative page or size < 1",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = "401", description = "Identity required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "Not course staff, or market denied",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF))),
            @ApiResponse(responseCode = "503", description = "Courses unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF))),
            @ApiResponse(responseCode = "500", description = "Unexpected server failure",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.INTERNAL_ERROR_500,
                                    ref = OpenApiExamples.INTERNAL_ERROR_500_REF)))
    })
    @GetMapping(path = "/manage", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_MANAGEMENT_READ, legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<PageResponseDto<AuctionListItemDto>> listForManagement(@PathVariable String courseId,
            @Parameter(description = "Zero-based page index", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size, clamped to 100", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "Ordering: schedule (default), updated_desc or created_desc",
                    schema = @Schema(allowableValues = {"schedule", "updated_desc", "created_desc"},
                            defaultValue = "schedule"))
            @RequestParam(required = false) String sort,
            @Parameter(description = "Only this state group; ENDED gathers every state after bidding but "
                    + "CANCELLED; absent lists all",
                    schema = @Schema(allowableValues = {"OPEN", "SCHEDULED", "DRAFT", "ENDED", "CANCELLED"}))
            @RequestParam(required = false) String status,
            @Parameter(description = "Only this mode; absent lists both",
                    schema = @Schema(allowableValues = {"VISIBLE", "BLIND"}))
            @RequestParam(required = false) String mode,
            @Parameter(description = "Lot name search, ignoring case and accents", example = "escudo")
            @RequestParam(required = false) String q,
            @CallerOrganization UUID organizationId, Authentication authentication) {
        return ResponseEntity.ok(queryService.listForManagement(organizationId, courseId, authentication.getName(),
                UserRole.fromAuthorities(authentication.getAuthorities()),
                new AuctionManageQuery(page, size, sort, status, mode, q)));
    }

    /**
     * Lists the draft and scheduled auctions of a course, one page at a time.
     * @param courseId cohort to consult
     * @param page zero-based page index
     * @param size page size, clamped to the maximum
     * @param sort ordering of the page
     * @param status optional state filter
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal
     * @return one page of auctions
     */
    @Operation(summary = "List the draft and scheduled auctions of a course",
            description = "Paged, for course staff (PROFESSOR_READ_ONLY and GESTOR included) and ADMIN. Only DRAFT and "
                    + "SCHEDULED auctions of the course are listed. The default order puts SCHEDULED first by "
                    + "nearest scheduled_start_at, then DRAFT by latest update; the identity is always the final "
                    + "tiebreaker so pages are stable.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Page of auctions",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = PageResponseDto.class),
                            examples = @ExampleObject(value = PAGE_EXAMPLE))),
            @ApiResponse(responseCode = "400", description = "Unknown sort or status, negative page or size < 1",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = "401", description = "Identity required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "Not course staff, or market denied",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF))),
            @ApiResponse(responseCode = "503", description = "Courses unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF))),
            @ApiResponse(responseCode = "500", description = "Unexpected server failure",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.INTERNAL_ERROR_500,
                                    ref = OpenApiExamples.INTERNAL_ERROR_500_REF)))
    })
    @GetMapping(path = "/drafts", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_MANAGEMENT_READ, legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<PageResponseDto<AuctionResponseDto>> listDrafts(@PathVariable String courseId,
            @Parameter(description = "Zero-based page index", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size, clamped to 100", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "Ordering: schedule (default), updated_desc or created_desc",
                    schema = @Schema(allowableValues = {"schedule", "updated_desc", "created_desc"},
                            defaultValue = "schedule"))
            @RequestParam(required = false) String sort,
            @Parameter(description = "Only this state; absent lists both",
                    schema = @Schema(allowableValues = {"DRAFT", "SCHEDULED"}))
            @RequestParam(required = false) String status,
            @CallerOrganization UUID organizationId, Authentication authentication) {
        return ResponseEntity.ok(queryService.listDrafts(organizationId, courseId, authentication.getName(),
                UserRole.fromAuthorities(authentication.getAuthorities()),
                new AuctionDraftQuery(page, size, sort, status)));
    }

    /**
     * Lists the ended, closed and cancelled auctions of a course,
     * one page at a time.
     * @param courseId cohort to consult
     * @param page zero-based page index
     * @param size page size, clamped to the maximum
     * @param sort ordering of the page
     * @param status optional state filter
     * @param userId validated gateway identity
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal
     * @return one page of auctions
     */
    @Operation(summary = "List the ended, closed and cancelled auctions of a course",
            description = "Paged, for course staff (PROFESSOR_READ_ONLY and GESTOR included) and ADMIN. Only terminal "
                    + "and post-bidding auctions of the course are listed (CANCELLED, MARKED_DESERTED, "
                    + "EVALUATING_WINNER, CONFIRMING_LEDGER, CREDITING_ITEM, RELEASING_LOSERS, CLOSED, "
                    + "FAILED_SETTLEMENT). The default order puts the most recently finished or cancelled first "
                    + "(cancelled auctions by cancellation time, others by closing time); "
                    + "the identity is always the final tiebreaker so pages are stable.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Page of auctions",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = PageResponseDto.class),
                            examples = @ExampleObject(value = HISTORY_PAGE_EXAMPLE))),
            @ApiResponse(responseCode = "400", description = "Unknown sort or status, negative page or size < 1",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = "401", description = "Identity required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "Not course staff, or market denied",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF))),
            @ApiResponse(responseCode = "503", description = "Courses unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF))),
            @ApiResponse(responseCode = "500", description = "Unexpected server failure",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.INTERNAL_ERROR_500,
                                    ref = OpenApiExamples.INTERNAL_ERROR_500_REF)))
    })
    @GetMapping(path = "/history", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_MANAGEMENT_READ, legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<PageResponseDto<AuctionResponseDto>> listHistory(@PathVariable String courseId,
            @Parameter(description = "Zero-based page index", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size, clamped to 100", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "Ordering: finished_desc (default), updated_desc or created_desc; "
                    + "ended_desc is accepted as an alias of finished_desc",
                    schema = @Schema(allowableValues = {"finished_desc", "updated_desc", "created_desc"},
                            defaultValue = "finished_desc"))
            @RequestParam(required = false) String sort,
            @Parameter(description = "Only this state; absent lists all history states",
                    schema = @Schema(allowableValues = {"CANCELLED", "MARKED_DESERTED", "EVALUATING_WINNER",
                            "CONFIRMING_LEDGER", "CREDITING_ITEM", "RELEASING_LOSERS", "CLOSED", "FAILED_SETTLEMENT"}))
            @RequestParam(required = false) String status,
            @RequestHeader(IdentityHeaders.USER_ID) String userId, @CallerOrganization UUID organizationId,
            Authentication authentication) {
        return ResponseEntity.ok(queryService.listHistory(organizationId, courseId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities()), page, size, sort, status));
    }

    /**
     * Reads one auction of a course in any state.
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal
     * @return the auction with its version
     */
    @Operation(summary = "Read an auction of a course",
            description = "Returns the auction in any state, with the version that edit, schedule and cancel "
                    + "require. For course staff (PROFESSOR_READ_ONLY and GESTOR included) and ADMIN.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The auction",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionResponseDto.class),
                            examples = @ExampleObject(value = AUCTION_EXAMPLE))),
            @ApiResponse(responseCode = "401", description = "Identity required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "Not course staff, or market denied",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF))),
            @ApiResponse(responseCode = "404", description = "Auction not found in the course",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = "503", description = "Courses unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF))),
            @ApiResponse(responseCode = "500", description = "Unexpected server failure",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.INTERNAL_ERROR_500,
                                    ref = OpenApiExamples.INTERNAL_ERROR_500_REF)))
    })
    @GetMapping(path = "/{auctionId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_MANAGEMENT_READ, legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<AuctionResponseDto> detail(@PathVariable String courseId, @PathVariable UUID auctionId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId, @CallerOrganization UUID organizationId, Authentication authentication) {
        return ResponseEntity.ok(queryService.detail(organizationId, courseId, auctionId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities())));
    }

    /**
     * Lists every confirmed offer of an auction of a course, newest first.
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param page zero-based page index
     * @param size page size, clamped to the maximum
     * @param userId validated gateway identity
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal
     * @return one page of offers
     */
    @Operation(summary = "List the bids of an auction",
            description = "Paged, for course staff (PROFESSOR_READ_ONLY and GESTOR included) and ADMIN. Every "
                    + "confirmed offer of the auction (each first hold and each raise), including replaced and "
                    + "withdrawn ones, newest first (placed_at desc, then bid_id desc). Amounts are shown even "
                    + "on blind auctions. display_name comes from the Cursos roster and is null when it cannot "
                    + "be resolved.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Page of offers",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = PageResponseDto.class),
                            examples = @ExampleObject(value = BIDS_PAGE_EXAMPLE))),
            @ApiResponse(responseCode = "400", description = "Negative page or size < 1",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = "401", description = "Identity required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "Not course staff, or market denied",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF))),
            @ApiResponse(responseCode = "404", description = "Auction not found in the course or organization",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = "503", description = "Courses unavailable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @GetMapping(path = "/{auctionId}/bids", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_MANAGEMENT_READ, legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<PageResponseDto<AuctionBidHistoryItemDto>> bids(@PathVariable String courseId,
            @PathVariable UUID auctionId,
            @Parameter(description = "Zero-based page index", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Page size, clamped to 100", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @RequestHeader(IdentityHeaders.USER_ID) String userId, @CallerOrganization UUID organizationId,
            Authentication authentication) {
        return ResponseEntity.ok(queryService.bids(organizationId, courseId, auctionId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities()), page, size));
    }
}
