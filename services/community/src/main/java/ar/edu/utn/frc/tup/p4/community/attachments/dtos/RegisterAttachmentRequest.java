package ar.edu.utn.frc.tup.p4.community.attachments.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;

/**
 * Confirmacion de que el archivo ya se subio.
 *
 * @param uploadId identificador recibido al pedir la URL de subida
 * @param filename nombre original del archivo, el mismo que se declaro
 */
public record RegisterAttachmentRequest(
        @JsonProperty("upload_id") @NotNull UUID uploadId,
        @JsonProperty("filename")
        @NotBlank @Pattern(regexp = "[^/\\\\\\p{Cntrl}]{1,255}", message = "filename must be a plain file name")
        String filename
) {
}
