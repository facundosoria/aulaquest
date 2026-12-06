package com.utn.tpi.roadmap.clients.backoffice;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param baseUrl URL del Gateway; nunca se le pega directo a Backoffice
 * @param parametersPath path de la lista de parámetros (contrato T12)
 * @param cacheTtl expiración de los PAR cacheados
 * @param failureTtl tiempo sin reintentar la lista tras una falla; default 30s
 * @param maxCacheSize tope de entradas en caché
 * @param tokenAudience audience del token ({@code backoffice-service})
 * @param tokenScope scope ({@code backoffice.parameters.read})
 * @param timeout espera máxima de conexión y de lectura por llamada; default 2s
 */
@Validated
@ConfigurationProperties(prefix = "app.clients.backoffice")
@SuppressWarnings("PMD.CommentSize")
public record ParCatalogProperties(
        @NotBlank String baseUrl,
        @NotBlank String parametersPath,
        @NotNull Duration cacheTtl,
        @NotNull @DefaultValue("30s") Duration failureTtl,
        @Positive int maxCacheSize,
        @DefaultValue("backoffice-service") String tokenAudience,
        @DefaultValue("backoffice.parameters.read") String tokenScope,
        @NotNull @DefaultValue("2s") Duration timeout) {

    /**
     * Rechaza un timeout {@code 0} o negativo: la fábrica HTTP lo interpreta
     * como espera infinita y un Backoffice caído colgaría la request.
     */
    public ParCatalogProperties {
        if (timeout != null && (timeout.isZero() || timeout.isNegative())) {
            throw new IllegalArgumentException("app.clients.backoffice.timeout debe ser mayor a 0");
        }
    }
}
