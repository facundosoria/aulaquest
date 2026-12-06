package ar.edu.utn.frc.tup.p4.community.attachments.controllers;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import ar.edu.utn.frc.tup.p4.community.attachments.dtos.AttachmentResponse;
import ar.edu.utn.frc.tup.p4.community.attachments.dtos.RegisterAttachmentRequest;
import ar.edu.utn.frc.tup.p4.community.attachments.dtos.UploadUrlRequest;
import ar.edu.utn.frc.tup.p4.community.attachments.dtos.UploadUrlResponse;
import ar.edu.utn.frc.tup.p4.community.attachments.services.AttachmentUploadService;
import ar.edu.utn.frc.tup.p4.community.shared.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.community.shared.security.UserIdentity;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Subida de adjuntos de un comentario, en dos pasos.
 */
@RestController
@RequestMapping("${app.api.private-path:/api/community}/comments/{commentId}/attachments")
@Tag(name = "Attachments", description = "Endpoints de subida de adjuntos de comentarios")
@SuppressWarnings("PMD.CommentSize")
public class CommentAttachmentController {

    /** Servicio de subida de adjuntos. */
    private final AttachmentUploadService uploadService;

    /**
     * Construye el controlador.
     *
     * @param pUploadService servicio de subida de adjuntos
     */
    public CommentAttachmentController(final AttachmentUploadService pUploadService) {
        this.uploadService = pUploadService;
    }

    /**
     * Entrega una URL firmada para subir el archivo directo al almacenamiento.
     *
     * @param commentId comentario al que se adjunta
     * @param request nombre, tipo y tamano del archivo
     * @param principal identidad del usuario autenticado
     * @return URL de subida, upload_id y vencimiento
     */
    @PostMapping("/upload-url")
    @RequirePermission(value = "community.post.write")
    @Operation(summary = "Pedir la URL firmada para subir un adjunto a un comentario")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "URL de subida generada"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "No es el autor del comentario"),
            @ApiResponse(responseCode = "404", description = "Comentario no encontrado"),
            @ApiResponse(responseCode = "409", description = "Publicacion bloqueada, foro archivado o comunidad en solo lectura"),
            @ApiResponse(responseCode = "413", description = "El adjunto supera los 5 MB"),
            @ApiResponse(responseCode = "415", description = "Extension no admitida"),
            @ApiResponse(responseCode = "422", description = "Parametros invalidos"),
            @ApiResponse(responseCode = "503", description = "Almacenamiento no disponible")
    })
    public ResponseEntity<UploadUrlResponse> uploadUrl(
            @PathVariable final UUID commentId,
            @Valid @RequestBody final UploadUrlRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.ok(uploadService.createCommentUploadUrl(commentId, request, UserIdentity.from(principal)));
    }

    /**
     * Confirma una subida: verifica el objeto, lo promueve y registra el adjunto en el comentario.
     *
     * @param commentId comentario al que se adjunta
     * @param request upload_id y nombre del archivo
     * @param principal identidad del usuario autenticado
     * @return el adjunto registrado
     */
    @PostMapping
    @RequirePermission(value = "community.post.write")
    @Operation(summary = "Registrar un adjunto ya subido en un comentario")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Adjunto registrado"),
            @ApiResponse(responseCode = "401", description = "No autenticado"),
            @ApiResponse(responseCode = "403", description = "No es el autor del comentario"),
            @ApiResponse(responseCode = "404", description = "Comentario no encontrado"),
            @ApiResponse(responseCode = "409", description = "Publicacion bloqueada, "
                    + "foro archivado, comunidad en solo lectura o archivo no subido"),
            @ApiResponse(responseCode = "413", description = "El adjunto esta vacio o supera los 5 MB"),
            @ApiResponse(responseCode = "415", description = "Extension no admitida"),
            @ApiResponse(responseCode = "422", description = "Parametros invalidos"),
            @ApiResponse(responseCode = "503", description = "Almacenamiento no disponible")
    })
    public ResponseEntity<AttachmentResponse> register(
            @PathVariable final UUID commentId,
            @Valid @RequestBody final RegisterAttachmentRequest request,
            @AuthenticationPrincipal final GatewayPrincipal principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(uploadService.registerComment(commentId, request, UserIdentity.from(principal)));
    }
}
