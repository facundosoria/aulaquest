package com.utn.tpi.roadmap.services.chest;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param retry reintentos de los premios pendientes
 */
@SuppressWarnings("PMD.CommentSize")
@Validated
@ConfigurationProperties(prefix = "app.features.chest-game")
public record ChestGameProperties(@NotNull @DefaultValue Retry retry) {

    /**
     * @param minAge espera antes de reintentar, para no pisar el crédito del pedido en curso
     * @param batchSize premios por organización en cada corrida
     */
    public record Retry(@NotNull @DefaultValue("1m") Duration minAge,
                        @Positive @DefaultValue("50") int batchSize) {
    }
}
