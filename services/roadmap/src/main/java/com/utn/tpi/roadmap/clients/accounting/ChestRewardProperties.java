package com.utn.tpi.roadmap.clients.accounting;

import com.utn.tpi.roadmap.clients.ClientMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param baseUrl URL del Gateway
 * @param path path del crédito, con {@code {courseId}}
 * @param timeout espera máxima por llamada
 * @param token audience y scope del token técnico
 * @param mode {@code http} contra Accounting o {@code stub} (doble de tests)
 */
@SuppressWarnings("PMD.CommentSize")
@Validated
@ConfigurationProperties(prefix = "app.clients.chest-reward")
public record ChestRewardProperties(
        @NotBlank String baseUrl,
        @NotBlank @DefaultValue("/api/accounting/courses/{courseId}/chest-rewards") String path,
        @NotNull @DefaultValue("3s") Duration timeout,
        @NotNull @DefaultValue Token token,
        @NotNull @DefaultValue("http") ClientMode mode) {

    /**
     * Token técnico de la acreditación. Usa un scope propio, distinto del de lectura.
     * @param audience servicio destino
     * @param scope scope de escritura del premio
     */
    public record Token(@DefaultValue("accounting-service") String audience,
                        @DefaultValue("accounting.reward.write") String scope) {
    }
}
