package ar.edu.utn.frc.tup.p4.platform.stubs.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** @param alumnoId student identifier
 * @param desafioId challenge identifier
 * @param cursoId course identifier
 */
public record AttemptOpeningRequest(
        @JsonProperty("alumno_id")
        @NotNull
        UUID alumnoId,
        @JsonProperty("desafio_id")
        @NotNull
        UUID desafioId,
        @JsonProperty("curso_id")
        @NotNull
        UUID cursoId) {
}
