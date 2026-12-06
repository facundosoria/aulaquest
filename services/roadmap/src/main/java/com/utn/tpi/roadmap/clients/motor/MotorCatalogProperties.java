package com.utn.tpi.roadmap.clients.motor;

import com.utn.tpi.roadmap.clients.ClientMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * Configuración externa del cliente de catálogo; se valida al arrancar.
 * @param baseUrl URL del Gateway; nunca se le pega directo al Motor
 * @param existsPath consulta por id, con {@code {challengeId}}
 * @param timeout espera máxima por llamada
 * @param tokenAudience audience del Motor; sin default contractual
 * @param tokenScope scope de lectura ({@code challenges.catalog.read})
 * @param mode {@code http} o {@code stub}
 * @param poolPath listado de desafíos, para asignar al roadmap (HU-47)
 * @param poolSize página pedida al listado; el Motor acepta hasta 100
 * @param poolMaxPages guarda de seguridad de la paginación; el cliente corta
 *                      en la primera página vacía o incompleta
 */
@Validated
@SuppressWarnings("PMD.CommentSize")
@ConfigurationProperties(prefix = "app.clients.motor")
public record MotorCatalogProperties(
        @NotBlank String baseUrl,
        @NotBlank String existsPath,
        @NotNull Duration timeout,
        String tokenAudience,
        String tokenScope,
        @NotNull ClientMode mode,
        @NotBlank @DefaultValue("/api/engine-challenge/challenges") String poolPath,
        @Positive @Max(MotorCatalogProperties.MAX_POOL_SIZE) @DefaultValue("100") int poolSize,
        @Positive @DefaultValue("" + MotorCatalogProperties.DEFAULT_POOL_MAX_PAGES) int poolMaxPages) {

    /** Página más grande que acepta el listado del Motor. */
    public static final int MAX_POOL_SIZE = 100;

    // Antes era 3 y truncaba el pool en 300 desafíos aunque el Motor tuviera
    // más: el cliente pagina hasta la primera página vacía o incompleta y
    // esta guarda solo evita un bucle si el Motor nunca deja de responder
    // páginas llenas.
    /** Tope de seguridad de páginas del pool; no es un límite funcional. */
    public static final int DEFAULT_POOL_MAX_PAGES = 100;
}
