package ar.edu.utn.frc.tup.p4.dtos.attempts;

import ar.edu.utn.frc.tup.p4.dtos.common.SchemaTypes;
import ar.edu.utn.frc.tup.p4.models.AttemptResultStatus;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * HU65/HU62 - Lo que el alumno ve de su intento: el estado, y si ya se corrigio, la
 * nota y el detalle por pregunta. No hay aprobado: el umbral es del motor.
 *
 * @param attemptId   el intento
 * @param status      el estado del intento (ver {@link AttemptResultStatus})
 * @param submitted   si ya se entrego (por el alumno o por vencimiento)
 * @param correction  {@code IMMEDIATE} o {@code DEFERRED}; {@code null} si sigue abierto
 * @param grade       la nota de 0 a 100 con dos decimales; {@code null} salvo cuando el estado es {@code GRADED}
 * @param submittedAt cuando se congelo, en UTC; {@code null} si sigue abierto
 * @param items       el detalle parcial en UNDER_REVIEW o completo en GRADED; puntaje null si esta pendiente
 * @param gradeScale  HU71: la escala en la que se muestran la nota y los puntajes, 10 o 100; viajan igual sobre 100
 * @param rectifiedAt HU54: cuando se rectifico la nota por ultima vez; {@code null} si no se rectifico o no hay nota
 * @param manuallyAdjusted si la ultima rectificacion fue un ajuste total del profesor; sin motivo ni profesor
 */
@Schema(description = "Estado, nota y detalle del intento propio. HU30-CA2: mientras un profesor no corrige, "
        + "status es UNDER_REVIEW y grade es null; es una respuesta normal (200), no un error ni un dato faltante")
public record AttemptResultResponse(@JsonProperty("attempt_id") UUID attemptId,
                                    @Schema(description = "OPEN: sigue abierto. DEADLINE_PASSED: vencio sin entregar y "
                                            + "todavia se puede entregar. UNDER_REVIEW: entregado, esperando la correccion "
                                            + "de un profesor (PENDING interno, HU33); grade es null. GRADED: corregido, "
                                            + "con nota. NO_ANSWERS: entregado sin respuestas, nada que corregir. "
                                            + "CORRECTION_EXPIRED (HU82): el profesor no corrigio a tiempo y el motor "
                                            + "cerro el intento sin nota; grade es null. CLOSED_BY_ENGINE (HU102): vencio "
                                            + "con on_time_limit CLOSE y el motor cerro sin entrega; ya no se puede "
                                            + "entregar. LATE_REJECTED (HU102): la entrega tardia fue rechazada por el "
                                            + "motor; grade es null")
                                    AttemptResultStatus status, boolean submitted,
                                    @Schema(types = {"string", "null"}, description = "IMMEDIATE o DEFERRED; null mientras "
                                            + "el intento sigue abierto", example = "DEFERRED")
                                    String correction,
                                    @Schema(types = {"number", "null"},
                                            description = "Nota de 0 a 100 con 2 decimales, siempre sobre 100; "
                                            + "solo con el estado GRADED. Se muestra en la escala de grade_scale. "
                                            + "HU30-CA2: null mientras no hay nota (UNDER_REVIEW, OPEN, DEADLINE_PASSED, "
                                            + "NO_ANSWERS, CORRECTION_EXPIRED); no es un error: el front muestra 'en correccion'",
                                            example = "87.55")
                                    BigDecimal grade,
                                    @Schema(types = {"string", "null"}, format = "date-time",
                                            description = "Cuando se congelo, en UTC; null mientras sigue abierto")
                                    @JsonProperty("submitted_at") Instant submittedAt,
                                    @Schema(description = "El puntaje de cada pregunta; vacio si la correccion no "
                                            + "se libera (HU74, correction_release del desafio; la nota sigue en "
                                            + "'grade')")
                                    List<AttemptResultItem> items,
                                    @Schema(description = "HU71: escala en la que el profesor carga y lee las notas, 10 o 100. "
                                            + "Solo de presentacion: "
                                            + "la nota y los puntajes se devuelven sobre 100 y el front los divide por 10",
                                            example = "10")
                                    @JsonProperty("grade_scale") int gradeScale,
                                    @Schema(types = {SchemaTypes.STRING, SchemaTypes.NULL}, format = "date-time",
                                            description = "HU54: cuando se rectifico la nota por ultima vez, en UTC. "
                                            + "Solo con el estado GRADED; null si la nota nunca cambio. El front la "
                                            + "marca como rectificada")
                                    @JsonProperty("rectified_at") Instant rectifiedAt,
                                    @Schema(description = "True si el profesor fijo la nota total a mano en la ultima "
                                            + "rectificacion. Sin motivo ni profesor: solo la marca. El front la muestra "
                                            + "como 'Nota ajustada por el profesor'")
                                    @JsonProperty("manually_adjusted") boolean manuallyAdjusted) {
}
