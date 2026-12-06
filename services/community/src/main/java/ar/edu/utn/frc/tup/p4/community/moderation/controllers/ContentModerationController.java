package ar.edu.utn.frc.tup.p4.community.moderation.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentModerationService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller applying moderation actions (hide and restore) to posts,
 * answers and comments. Only moderators holding {@code HIDE_CONTENT} on the
 * cohort reach the service; every action is audited.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Moderation", description = "Endpoints de reportes y moderacion de contenido")
public class ContentModerationController {

    /** Content moderation service. */
    private final ContentModerationService contentModerationService;

    /**
     * Constructs the controller with its domain service.
     *
     * @param pContentModerationService content moderation service
     */
    public ContentModerationController(final ContentModerationService pContentModerationService) {
        this.contentModerationService = pContentModerationService;
    }

    /**
     * Hides or restores a question of a cohort.
     *
     * @param postId identifier of the question to moderate
     * @param request action, reason and optional linked report
     * @param principal authenticated user principal
     * @return the moderated question and the action outcome
     */
    @PostMapping("/posts/{postId}/moderation")
    @RequirePermission(value = "community.content.hide")
    @Operation(summary = "Ocultar o restaurar una publicacion")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Accion aplicada sobre la publicacion"),
            @ApiResponse(responseCode = "400", description = "Peticion mal formada"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin permiso para ocultar contenido"),
            @ApiResponse(responseCode = "404", description = "Publicacion o reporte no encontrado"),
            @ApiResponse(responseCode = "409", description = "Estado inconsistente o comunidad de solo lectura"),
            @ApiResponse(responseCode = "422", description = "Cuerpo de solicitud invalido")
    })
    public ResponseEntity<ModerationActionResponse> moderatePost(
            @PathVariable final UUID postId,
            @Valid @RequestBody final ModerationActionRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(
                contentModerationService.moderate(ReportTargetType.POST, postId, request, principal));
    }

    /**
     * Hides or restores an answer of a cohort.
     *
     * @param answerId identifier of the answer to moderate
     * @param request action, reason and optional linked report
     * @param principal authenticated user principal
     * @return the moderated answer and the action outcome
     */
    @PostMapping("/answers/{answerId}/moderation")
    @RequirePermission(value = "community.content.hide")
    @Operation(summary = "Ocultar o restaurar una respuesta")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Accion aplicada sobre la respuesta"),
            @ApiResponse(responseCode = "400", description = "Peticion mal formada"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin permiso para ocultar contenido"),
            @ApiResponse(responseCode = "404", description = "Respuesta, publicacion o reporte no encontrado"),
            @ApiResponse(responseCode = "409", description = "Estado inconsistente o comunidad de solo lectura"),
            @ApiResponse(responseCode = "422", description = "Cuerpo de solicitud invalido")
    })
    public ResponseEntity<ModerationActionResponse> moderateAnswer(
            @PathVariable final UUID answerId,
            @Valid @RequestBody final ModerationActionRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(
                contentModerationService.moderate(ReportTargetType.ANSWER, answerId, request, principal));
    }

    /**
     * Hides or restores a comment of a cohort.
     *
     * @param commentId identifier of the comment to moderate
     * @param request action, reason and optional linked report
     * @param principal authenticated user principal
     * @return the moderated comment and the action outcome
     */
    @PostMapping("/comments/{commentId}/moderation")
    @RequirePermission(value = "community.content.hide")
    @Operation(summary = "Ocultar o restaurar un comentario")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Accion aplicada sobre el comentario"),
            @ApiResponse(responseCode = "400", description = "Peticion mal formada"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin permiso para ocultar contenido"),
            @ApiResponse(responseCode = "404", description = "Comentario o reporte no encontrado"),
            @ApiResponse(responseCode = "409", description = "Estado inconsistente o comunidad de solo lectura"),
            @ApiResponse(responseCode = "422", description = "Cuerpo de solicitud invalido")
    })
    public ResponseEntity<ModerationActionResponse> moderateComment(
            @PathVariable final UUID commentId,
            @Valid @RequestBody final ModerationActionRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(
                contentModerationService.moderate(ReportTargetType.COMMENT, commentId, request, principal));
    }
}
