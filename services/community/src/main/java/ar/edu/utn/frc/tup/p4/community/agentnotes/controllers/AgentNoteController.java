package ar.edu.utn.frc.tup.p4.community.agentnotes.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.agentnotes.dtos.AgentNoteListResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.domain.ReportTargetType;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionRequest;
import ar.edu.utn.frc.tup.p4.community.moderation.dtos.ModerationActionResponse;
import ar.edu.utn.frc.tup.p4.community.moderation.services.ContentModerationService;
import ar.edu.utn.frc.tup.p4.community.posts.services.PostService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for the agent notes of a thread (D19): reads them on their
 * own, so the front can poll a pending note without loading the whole thread,
 * and hides or restores them like any other moderated content.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}")
@Tag(name = "Agent notes", description = "Notas del agente (@agente) en los hilos")
@SuppressWarnings("PMD.CommentSize")
public class AgentNoteController {

    /** Post service, owner of the thread permissions and masking. */
    private final PostService postService;

    /** Content moderation service, shared with posts, answers and comments. */
    private final ContentModerationService contentModerationService;

    /**
     * Constructs the controller.
     *
     * @param pPostService post service
     * @param pContentModerationService content moderation service
     */
    public AgentNoteController(final PostService pPostService,
                               final ContentModerationService pContentModerationService) {
        this.postService = pPostService;
        this.contentModerationService = pContentModerationService;
    }

    /**
     * Lists the agent notes of a thread, with the permissions
     * and masking of the thread detail.
     *
     * @param postId identifier of the post
     * @param principal authenticated user principal
     * @return agent notes of the thread, oldest first
     */
    @GetMapping("/posts/{postId}/agent-notes")
    @RequirePermission(value = "community.post.read")
    @Operation(operationId = "listAgentNotes", summary = "Listar las notas del agente de un hilo")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Notas del agente del hilo"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "404", description = "Publicacion no encontrada o no visible")
    })
    public ResponseEntity<AgentNoteListResponse> listAgentNotes(
            @PathVariable final UUID postId,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(postService.getAgentNotes(postId, UserIdentity.from(principal)));
    }

    /**
     * Hides or restores an agent note. The note has no author, so nobody is notified.
     *
     * @param noteId identifier of the agent note to moderate
     * @param request action, reason and optional linked report
     * @param principal authenticated user principal
     * @return the moderated note and the action outcome
     */
    @PostMapping("/agent-notes/{noteId}/moderation")
    @RequirePermission(value = "community.content.hide")
    @Operation(operationId = "moderateAgentNote", summary = "Ocultar o restaurar una nota del agente")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Accion aplicada sobre la nota del agente"),
            @ApiResponse(responseCode = "400", description = "Peticion mal formada"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Rol sin permiso para ocultar contenido"),
            @ApiResponse(responseCode = "404", description = "Nota, publicacion o reporte no encontrado"),
            @ApiResponse(responseCode = "409", description = "Estado inconsistente o comunidad de solo lectura"),
            @ApiResponse(responseCode = "422", description = "Cuerpo de solicitud invalido")
    })
    public ResponseEntity<ModerationActionResponse> moderateAgentNote(
            @PathVariable final UUID noteId,
            @Valid @RequestBody final ModerationActionRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(
                contentModerationService.moderate(ReportTargetType.AGENT_NOTE, noteId, request, principal));
    }
}
