package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.auction.AuctionRankingDto;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.impl.AuctionRankingService;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;
import java.util.Set;

/**
 * Student-facing ranking of an auction of a course. It shares the base path
 * and the guards of the single-auction read ({@link AuctionQueryController}),
 * and is the only read that shows a student the offers of the others, and
 * only in a visible auction outside its final blind phase.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/auctions")
@RequiredArgsConstructor
@Tag(name = "Auctions")
public class AuctionRankingController {

    /** Example of the ranking of a visible auction, seen by its second place. */
    private static final String RANKING_EXAMPLE = """
            {"mode":"VISIBLE","total_bidders":3,"my_position":2,"my_amount":120.00,\
            "my_placed_at":"2026-10-30T14:05:12","missing_to_lead":31,\
            "entries":[{"position":1,"display_name":"Valentina C.","amount":150.00,\
            "placed_at":"2026-10-30T14:10:03","is_me":false},\
            {"position":2,"display_name":"Ana P.","amount":120.00,\
            "placed_at":"2026-10-30T14:05:12","is_me":true},\
            {"position":3,"display_name":"Estudiante","amount":100.00,\
            "placed_at":"2026-10-30T14:01:45","is_me":false}]}
            """;

    /** Example of the ranking a student gets in a blind auction. */
    private static final String BLIND_EXAMPLE = """
            {"mode":"BLIND","total_bidders":null,"my_position":null,"my_amount":120.00,\
            "my_placed_at":"2026-10-30T14:05:12","missing_to_lead":null,\
            "entries":[{"position":null,"display_name":"Ana P.","amount":120.00,\
            "placed_at":"2026-10-30T14:05:12","is_me":true}]}
            """;

    /** Uses the same staff permission as the complete bid history. */
    private final PermissionEvaluator permissions;

    /** Canonical identity header configuration of the authz starter. */
    private final AuthzProperties authzProperties;

    /** Service performing the authorized ranking read. */
    private final AuctionRankingService rankingService;

    /**
     * Reads the ranking of one auction of a course.
     *
     * @param courseId       cohort the auction must belong to
     * @param auctionId      auction identifier
     * @param userId         gateway identity of the caller
     * @param organizationId organization of the caller, from the gateway
     * @param authentication resolved gateway authorities
     * @return the ranking under the visibility rules of the viewer
     */
    @Operation(summary = "Read the ranking of an auction of a course",
            description = "Una fila por alumno con su oferta confirmada vigente (no incluye ofertas retiradas ni "
                    + "reemplazadas), de mayor a menor monto. Los empates sin resolver comparten puesto; el cierre "
                    + "sortea el ganador, que ocupa el primer puesto una vez resuelto, incluso en empate. "
                    + "Es una excepción acotada a la privacidad del "
                    + "detalle: un estudiante inscripto ve las ofertas de los demás solo en una subasta VISIBLE "
                    + "fuera de su fase final ciega (y una vez concluida), con nombre y inicial del apellido y sin "
                    + "identificadores; ve su puesto (my_position), y missing_to_lead son las monedas que le "
                    + "faltan para quedar primero, incremento mínimo incluido (null si ya lidera o fuera de OPEN). "
                    + "En una subasta "
                    + "BLIND, y en la fase final ciega de una visible, un estudiante recibe solo su propia fila "
                    + "(sin puesto) y total_bidders, my_position y missing_to_lead son null; el mejor monto "
                    + "congelado de esa fase sigue en el listado y el detalle. El staff del curso y ADMIN ven "
                    + "el ranking completo con nombre completo en toda subasta y fase, como ya ven los montos en "
                    + "el historial de ofertas; requieren además market.auction-management.read. Para ellos my_* es null. "
                    + "Una subasta que nunca se abrió responde "
                    + "404 a un estudiante. Máximo 100 filas. Consultar no modifica la subasta.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "The ranking",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = AuctionRankingDto.class),
                            examples = {
                                    @ExampleObject(name = "visible", value = RANKING_EXAMPLE),
                                    @ExampleObject(name = "blind", value = BLIND_EXAMPLE)
                            })),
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
    @GetMapping(path = "/{auctionId}/ranking", produces = MediaType.APPLICATION_JSON_VALUE)
    @RequirePermission(value = MarketPermissions.AUCTION_READ, legacyRoles = {"STUDENT", "PROFESSOR", "GESTOR", "ADMIN"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    public ResponseEntity<AuctionRankingDto> ranking(@PathVariable String courseId, @PathVariable UUID auctionId,
            @RequestHeader(IdentityHeaders.USER_ID) String userId, @CallerOrganization UUID organizationId,
            Authentication authentication) {
        Set<UserRole> roles = UserRole.fromAuthorities(authentication.getAuthorities());
        if (roles.contains(UserRole.ADMIN) || !roles.contains(UserRole.STUDENT)) {
            permissions.require(AuthzIdentity.current(authzProperties.getHeaders()),
                    MarketPermissions.AUCTION_MANAGEMENT_READ, new String[]{"PROFESSOR", "GESTOR", "ADMIN"});
        }
        return ResponseEntity.ok(rankingService.ranking(organizationId, courseId, auctionId, userId, roles));
    }
}
