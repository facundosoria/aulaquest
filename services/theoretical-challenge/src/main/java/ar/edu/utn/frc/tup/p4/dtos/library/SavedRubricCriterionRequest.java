package ar.edu.utn.frc.tup.p4.dtos.library;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * D24 T-R4 - Un criterio de una rubrica para guardar. Las reglas las aplica la rubrica entera
 * ({@code SavedRubricCriteria}), igual que en la pregunta.
 *
 * <p>Sin {@code saved_criterion_id}, el criterio se guarda tambien suelto en la biblioteca: al editar una rubrica,
 * el front reenvia el {@code saved_criterion_id} y la {@code saved_criterion_version} que le devolvio la rubrica,
 * o cada edicion guarda los criterios sueltos otra vez. Con {@code saved_criterion_id}, la rubrica usa ese
 * criterio: su version vigente si el texto es el mismo, o una version nueva si cambio. Si el texto cambio sobre
 * una version que ya no es la vigente, es 409: otro docente edito el criterio despues.</p>
 *
 * @param savedCriterionId      el criterio guardado que usa, o {@code null} para uno nuevo
 * @param savedCriterionVersion la version de la que partio, obligatoria con {@code saved_criterion_id}
 * @param key                   la clave del criterio
 * @param name                  el nombre visible
 * @param description           que mira el criterio
 * @param weight                su peso, mayor que 0 y hasta 100, con hasta 2 decimales
 */
@Schema(description = "D24 T-R4: criterio de una rubrica guardada")
public record SavedRubricCriterionRequest(
        @Schema(description = "Criterio guardado que usa; sin el, se guarda tambien como criterio suelto. Al editar "
                + "una rubrica, reenviar el que devolvio, o se vuelve a guardar suelto", nullable = true)
        @JsonProperty("saved_criterion_id") UUID savedCriterionId,
        @Schema(description = "Version del criterio guardado de la que partio; obligatoria con saved_criterion_id. "
                + "Si el texto cambio y no es la vigente, 409 library.criterion.version_stale", nullable = true,
                example = "1")
        @JsonProperty("saved_criterion_version") Integer savedCriterionVersion,
        @Schema(description = "Clave del criterio: minusculas, digitos y _, de 1 a 40", example = "concepto")
        String key,
        @Schema(description = "Nombre visible, hasta 100 caracteres", example = "Concepto") String name,
        @Schema(description = "Que mira el criterio, hasta 1000 caracteres") String description,
        @Schema(description = "Peso sobre 100, mayor que 0, hasta 2 decimales; los de la rubrica suman 100",
                example = "60")
        BigDecimal weight) {

    /**
     * Sin textos: son criterio del docente y no van a los logs.
     *
     * @return una representacion sin textos
     */
    @Override
    public String toString() {
        return "SavedRubricCriterionRequest[savedCriterionId=" + savedCriterionId + ", savedCriterionVersion="
                + savedCriterionVersion + ", weight=" + weight + ", textos=omitidos]";
    }
}
