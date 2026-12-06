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
import ar.edu.utn.frc.tup.p4.services.impl.AuctionLaunchService;
import tools.jackson.databind.JsonNode;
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
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.UUID;

/** HTTP entry point for immediate direct-lot auction launch. */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/auctions")
@RequiredArgsConstructor
@Tag(name = "Auctions")
public class AuctionLaunchController {

    /** Authorized launch use case. */
    private final AuctionLaunchService launchService;

    /**
     * Opens a direct auction after gateway authentication and course checks.
     * @param courseId target cohort
     * @param userId validated gateway identity
     * @param organizationId organization of the caller, from the gateway
     * @param body raw JSON, semantically inspected only after authorization
     * @param authentication gateway principal
     * @return persisted open auction
     */
    @Operation(summary = "Launch a direct-lot auction")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Auction opened",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionResponseDto.class),
                            examples = @ExampleObject(value = """
                                    {"id":"b79e6bd3-4217-4a6c-bae9-739ce8db1831",\
                                    "course_id":"course-1","created_by":"prof-1",\
                                    "status":"OPEN","mode":"VISIBLE",\
                                    "starts_at":"2026-10-19T12:00:00",\
                                    "ends_at":"2026-10-19T13:00:00",\
                                    "final_phase_minutes":5,"min_increment":1,"losing_bids_pay":false,\
                                    "allow_rebid_after_withdrawal":false,\
                                    "base_amount":10,"source_catalog_offer_id":null,\
                                    "snapshot_frozen":true,"lot":{"template_id":"shield",\
                                    "item_type":"SHIELD","name":"Shield","description":null,\
                                    "configuration":{"charges":2,\
                                    "applicable_challenges":"ALL","usable_in_exams":true}}}
                                    """))),
            @ApiResponse(responseCode = "400", description = "Invalid auction request",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                            ref = OpenApiExamples.BAD_REQUEST_400_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_DURATION_OUT_OF_RANGE_400,
                                            ref = OpenApiExamples.AUCTION_DURATION_OUT_OF_RANGE_400_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_FINAL_PHASE_INVALID_400,
                                            ref = OpenApiExamples.AUCTION_FINAL_PHASE_INVALID_400_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_MIN_INCREMENT_INVALID_400,
                                            ref = OpenApiExamples.AUCTION_MIN_INCREMENT_INVALID_400_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_REBID_AFTER_WITHDRAWAL_INVALID_400,
                                            ref = OpenApiExamples.AUCTION_REBID_AFTER_WITHDRAWAL_INVALID_400_REF),
                                    @ExampleObject(name = OpenApiExamples.AUCTION_OFFER_TYPE_NOT_ALLOWED_400,
                                            ref = OpenApiExamples.AUCTION_OFFER_TYPE_NOT_ALLOWED_400_REF)
                            })),
            @ApiResponse(responseCode = "401", description = "Identity required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "Course access or market denied",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                            ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                                            ref = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403_REF),
                                    @ExampleObject(name = OpenApiExamples.PROFESSOR_READ_ONLY_403,
                                            ref = OpenApiExamples.PROFESSOR_READ_ONLY_403_REF),
                                    @ExampleObject(name = OpenApiExamples.COURSE_MARKET_DISABLED_403,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            })),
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
    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_WRITE, legacyRoles = {"PROFESSOR", "GESTOR", "ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<AuctionResponseDto> launch(@PathVariable String courseId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    content = @Content(schema = @Schema(implementation = AuctionLaunchDto.class),
                            examples = @ExampleObject(value = """
                                    {"lot":{"template_id":"shield",\
                                    "configuration":{"charges":2}},"mode":"VISIBLE",\
                                    "duration_minutes":60,"final_phase_minutes":5,\
                                    "min_increment":1,"base_amount":10,
                                    "losing_bids_pay":false}
                                    """)))
            @RequestBody JsonNode body, Authentication authentication) {
        AuctionResponseDto response = launchService.launch(organizationId, courseId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities()), body);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }
}
