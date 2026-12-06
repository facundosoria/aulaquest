package com.utn.tpi.roadmap.events;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Payload único de {@code CHALLENGE_COMPLETED} y {@code CHALLENGE_ABORTED}
 * (producer {@code tema-03-challenges-service}, topic {@code challenges.events}),
 * según {@code docs/contracts/motor-desafios-evento-cierre.md}. Los dos
 * {@code event_type} comparten exactamente esta estructura; lo único que
 * cambia es si {@code result.status} viene con veredicto o en {@code null}.
 *
 * @param resources recursos que otorga o descuenta este intento
 * @param userId estudiante
 * @param courseId curso / cohorte
 * @param nodeId nodo de Roadmap desde el que se abrió el intento; {@code null} en intentos abiertos antes de este contrato
 * @param attemptId intento
 * @param challengeId desafío en el motor
 * @param challengeVersion versión con la que se resolvió
 * @param challengeType {@code NORMAL}, {@code LIVES} o {@code LLM}
 * @param contentType {@code THEORETICAL} o {@code PRACTICAL}
 * @param difficulty {@code EASY}, {@code MEDIUM} o {@code HARD}
 * @param mandatory si el desafío es obligatorio
 * @param performedByUserId quién provocó el cierre; {@code null} cuando lo cierra el sistema (EXPIRED)
 * @param performedByRole {@code STUDENT}, {@code PROFESSOR}, {@code ADMIN} o {@code SYSTEM}
 * @param result resultado del intento
 * @param ideTutorial {@code true} solo si el desafio es el tutorial del IDE; ausente en los demas
 * @param unknownFields campos desconocidos a nivel de payload
 */
