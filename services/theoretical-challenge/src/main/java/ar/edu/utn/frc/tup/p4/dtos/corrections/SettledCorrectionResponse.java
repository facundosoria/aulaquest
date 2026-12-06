package ar.edu.utn.frc.tup.p4.dtos.corrections;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Lo que devuelve una correccion asentada (HU36-CA2).
 *
 * <p>No trae la nota del desafio: solo dice si con esta correccion quedo calculada, que es lo que
 * el profesor necesita para saber si todavia le quedan abiertas en esa entrega. Tampoco trae nada
 * del alumno (HU56).</p>
 *
 * @param correctionId    la respuesta corregida
 * @param pointsObtained  la nota asentada, con 2 decimales
 * @param challengeGraded {@code true} si era la ultima abierta de la entrega y su nota ya se calculo
 */
@Schema(description = "La correccion asentada")
public record SettledCorrectionResponse(

        @Schema(description = "Identificador de la respuesta corregida")
        @JsonProperty("correction_id")
        UUID correctionId,

        @Schema(description = "Nota asentada", example = "17.50")
        @JsonProperty("points_obtained")
        BigDecimal pointsObtained,

        @Schema(description = "Si con esta correccion quedo calculada la nota del desafio")
        @JsonProperty("challenge_graded")
        boolean challengeGraded) {
}
