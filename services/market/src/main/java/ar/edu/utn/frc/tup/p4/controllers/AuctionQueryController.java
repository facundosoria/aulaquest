package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionDetailDto;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionListItemDto;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionQueryService;
import io.swagger.v3.oas.annotations.Operation;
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
import java.util.UUID;

/**
 * Read side of the auction routes (US-5347 T04): the open auctions of one
 * course on the same base path as the launch route. The shared filter
 * guarantees a resolved gateway identity, and the service reuses the course
 * membership and market gates before the read. It also serves one auction of
 * the course by its identifier, even once it is no longer open
 * (US-8397 / Task-12134), on a sub-path that leaves the staff detail route
 * untouched.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/auctions")
@RequiredArgsConstructor
@Tag(name = "Auctions")
public class AuctionQueryController {

    /**
     * Example of the single-auction read: a visible auction marked deserted.
     */
    private static final String DETAIL_EXAMPLE = """
            {"id":"b79e6bd3-4217-4a6c-bae9-739ce8db1831",\
            "course_id":"course-1","created_by":"prof-1",\
            "status":"MARKED_DESERTED","mode":"VISIBLE",\
            "starts_at":"2026-10-19T12:00:00",\
            "ends_at":"2026-10-19T14:00:00",\
            "final_phase_minutes":5,"min_increment":1,"losing_bids_pay":false,"allow_rebid_after_withdrawal":false,\
            "base_amount":10,"source_catalog_offer_id":null,\
            "snapshot_frozen":true,"lot":{"template_id":"shield",\
            "item_type":"SHIELD","name":"Shield","description":null,\
            "configuration":{"charges":2,\
            "applicable_challenges":"ALL","usable_in_exams":true}},\
            "duration_minutes":120,"scheduled_start_at":null,"version":1,\
            "in_final_phase":null,\
            "result":{"state":"DESERTED"}}
            """;

    /**
     * Service performing the authorized open-auction query.
     */
    private final AuctionQueryService queryService;

    /**
     * Lists the open auctions of a course, ordered by nearest close.
     *
     * @param courseId       cohort whose open auctions are listed
     * @param userId         gateway identity of the caller
     * @param organizationId organization of the caller, from the gateway
     * @param authentication resolved gateway authorities
     * @return the open, unexpired auctions of the course
     */
    @Operation(summary = "List the open auctions of a course",
            description = "Solo subastas abiertas y no vencidas del curso, ordenadas por cierre más próximo. "
                    + "best_bid es la mejor oferta confirmada y depende de la fase y del rol: un estudiante "
                    + "recibe el valor vigente en una subasta visible antes de su fase final y, en la fase "
                    + "final ciega, la mejor oferta congelada al inicio de esa fase (null si no hubo ofertas "
                    + "confirmadas antes); en la subasta ciega la propiedad se omite. El staff (profesor, "
                    + "gestor, ADMIN) recibe el mejor monto vigente en toda fase, nunca identidades. Con la "
                    + "propiedad presente, null indica que no hay oferta confirmada para mostrar.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Open auctions ordered by nearest close",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            array = @ArraySchema(schema = @Schema(implementation = AuctionListItemDto.class)),
                            examples = @ExampleObject(value = """
                                    [{"id":"b79e6bd3-4217-4a6c-bae9-739ce8db1831",\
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
                                    "applicable_challenges":"ALL","usable_in_exams":true}},\
                                    "best_bid":15.00,"in_final_phase":false}]
                                    """))),
            @ApiResponse(responseCode = "401", description = "Identity required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "Course membership, market or role (student, professor or manager) denied",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                            ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                                            ref = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403_REF),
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
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_READ, legacyRoles = {"STUDENT", "PROFESSOR", "GESTOR", "ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<List<AuctionListItemDto>> list(@PathVariable String courseId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId, @CallerOrganization UUID organizationId, Authentication authentication) {
        return ResponseEntity.ok(queryService.listOpen(organizationId, courseId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities())));
    }

    /**
     * Reads one auction of a course by its identifier, also once it is no
     * longer open.
     *
     * @param courseId       cohort the auction must belong to
     * @param auctionId      auction identifier
     * @param userId         gateway identity of the caller
     * @param organizationId organization of the caller, from the gateway
     * @param authentication resolved gateway authorities
     * @return the auction detail
     */
    @Operation(summary = "Read one auction of a course",
            description = "Lectura de una subasta del curso por su id, también cuando ya no está abierta "
                    + "(abierta, desierta o cancelada, entre otros estados). Un estudiante inscripto la ve "
                    + "solo si llegó a abrirse (una cancelada en preparación responde 404); el staff del curso "
                    + "(PROFESSOR_READ_ONLY y GESTOR incluidos) y ADMIN "
                    + "la ven en cualquier estado. best_bid e in_final_phase siguen las reglas del listado y "
                    + "solo aplican a una subasta abierta: el staff recibe solo el mejor monto vigente en toda "
                    + "fase, nunca identidades, y un estudiante nunca recibe el monto vigente de una fase ciega "
                    + "(en la fase final ciega recibe la mejor oferta congelada al inicio de esa fase). "
                    + "result informa el estado público (OPEN, CLOSING, DESERTED, "
                    + "CANCELLED, SETTLEMENT_FAILED, COMPLETE) y, según quién consulta: el ganador ve su "
                    + "resultado, monto final y estado de cobro y entrega; un perdedor ve el estado de la "
                    + "devolución de su oferta; el staff ve el ganador, el monto final y el estado de cada "
                    + "paso; otro estudiante solo ve el estado. result es null mientras la subasta está en "
                    + "preparación. No expone ofertas de otros estudiantes, montos ciegos ni datos de "
                    + "Accounting. Consultar no modifica la subasta ni dispara su cierre.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The auction",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionDetailDto.class),
                            examples = @ExampleObject(value = DETAIL_EXAMPLE))),
            @ApiResponse(responseCode = "400", description = "Auction id is not a UUID",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = "401", description = "Identity required",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403",
                    description = "Course membership, market (cohort not ACTIVE) or role denied",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                            ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = OpenApiExamples.STUDENT_NOT_ENROLLED_403,
                                            ref = OpenApiExamples.STUDENT_NOT_ENROLLED_403_REF),
                                    @ExampleObject(name = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403,
                                            ref = OpenApiExamples.PROFESSOR_NOT_ASSIGNED_403_REF),
                                    @ExampleObject(name = OpenApiExamples.COURSE_MARKET_DISABLED_403,
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            })),
            @ApiResponse(responseCode = "404",
                    description = "Auction not found in the course, or never opened for a student",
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
    @GetMapping(path = "/{auctionId}/detail", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_READ, legacyRoles = {"STUDENT", "PROFESSOR", "GESTOR", "ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<AuctionDetailDto> detail(@PathVariable String courseId, @PathVariable UUID auctionId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId, @CallerOrganization UUID organizationId,
            Authentication authentication) {
        return ResponseEntity.ok(queryService.getById(organizationId, courseId, auctionId, userId,
                UserRole.fromAuthorities(authentication.getAuthorities())));
    }
}
