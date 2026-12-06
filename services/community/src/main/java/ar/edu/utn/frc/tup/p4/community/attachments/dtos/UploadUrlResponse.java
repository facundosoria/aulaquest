package ar.edu.utn.frc.tup.p4.community.attachments.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * URL firmada para subir el archivo directo al almacenamiento.
 *
 * @param uploadId identificador a enviar al confirmar la subida
 * @param uploadUrl URL de subida (PUT), sin cabecera Authorization
 * @param contentType tipo MIME exacto que debe llevar el PUT
 * @param requiredHeaders cabeceras HTTP requeridas al subir por PUT
 * @param expiresAt instante en que vence la firma
 */
@SuppressWarnings("PMD.CommentSize")
public record UploadUrlResponse(
        @JsonProperty("upload_id") UUID uploadId,
        @JsonProperty("upload_url") String uploadUrl,
        @JsonProperty("content_type") String contentType,
        @JsonProperty("required_headers") Map<String, String> requiredHeaders,
        @JsonProperty("expires_at") Instant expiresAt
) {

    /**
     * Constructor de conveniencia sin cabeceras requeridas explicitas.
     *
     * @param pUploadId identificador de la subida
     * @param pUploadUrl URL prefirmada
     * @param pContentType tipo MIME del archivo
     * @param pExpiresAt fecha y hora de expiracion
     */
    public UploadUrlResponse(final UUID pUploadId, final String pUploadUrl,
                             final String pContentType, final Instant pExpiresAt) {
        this(pUploadId, pUploadUrl, pContentType,
                pContentType == null ? Map.of() : Map.of("Content-Type", pContentType), pExpiresAt);
    }
}
