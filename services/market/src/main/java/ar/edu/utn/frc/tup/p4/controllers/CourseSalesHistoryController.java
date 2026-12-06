package ar.edu.utn.frc.tup.p4.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.configs.CallerOrganization;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.configs.MarketPermissions;
import ar.edu.utn.frc.tup.p4.configs.OpenApiExamples;
import ar.edu.utn.frc.tup.p4.configs.ServiceCallerGuard;
import ar.edu.utn.frc.tup.p4.dtos.common.ErrorApi;
import ar.edu.utn.frc.tup.p4.dtos.sales.CourseSalesHistoryDto;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.impl.CourseSalesHistoryService;
import ar.edu.utn.frc.tup.p4.services.impl.CourseSalesHistoryService.SalesHistoryFilter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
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

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Controller exposing the purchase history of a course marketplace, so the
 * professor can see who bought what, filtered by person and by item.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/market}/courses/{courseId}/sales/history")
@RequiredArgsConstructor
@Tag(name = "Course Sales Summary", description = "Sales summary of a course marketplace for its professor")
public class CourseSalesHistoryController {

    /** Example of one page of the history. */
    private static final String HISTORY_EXAMPLE = """
            {"content":[{"order_id":123,"order_ref":"9d1c6b1e-2f7a-4c55-8a8e-3c2f1b0d9e77",\
            "student_id":"u-123","display_name":"Ana Pérez","order_kind":"DIRECT","offer_id":5,\
            "chest_id":null,"item_name":"Poción duplicadora de monedas","item_type":"BOOST_COINS",\
            "units":1,"coins_spent":50.00,"purchased_at":"2026-10-30T14:05:12"}],\
            "page":{"size":20,"number":0,"total_elements":1,"total_pages":1},\
            "totals":{"orders":1,"units":1,"coins_spent":50.00},\
            "facets":{"students":[{"student_id":"u-123","display_name":"Ana Pérez","orders":1,"units":1,\
            "coins_spent":50.00}],"items":[{"order_kind":"DIRECT","offer_id":5,"chest_id":null,\
            "item_name":"Poción duplicadora de monedas","orders":1,"units":1,"coins_spent":50.00}]}}
            """;

    /** Service building the history. */
    private final CourseSalesHistoryService historyService;

