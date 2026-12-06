package ar.edu.utn.frc.tup.p4.community.attachments.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.attachments.dtos.DownloadUrlResponseDto;
import ar.edu.utn.frc.tup.p4.community.attachments.services.AttachmentService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Controlador REST para operaciones sobre adjuntos de la comunidad.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}/attachments")
@Tag(name = "Attachments", description = "Endpoints de descarga y borrado de adjuntos")
public class AttachmentController {

    /** Servicio de dominio para gestión de adjuntos. */
    private final AttachmentService attachmentService;

    /**
     * Constructor con inyeccion de dependencias.
     *
     * @param pAttachmentService servicio de adjuntos
     */
    public AttachmentController(AttachmentService pAttachmentService) {
        this.attachmentService = pAttachmentService;
    }

    /**
     * Obtiene una URL prefirmada de 1 hora para descargar el adjunto.
     *
     * @param attachmentId id del adjunto a descargar
     * @param principal identidad del usuario autenticado
     * @return DTO con la URL y timestamp de expiracion
     */
    @GetMapping("/{attachmentId}/download-url")
    @RequirePermission(value = "community.post.read", sensitive = true)
    @Operation(summary = "Obtener URL de descarga prefirmada")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "URL firmada generada"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "404", description = "Adjunto no encontrado o no visible")
    })
    public ResponseEntity<DownloadUrlResponseDto> getDownloadUrl(
            @PathVariable UUID attachmentId,
            @AuthenticationPrincipal GatewayPrincipal principal) {
        DownloadUrlResponseDto response = attachmentService.getDownloadUrl(
                attachmentId, UserIdentity.from(principal));
        return ResponseEntity.ok(response);
    }

    /**
     * Elimina el adjunto del bucket de Garage y de la base de datos.
     *
     * @param attachmentId id del adjunto a eliminar
     * @param principal identidad del usuario autenticado
     * @return respuesta vacia con codigo 204 No Content
     */
    @DeleteMapping("/{attachmentId}")
    @RequirePermission(value = "community.post.write")
    @Operation(summary = "Eliminar un archivo adjunto")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "Adjunto eliminado"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "Acceso denegado, no es el autor"),
            @ApiResponse(responseCode = "404", description = "Adjunto no encontrado"),
            @ApiResponse(responseCode = "409", description = "Foro archivado o comunidad en solo lectura")
    })
    public ResponseEntity<Void> deleteAttachment(
            @PathVariable UUID attachmentId,
            @AuthenticationPrincipal GatewayPrincipal principal) {
        attachmentService.deleteAttachment(attachmentId, UserIdentity.from(principal));
        return ResponseEntity.noContent().build();
    }
}
