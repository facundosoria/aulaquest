package ar.edu.utn.frc.tup.p4.community.attachments.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;

/**
 * Respuesta JSON con URL prefirmada y fecha de expiracion.
 *
 * @param url direccion de descarga firmada
 * @param expiresAt fecha y hora de expiracion en formato ISO-8601
 */
public record DownloadUrlResponseDto(
        @JsonProperty("url") String url,
        @JsonProperty("expires_at") Instant expiresAt
) {
}
