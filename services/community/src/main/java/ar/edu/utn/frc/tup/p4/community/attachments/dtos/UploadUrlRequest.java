package ar.edu.utn.frc.tup.p4.community.attachments.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * Pedido de una URL de subida para un adjunto.
 *
 * @param filename nombre original del archivo, sin rutas
 * @param contentType tipo MIME que enviara el navegador
 * @param size tamano del archivo en bytes
 */
public record UploadUrlRequest(
        @JsonProperty("filename")
        @NotBlank @Pattern(regexp = "[^/\\\\\\p{Cntrl}]{1,255}", message = "filename must be a plain file name")
        String filename,
        @JsonProperty("content_type")
        @NotBlank @Pattern(regexp = "[\\w.+-]{1,60}/[\\w.+-]{1,60}", message = "content_type must be a MIME type")
        String contentType,
        @JsonProperty("size") @NotNull @Positive Long size
) {
}
