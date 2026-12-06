package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * Parámetros efectivos de desafío que Roadmap entrega al Motor en el gate.
 * Los valores {@code null} viajan explícitos: el nodo no tiene override y la
 * decisión vuelve a la versión anclada del desafío en Motor.
 *
 * <p>Cada override del nodo gana sobre el desafío fijado, pero nunca sobre los
 * límites de la cohorte ni sobre las claves PAR: el tope PAR-13 de reintentos se
 * aplica después del override y el XP base sigue saliendo de PAR-01. La excepción de un
 * alumno reemplaza {@code allowedRetries} sin acotarlo aquí: el Motor aplica PAR-13 al abrir.</p>
 *
 * <p>El override de ítems del nodo es {@code allowedItemTypes}: se intersecta con
 * los efectos de la versión anclada, así que sólo puede restringirlos y nunca
 * habilitar uno que la versión no permita, salvo que {@code items_allowed} sea {@code true}:
 * entonces la lista del nodo reemplaza a la de la versión.</p>
 *
 * <p>No incluye XP, monedas, fechas ni comisiones: el XP base sale de PAR-01 y
 * el resto pertenece a Motor, Accounting y Courses.</p>
 *
 * @param allowedRetries intentos permitidos; {@code null} = sin override ni tope conocido
 * @param timeLimitMinutes tiempo límite en minutos; {@code null} = sin override
 * @param allowedItemTypes override de ítems del nodo: se intersecta con los efectos
 *        de la versión anclada del desafío, así que sólo restringe y nunca habilita uno
 *        que la versión no permita; {@code []} = ningún ítem, {@code null} = sin override
 * @param isExam {@code true} si el nodo es de tipo examen ({@code NodeType.EXAM})
 * @param difficulty clave de dificultad de PAR-01; {@code null} = sin override
 * @param usesAi marca de IA del nodo: {@code true} la habilita, {@code false} la apaga,
 *        {@code null} = sin override y hereda la del desafío
 * @param aiRoles asistentes de IA del nodo ({@code TUTOR}, {@code CORRECTOR});
 *        {@code []} = ninguno, {@code null} = sin override y hereda los del desafío
 * @param itemsAllowed decisión explícita del nodo sobre ítems: {@code null} sin override
 *        (la lista sólo restringe), {@code false} ítems apagados, {@code true} el nodo
 *        habilita exactamente {@code allowedItemTypes}
 */
@Schema(name = "CustomChallengeParameters",
        description = "Parámetros efectivos del nodo para el Motor; null = sin override")
@SuppressWarnings("PMD.CommentSize")
public record ChallengeParameters(
        @JsonProperty("allowed_retries")
        @Schema(description = "Intentos permitidos; null = sin override ni tope conocido",
                nullable = true, example = "3") Integer allowedRetries,
        @JsonProperty("time_limit_minutes")
        @Schema(description = "Tiempo límite en minutos; null = sin override",
                nullable = true, example = "45") Integer timeLimitMinutes,
        @JsonProperty("allowed_item_types")
        @Schema(description = "Override de ítems del nodo: se intersecta con los efectos de la "
                + "versión anclada del desafío, así que sólo restringe y nunca habilita uno que la "
                + "versión no permita; [] = ningún ítem, null = sin override",
                nullable = true) List<String> allowedItemTypes,
        @JsonProperty("is_exam")
        @Schema(description = "Indica si el nodo es de tipo examen", example = "false") boolean isExam,
        @JsonProperty("difficulty")
        @Schema(description = "Clave de dificultad de PAR-01; null = sin override",
                nullable = true, example = "medium") String difficulty,
        @JsonProperty("uses_ai")
        @Schema(description = "Marca de IA del nodo; null = sin override y hereda la del desafío",
                nullable = true, example = "true") Boolean usesAi,
        @JsonProperty("ai_roles")
        @Schema(description = "Asistentes de IA del nodo; [] = ninguno, null = sin override",
                nullable = true) List<String> aiRoles,
        @JsonProperty("items_allowed")
        @Schema(description = "Decisión explícita del nodo sobre ítems: null = sin override (allowed_item_types "
                + "sólo restringe), false = ítems apagados, true = el nodo habilita exactamente allowed_item_types",
                nullable = true) Boolean itemsAllowed) {

    /**
     * Constructor sin dificultad ni overrides de IA o ítems.
     * @param retries intentos permitidos
     * @param timeLimit tiempo límite en minutos
     * @param itemTypes tipos de ítem permitidos
     * @param exam si el nodo es examen
     */
    public ChallengeParameters(Integer retries, Integer timeLimit,
                               List<String> itemTypes, boolean exam) {
        this(retries, timeLimit, itemTypes, exam, null, null, null, null);
    }

    /**
     * Constructor sin overrides de IA o ítems.
     * @param retries intentos permitidos
     * @param timeLimit tiempo límite en minutos
     * @param itemTypes tipos de ítem permitidos
     * @param exam si el nodo es examen
     * @param difficultyKey clave de dificultad de PAR-01
     */
    public ChallengeParameters(Integer retries, Integer timeLimit,
                               List<String> itemTypes, boolean exam, String difficultyKey) {
        this(retries, timeLimit, itemTypes, exam, difficultyKey, null, null, null);
    }

    /**
     * Copia los parámetros reemplazando solo los intentos permitidos, sin tope (excepción del alumno).
     * @param retries intentos del alumno; {@code null} deja el valor del nodo
     * @return los parámetros con los intentos del alumno; los demás campos quedan iguales
     */
    public ChallengeParameters withAllowedRetries(Integer retries) {
        return new ChallengeParameters(retries, timeLimitMinutes, allowedItemTypes, isExam, difficulty,
                usesAi, aiRoles, itemsAllowed);
    }
}
