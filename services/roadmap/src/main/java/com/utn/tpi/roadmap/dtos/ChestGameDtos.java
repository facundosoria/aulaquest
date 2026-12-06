package com.utn.tpi.roadmap.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.utn.tpi.roadmap.entities.ChestConfigEntity;
import com.utn.tpi.roadmap.models.ChestAttemptState;
import com.utn.tpi.roadmap.models.ChestRewardStatus;
import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Contrato HTTP del minijuego del cofre. */
@SuppressWarnings("PMD.CommentSize")
public interface ChestGameDtos {

    /**
     * Elección de una carta.
     * @param index posición en el tablero, desde 0
     */
    record PickRequest(@NotNull Integer index) {
    }

    /**
     * Carta de la vista previa.
     * @param id identificador de la carta
     * @param symbol símbolo
     */
    record CardView(String id, String symbol) {
    }

    /**
     * Intento recién abierto.
     * @param attemptId intento
     * @param cards cartas en orden de vista previa, que no revela el reparto
     */
    record AttemptOpened(@JsonProperty("attempt_id") UUID attemptId, List<CardView> cards) {
    }

    /**
     * Reparto hecho. No incluye las cartas: revelarían el resultado.
     * @param cardCount cantidad de cartas del tablero
     */
    record CardsDealt(@JsonProperty("card_count") int cardCount) {
    }

    /**
     * Premio del intento.
     * @param status estado; las monedas se anuncian solo con {@code CONFIRMED}
     * @param amount monedas ganadas, o null si no hay premio
     * @param balanceAfter saldo que dejó el asiento, o null hasta confirmar
     */
    record RewardView(ChestRewardStatus status, BigDecimal amount,
                      @JsonProperty("balance_after") BigDecimal balanceAfter) {
    }

    /**
     * Resultado de elegir una carta.
     * @param state estado del intento
     * @param symbol símbolo de la carta revelada
     * @param reward premio
     */
    record CardPicked(ChestAttemptState state, String symbol, RewardView reward) {
    }

    /**
     * Estado de un intento.
     * @param state estado del intento
     * @param reward premio
     */
    record AttemptStatus(ChestAttemptState state, RewardView reward) {
    }

    /**
     * Configuración del cofre solicitada por el docente.
     * @param enabled si el cofre está habilitado
     * @param rewardCoins cantidad de monedas ganadas al vencer
     * @param cooldownHours horas de recarga entre intentos
     * @param jitterPercent variabilidad automática en porcentaje (entre 0 y 50)
     * @param cooldownMinutes minutos adicionales de recarga
     * @param expirationMinutes minutos adicionales de disponibilidad
     * @param showCountdown si el alumno ve la espera restante
     * @param expirationHours horas que dura activo el cofre, o null si es ilimitado
     */
    record ChestConfigRequest(
            @NotNull Boolean enabled,
            @NotNull @Min(1) @Max(ChestConfigEntity.MAX_REWARD_COINS)
            @JsonProperty("reward_coins") Integer rewardCoins,
            @NotNull @Min(0) @JsonProperty("cooldown_hours") Integer cooldownHours,
            @Min(0) @Max(ChestConfigEntity.MAX_JITTER_PERCENT) @JsonProperty("jitter_percent") Integer jitterPercent,
            @Min(0) @JsonProperty("expiration_hours") Integer expirationHours,
            @Min(0) @Max(ChestConfigEntity.MAX_MINUTE_REMAINDER) @JsonProperty("cooldown_minutes") Integer cooldownMinutes,
            @Min(0) @Max(ChestConfigEntity.MAX_MINUTE_REMAINDER) @JsonProperty("expiration_minutes") Integer expirationMinutes,
            @JsonProperty("show_countdown") Boolean showCountdown
    ) {
        /**
         * Compatible hour-only request.
         * @param enabledValue enabled flag
         * @param coinsValue reward coins
         * @param cooldownValue cooldown hours
         * @param jitterValue jitter percent
         * @param expirationValue availability hours
         */
        public ChestConfigRequest(Boolean enabledValue, Integer coinsValue, Integer cooldownValue,
                                  Integer jitterValue, Integer expirationValue) {
            this(enabledValue, coinsValue, cooldownValue, jitterValue, expirationValue, 0, 0, true);
        }

        /**
         * Validates the combined cooldown.
         * @return whether the duration is positive
         */
        @JsonIgnore
        @AssertTrue(message = "Cooldown must be at least one minute")
        public boolean isCooldownPositive() {
            return cooldownHours == null || cooldownHours > 0
                    || (cooldownMinutes != null && cooldownMinutes > 0);
        }

        /**
         * Validates the combined availability window.
         * @return whether the window is positive or unlimited
         */
        @JsonIgnore
        @AssertTrue(message = "Expiration must be at least one minute or unlimited")
        public boolean isExpirationPositive() {
            return expirationHours == null ? expirationMinutes == null || expirationMinutes == 0
                    : expirationHours > 0 || (expirationMinutes != null && expirationMinutes > 0);
        }
    }

    /**
     * Configuración del cofre devuelta al docente o alumno.
     * @param enabled si el cofre está habilitado
     * @param rewardCoins monedas ganadas
     * @param cooldownHours horas de recarga
     * @param jitterPercent porcentaje de variabilidad automática
     * @param cooldownMinutes minutos adicionales de recarga
     * @param expirationMinutes minutos adicionales de disponibilidad
     * @param showCountdown si el alumno ve la espera restante
     * @param expirationHours horas que dura activo, o null
     */
    record ChestConfigResponse(
            @JsonProperty("enabled") boolean enabled,
            @JsonProperty("reward_coins") int rewardCoins,
            @JsonProperty("cooldown_hours") int cooldownHours,
            @JsonProperty("jitter_percent") int jitterPercent,
            @JsonProperty("expiration_hours") Integer expirationHours,
            @JsonProperty("cooldown_minutes") int cooldownMinutes,
            @JsonProperty("expiration_minutes") int expirationMinutes,
            @JsonProperty("show_countdown") boolean showCountdown
    ) {
    }

    /**
     * Estado de disponibilidad del cofre para el alumno actual.
     * @param enabled si el cofre está habilitado para el curso
     * @param rewardCoins cantidad de monedas que otorga al vencer
     * @param available si el alumno puede jugar ahora
     * @param cooldownRemainingSeconds segundos restantes de recarga (0 si está disponible)
     * @param nextAvailableAt momento en que se desbloquea el próximo cofre
     * @param showCountdown si el alumno ve la espera restante
     * @param expiresAt momento en que expira si tiene duración limitada
     */
    record StudentChestStatus(
            @JsonProperty("enabled") boolean enabled,
            @JsonProperty("reward_coins") int rewardCoins,
            @JsonProperty("available") boolean available,
            @JsonProperty("cooldown_remaining_seconds") long cooldownRemainingSeconds,
            @JsonProperty("next_available_at") Instant nextAvailableAt,
            @JsonProperty("expires_at") Instant expiresAt,
            @JsonProperty("show_countdown") boolean showCountdown
    ) {
        /**
         * Compatible status with a visible countdown.
         * @param enabledValue enabled flag
         * @param coinsValue reward coins
         * @param availableValue availability
         * @param remainingValue remaining seconds
         * @param nextValue next availability
         * @param expiresValue window expiration
         */
        public StudentChestStatus(boolean enabledValue, int coinsValue, boolean availableValue,
                                  long remainingValue, Instant nextValue, Instant expiresValue) {
            this(enabledValue, coinsValue, availableValue, remainingValue, nextValue, expiresValue, true);
        }
    }
}