@SuppressWarnings("PMD.CommentSize")
public record ChallengeClosurePayload(
        @JsonProperty("resources") @NotNull @Valid Resources resources,
        @JsonProperty("id_user") @NotNull UUID userId,
        @JsonProperty("id_course") @NotNull UUID courseId,
        @JsonProperty("id_node") UUID nodeId,
        @JsonProperty("id_attempt") UUID attemptId,
        @JsonProperty("challenge_id") @NotNull UUID challengeId,
        @JsonProperty("challenge_version") Integer challengeVersion,
        @JsonProperty("challenge_type") ChallengeType challengeType,
        @JsonProperty("content_type") MotorChallengeType contentType,
        @JsonProperty("difficulty") Difficulty difficulty,
        @JsonProperty("mandatory") Boolean mandatory,
        @JsonProperty("performed_by_user_id") UUID performedByUserId,
        @JsonProperty("performed_by_role") PerformedByRole performedByRole,
        @JsonProperty("result") @NotNull @Valid Result result,
        @JsonProperty("ide_tutorial") Boolean ideTutorial,
        @JsonAnySetter Map<String, Object> unknownFields
) {

    /** Constructor compacto para garantizar mapa no nulo. */
    public ChallengeClosurePayload {
        if (unknownFields == null) {
            unknownFields = Map.of();
        }
    }

    /**
     * Valida la presencia de los campos obligatorios que Roadmap procesa y el
     * rango de {@code resources.xp} (0 a {@link XpEventLimits#MAX_XP_PER_EVENT}).
     * {@code nodeId} y {@code attemptNumber} son nullable por contrato: no
     * se exigen. {@code resources.addLive}/{@code subtractLive} tampoco: son
     * de Accounting, Roadmap los ignora ({@code agent.md} §3.1b), así que un
     * evento no se descarta por ese campo. No es dato del contrato: se
     * excluye de Jackson.
     * @return true si los campos obligatorios están presentes y el XP es válido
     */
    @JsonIgnore
    public boolean isComplete() {
        return userId != null
                && courseId != null
                && challengeId != null
                && resources != null
                && XpEventLimits.isValid(resources.xp())
                && result != null;
    }

    /**
     * Recolecta los campos desconocidos (raíz, resources y result).
     * @return conjunto de nombres de campos desconocidos
     */
    public Set<String> allUnknownFieldNames() {
        Set<String> names = new LinkedHashSet<>();
        if (unknownFields != null) {
            names.addAll(unknownFields.keySet());
        }
        if (resources != null && resources.unknownFields() != null) {
            names.addAll(resources.unknownFields().keySet());
        }
        if (result != null && result.unknownFields() != null) {
            names.addAll(result.unknownFields().keySet());
        }
        return names;
    }

    /**
     * Recursos que otorga o descuenta el intento (calculados por el Motor,
     * congelados a los parámetros de Backoffice vigentes al abrirlo).
     *
     * @param coins monedas otorgadas (Wallet/Accounting; Roadmap no las toca, {@code agent.md} §2.2)
     * @param xp experiencia otorgada por este intento (delta, no el acumulado)
     * @param addLive true si el alumno gana una vida
     * @param subtractLive true si el alumno pierde una vida
     * @param activeItem {@code itemInstanceId} de los ítems consumidos; nunca null, {@code []} si no hubo
     * @param bonuses desglose opcional (#518): partes de {@code coins} y {@code xp} que son bono; null si no vino
     * @param unknownFields campos desconocidos dentro de resources
     */
    public record Resources(
            @JsonProperty("coins") Double coins,
            @JsonProperty("xp") Long xp,
            @JsonProperty("add_live") Boolean addLive,
            @JsonProperty("subtract_live") Boolean subtractLive,
            @JsonProperty("active_item") List<String> activeItem,
            @JsonProperty("bonuses") List<Bonus> bonuses,
            @JsonAnySetter Map<String, Object> unknownFields
    ) {
        /** Constructor compacto para garantizar mapa no nulo. */
        public Resources {
            if (unknownFields == null) {
                unknownFields = Map.of();
            }
        }

        /**
         * XP de bono que el Motor informa dentro de {@code xp} (#518). Un cierre sin {@code bonuses} (anterior al
         * campo, abortado o sin bono) no tiene: devuelve 0 y todo sigue como antes. Los montos nulos o negativos
         * no cuentan.
         * @return la suma del XP de los bonos informados
         */
        public long bonusXp() {
            return bonuses == null ? 0L : bonuses.stream()
                    .filter(bonus -> bonus != null && bonus.xp() != null && bonus.xp() > 0)
                    .mapToLong(Bonus::xp)
                    .sum();
        }
    }

    /**
     * Una parte del total de {@code resources} que es bono (meta diaria), no un monto aparte.
     *
     * @param type tipo de bono, por ejemplo {@code DAILY_GOAL}
     * @param coins monedas del bono, incluidas en {@code resources.coins}
     * @param xp XP del bono, incluido en {@code resources.xp}
     * @param unknownFields campos desconocidos dentro del bono
     */
    public record Bonus(
            @JsonProperty("type") String type,
            @JsonProperty("coins") Double coins,
            @JsonProperty("xp") Long xp,
            @JsonAnySetter Map<String, Object> unknownFields
    ) {
        /** Constructor compacto para garantizar mapa no nulo. */
        public Bonus {
            if (unknownFields == null) {
                unknownFields = Map.of();
            }
        }
    }

    /**
     * Resultado del intento cerrado.
     *
     * @param status {@code APPROVED}/{@code DISAPPROVE}; {@code null} en {@code CHALLENGE_ABORTED}
     * @param score nota de Motor; {@code null} si no hubo corrección
     * @param maxScore escala del resultado; {@code null} en mensajes legacy
     * @param requiredMinimumsMet mínimos comprobados; {@code null} si no consta
     * @param completedAt cierre del intento
     * @param late si la entrega fue fuera de término
     * @param attemptNumber número de intento; {@code null} en {@code LIVES}/{@code LLM}, que no se numeran
     * @param resolutionTime segundos entre inicio y entrega; {@code null} si no entregó
     * @param startedAt inicio del intento
     * @param submittedAt entrega; {@code null} si no entregó
     * @param approvalThreshold umbral de aprobación de la versión
     * @param maxAttempts intentos permitidos en la versión
     * @param lastAttempt si con este intento se agotaron los permitidos
     * @param closureReason solo en {@code CHALLENGE_ABORTED}: {@code CANCELLED}, {@code EXPIRED} o {@code ABANDONED}
     * @param closureDetail motivo que escribió el profesor al anular
     * @param unknownFields campos desconocidos dentro de result
     */
    @SuppressWarnings("PMD.CommentSize")
    public record Result(
            @JsonProperty("status") AttemptStatus status,
            @JsonProperty("score") Integer score,
            @JsonProperty("completed_at")
            @JsonDeserialize(using = StrictTimestampDeserializer.class) Instant completedAt,
            @JsonProperty("late") Boolean late,
            @JsonProperty("attempt_number") Integer attemptNumber,
            @JsonProperty("resolution_time") Double resolutionTime,
            @JsonProperty("started_at")
            @JsonDeserialize(using = StrictTimestampDeserializer.class) Instant startedAt,
            @JsonProperty("submitted_at")
            @JsonDeserialize(using = StrictTimestampDeserializer.class) Instant submittedAt,
            @JsonProperty("approval_threshold") Integer approvalThreshold,
            @JsonProperty("max_attempts") Integer maxAttempts,
            @JsonProperty("last_attempt") Boolean lastAttempt,
            @JsonProperty("closure_reason") AbortReason closureReason,
            @JsonProperty("closure_detail") String closureDetail,
            @JsonProperty("max_score") Integer maxScore,
            @JsonProperty("required_minimums_met")
            @JsonDeserialize(using = StrictBooleanDeserializer.class) Boolean requiredMinimumsMet,
            @JsonAnySetter Map<String, Object> unknownFields
    ) {
        /** Constructor compacto para garantizar mapa no nulo. */
        public Result {
            if (unknownFields == null) {
                unknownFields = Map.of();
            }
        }
    }
}
