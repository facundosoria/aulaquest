package ar.edu.utn.frc.tup.p4.community.moderation.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ContentRevisionListRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ContentRevisionPageResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentRevisionService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller that exposes the version history of the content of a cohort.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Moderation", description = "Endpoints de reportes y moderacion de contenido")
@SuppressWarnings("PMD.CommentSize")
public class ContentRevisionController {

    /** Revision history service. */
    private final ContentRevisionService revisionService;

    /**
     * Constructs the controller with its domain service.
     *
     * @param pRevisionService revision history service
     */
    public ContentRevisionController(final ContentRevisionService pRevisionService) {
        this.revisionService = pRevisionService;
    }

    /**
     * Lists one page of the earlier versions of a post, answer or comment.
     *
     * @param cohortId identifier of the cohort the content belongs to
     * @param request which content and the page
     * @param principal authenticated user principal
     * @return the page of revisions, newest first, with the total
     */
    @GetMapping("/cohorts/{cohortId}/content-revisions")
    @RequirePermission(value = "community.audit.read")
    @Operation(summary = "Consultar las versiones anteriores de un contenido de la cohorte")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Pagina de revisiones con el total"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin permiso para ver el historial"),
            @ApiResponse(responseCode = "404", description = "Comunidad no encontrada"),
            @ApiResponse(responseCode = "422", description = "Parametros invalidos")
    })
    public ResponseEntity<ContentRevisionPageResponse> listRevisions(
            @PathVariable final UUID cohortId,
            @Valid @ParameterObject final ContentRevisionListRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(revisionService.list(cohortId, request, principal));
    }
}