    /**
     * Lists the confirmed purchases of a course, one page at a time.
     *
     * @param courseId course cohort identifier
     * @param studentId only this buyer, optional
     * @param offerId only this direct offer, optional
     * @param chestId only this chest, optional
     * @param from first day of the period (inclusive), optional
     * @param to last day of the period (inclusive), optional
     * @param sort ordering of the page
     * @param page zero-based page index
     * @param size page size, clamped to the maximum
     * @param orderRefs only these orders, repeatable, optional (issue #437)
     * @param userId requesting user ID from Gateway
     * @param organizationId organization of the caller, from the gateway
     * @param authentication gateway principal; its authorities are the roles
     * @return one page of purchases with the totals and facets of the filtered set
     */
    @Operation(
            summary = "Historial de compras del mercado de un curso",
            description = "Una fila por compra confirmada (directa o de cofre) del curso en el período, con el "
                    + "mismo conjunto de órdenes, período y zona horaria que el resumen de ventas más las compras "
                    + "de cofres. Filtros opcionales por alumno, oferta o cofre. 'totals' y 'facets' se calculan "
                    + "sobre todo el conjunto filtrado: facets.students ignora el filtro de alumno y facets.items "
                    + "ignora los de oferta y cofre. order_ref (repetible, hasta 100) limita el conjunto base a "
                    + "esas órdenes, así que la página, 'totals' y 'facets' solo las ven a ellas; las que no son "
                    + "compras confirmadas del curso en el período no aparecen. Un docente solo consulta los cursos "
                    + "que dicta; ADMIN y GESTOR consultan cualquiera.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Página del historial",
                    content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @Schema(implementation = CourseSalesHistoryDto.class),
                            examples = @ExampleObject(value = HISTORY_EXAMPLE))),
            @ApiResponse(responseCode = "400", description = "Fecha inválida, 'from' posterior a 'to', orden "
                    + "desconocido, página negativa, tamaño < 1, un order_ref no es un UUID, más de 100 order_ref "
                    + "distintos o falta la cabecera X-User-Id",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.BAD_REQUEST_400,
                                    ref = OpenApiExamples.BAD_REQUEST_400_REF))),
            @ApiResponse(responseCode = "401", description = "La petición no trae identidad validada por el Gateway",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.UNAUTHORIZED_401,
                                    ref = OpenApiExamples.UNAUTHORIZED_401_REF))),
            @ApiResponse(responseCode = "403", description = "El usuario no dicta el curso, no tiene rol de docente, "
                    + "o el Mercado del curso no está habilitado",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = {
                                    @ExampleObject(name = OpenApiExamples.FORBIDDEN_403,
                                            ref = OpenApiExamples.FORBIDDEN_403_REF),
                                    @ExampleObject(name = "Mercado deshabilitado",
                                            ref = OpenApiExamples.COURSE_MARKET_DISABLED_403_REF)
                            })),
            @ApiResponse(responseCode = "503", description = "El servicio de cursos no está disponible",
                    content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                            schema = @Schema(implementation = ErrorApi.class),
                            examples = @ExampleObject(name = OpenApiExamples.SERVICE_UNAVAILABLE_503,
                                    ref = OpenApiExamples.SERVICE_UNAVAILABLE_503_REF)))
    })
    @RequirePermission(value = MarketPermissions.SALES_READ, legacyRoles = {"PROFESSOR", "ADMIN", "GESTOR"})
    @PreAuthorize(ServiceCallerGuard.PERSONS_ONLY)
    @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CourseSalesHistoryDto> getSalesHistory(
            @Parameter(description = "Identificador de la cohorte", required = true, example = "COURSE_PROG4_2026")
            @PathVariable String courseId,
            @Parameter(description = "Solo las compras de este alumno", example = "u-123")
            @RequestParam(name = "student_id", required = false) String studentId,
            @Parameter(description = "Solo las compras directas de esta oferta", example = "5")
            @RequestParam(name = "offer_id", required = false) Long offerId,
            @Parameter(description = "Solo las compras de este cofre", example = "7")
            @RequestParam(name = "chest_id", required = false) Long chestId,
            @Parameter(description = "Primer día del período (inclusive)", example = "2026-09-01")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @Parameter(description = "Último día del período (inclusive)", example = "2026-09-30")
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "Orden: purchased_at,desc (por defecto), purchased_at,asc, coins_spent,desc "
                    + "o coins_spent,asc",
                    schema = @Schema(allowableValues = {"purchased_at,desc", "purchased_at,asc", "coins_spent,desc",
                            "coins_spent,asc"}, defaultValue = "purchased_at,desc"))
            @RequestParam(required = false) String sort,
            @Parameter(description = "Página, desde 0", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Tamaño de página, hasta 100", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "Solo estas órdenes, por su referencia canónica UUID; repetible "
                    + "(order_ref=a&order_ref=b) o separado por comas en un solo order_ref (no ambas formas a "
                    + "la vez), hasta 100 valores distintos",
                    example = "9d1c6b1e-2f7a-4c55-8a8e-3c2f1b0d9e77")
            @RequestParam(name = "order_ref", required = false) List<UUID> orderRefs,
            @Parameter(description = "ID del usuario desde el Gateway", required = true, example = "201")
            @RequestHeader(IdentityHeaders.USER_ID) String userId,
            @CallerOrganization UUID organizationId,
            Authentication authentication) {
        String student = studentId == null || studentId.isBlank() ? null : studentId;
        return ResponseEntity.ok(historyService.history(organizationId, courseId,
                new SalesHistoryFilter(student, offerId, chestId, from, to, sort, page, size, orderRefs), userId,
                UserRole.fromAuthorities(authentication.getAuthorities())));
    }
}
