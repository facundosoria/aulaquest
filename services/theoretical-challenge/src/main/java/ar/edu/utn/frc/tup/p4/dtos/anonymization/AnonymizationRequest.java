package ar.edu.utn.frc.tup.p4.dtos.anonymization;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * El lote de alumnos que el ADMIN quiere anonimizar (HU19).
 *
 * <p>Los identificadores viajan en el cuerpo y no se guardan en ningun lado: ni en
 * {@code anonymization_run} ni en los logs (D12). {@code RequestLogFilter} registra metodo, ruta,
 * estado y quien llama, nunca el cuerpo, y el servicio solo loguea conteos. Una segunda ejecucion
 * con los mismos ids no encuentra nada que cambiar, porque esos ids ya no estan en la base: asi la
 * re-ejecucion da 0 filas sin necesitar una lista de "ya procesados", que seria otra forma de
 * guardar el vinculo.</p>
 *
 * <p>Quien ejecuta no viaja en el cuerpo: es el ADMIN que trae el gateway (AGENTS.md §6.3).</p>
 *
 * @param studentIds los identificadores de los alumnos a anonimizar; los repetidos cuentan una vez
 */
@Schema(description = "Lote de alumnos a anonimizar")
public record AnonymizationRequest(

        @ArraySchema(
                arraySchema = @Schema(description = "Identificadores de los alumnos, tal como los manda el motor "
                        + "al abrir el intento. No se guardan ni se loguean"),
                schema = @Schema(example = "3fa85f64-5717-4562-b3fc-2c963f66afa6"))
        @JsonProperty("student_ids")
        @NotEmpty(message = "student_ids no puede estar vacio")
        List<@NotBlank(message = "student_ids no admite identificadores vacios")
            @Size(max = STUDENT_ID_MAX_LENGTH, message = "student_ids admite identificadores de hasta 255 caracteres")
            String> studentIds) {

    /** El largo de {@code draft_attempt.student_id}: un id mas largo no puede estar en la base. */
    private static final int STUDENT_ID_MAX_LENGTH = 255;
}
