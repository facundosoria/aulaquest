package com.utn.tpi.roadmap.clients.market;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param baseUrl URL del Gateway; nunca la del micro de Market
 * @param path path de las skins que posee un alumno, con {@code {studentId}}
 * @param timeout espera máxima por llamada
 * @param token audience y scope del token técnico
 */
@SuppressWarnings("PMD.CommentSize")
@Validated
@ConfigurationProperties(prefix = "app.clients.market-robot-skins")
public record MarketRobotSkinsProperties(
        @NotBlank String baseUrl,
        @NotBlank @DefaultValue("/api/market/students/{studentId}/robot-skins") String path,
        @NotNull @DefaultValue("2s") Duration timeout,
        @NotNull @DefaultValue Token token) {

    /**
     * Token técnico de la lectura de posesión.
     * @param audience servicio destino
     * @param scope scope de lectura acordado con Market
     */
    public record Token(@DefaultValue("market-service") String audience,
                        @DefaultValue("market.robot-skins.read") String scope) {
    }
}
