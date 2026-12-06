package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionLaunchDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionDraftService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

/** HTTP entry point for auction drafts and their edition (US-8394 T02, Task-8409). */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/auctions")
@RequiredArgsConstructor
@Tag(name = "Auctions")
public class AuctionDraftController {

    /** Example of a draft or scheduled auction response. */
    private static final String DRAFT_RESPONSE_EXAMPLE = """
            {"id":"b79e6bd3-4217-4a6c-bae9-739ce8db1831",\
            "course_id":"course-1","created_by":"prof-1",\
            "status":"DRAFT","mode":"VISIBLE",\
            "starts_at":null,"ends_at":null,\
            "final_phase_minutes":null,"min_increment":null,"losing_bids_pay":false,"allow_rebid_after_withdrawal":false,\
            "base_amount":10,"source_catalog_offer_id":null,\
            "snapshot_frozen":false,"lot":{"template_id":"shield",\
            "item_type":"SHIELD","name":"Shield","description":null,\
            "configuration":{"charges":2,\
            "applicable_challenges":"ALL","usable_in_exams":true}},\
            "duration_minutes":120,"scheduled_start_at":null,"version":0}
            """;

    /** Draft creation and edition use cases. */
    private final AuctionDraftService draftService;

    /**
     * Creates a draft auction that may still be incomplete.
     * @param courseId target cohort
     * @param userId validated gateway identity
     * @param organizationId organization of the caller, from the gateway
     * @param body raw JSON, semantically inspected only after authorization
     * @param authentication gateway principal
     * @return persisted draft
     */
    @Operation(summary = "Create an auction draft",
            description = "Only mode and lot.template_id are required; every other present field follows "
                    + "the direct-launch rules. A draft opens no bidding and holds no coins.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Draft created",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionResponseDto.class),
                            examples = @ExampleObject(value = DRAFT_RESPONSE_EXAMPLE))),
            @ApiResponse(responseCode = "400", description = "Invalid draft field",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = "401", description = "Identity required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "Course write access or market denied",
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
    @PostMapping(path = "/drafts", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_WRITE, legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<AuctionResponseDto> create(@PathVariable String courseId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(schema = @Schema(implementation = AuctionLaunchDto.class),
                            examples = @ExampleObject(value = """
                                    {"mode":"VISIBLE","lot":{"template_id":"shield"},\
                                    "duration_minutes":120,"base_amount":10}
                                    """)))
            @RequestBody JsonNode body, Authentication authentication) {
        AuctionResponseDto response = draftService.create(organizationId, courseId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities()), body);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * Edits a draft or scheduled auction with JSON Merge Patch semantics.
     * @param courseId course of the auction
     * @param auctionId auction identifier
     * @param userId validated gateway identity
     * @param body merge patch with the mandatory version
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal
     * @return updated auction
     */
    @Operation(summary = "Edit a draft or scheduled auction",
            description = "JSON Merge Patch (RFC 7396): an absent field is unchanged, null clears it and a "
                    + "value replaces it after validation. mode and lot.template_id cannot be cleared; changing "
                    + "lot.template_id drops the previous lot overrides. scheduled_start_at is editable only "
                    + "while SCHEDULED, and a scheduled auction must stay complete, start in the future and end "
                    + "before the cohort cutoff. The body must carry the version last read.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Auction updated",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionResponseDto.class),
                            examples = @ExampleObject(value = DRAFT_RESPONSE_EXAMPLE))),
            @ApiResponse(responseCode = "400", description = "Invalid, cleared or missing field, or version",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = "401", description = "Identity required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "Course write access or market denied",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                    ref = OpenApiExamples.FORBIDDEN_403_REF))),
            @ApiResponse(responseCode = "404", description = "Auction not found in the course",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.NOT_FOUND_404,
                                    ref = OpenApiExamples.NOT_FOUND_404_REF))),
            @ApiResponse(responseCode = "409", description = "Stale version, or the auction is not editable",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.CONFLICT_409,
                                    ref = OpenApiExamples.CONFLICT_409_REF))),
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
    @PatchMapping(path = "/{auctionId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_WRITE, legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<AuctionResponseDto> update(@PathVariable String courseId, @PathVariable UUID auctionId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(schema = @Schema(implementation = AuctionLaunchDto.class),
                            examples = @ExampleObject(value = """
                                    {"version":0,"base_amount":null,"duration_minutes":90}
                                    """)))
            @RequestBody JsonNode body, @CallerOrganization UUID organizationId, Authentication authentication) {
        return ResponseEntity.ok(draftService.update(organizationId, courseId, auctionId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities()), body));
    }
}
