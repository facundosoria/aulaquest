package ar.edu.utn.frc.tup.p4.dtos.attempts;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/**
 * HU68 CA1 - Lectura de respaldo del motor, con los mismos nombres que el G05.
 *
 * @param challengeId   el desafio
 * @param contentExists si ya tiene contenido teorico
 */
@Schema(description = "Si el desafio ya tiene contenido (respaldo de THEORETICAL_CONTENT_PERSISTED)")
public record ContentExistsResponse(@JsonProperty("challenge_id") UUID challengeId,
                                    @JsonProperty("content_exists") boolean contentExists) {
}
