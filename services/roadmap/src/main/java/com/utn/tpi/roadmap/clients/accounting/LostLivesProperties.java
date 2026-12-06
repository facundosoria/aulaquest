package com.utn.tpi.roadmap.clients.accounting;

import com.utn.tpi.roadmap.clients.ClientMode;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;

/**
 * @param baseUrl URL del Gateway (lote de vidas perdidas de Accounting, T-25.2)
 * @param path path del lote, con {@code {courseId}} (acta v1 §3.5)
 * @param pageSize tamaño de página en peticiones paginadas (#221)
 * @param maxPages tope de páginas a recorrer (#221)
 * @param timeout espera máxima por llamada
 * @param totalTimeout tiempo total de una lectura paginada; al vencer es indisponibilidad
 * @param token audience y scope del token técnico
 * @param cache vida del lote y de la falla en caché
 * @param mode {@code http} contra Accounting o {@code stub} (doble de tests)
 */
@SuppressWarnings("PMD.CommentSize")
@Validated
@ConfigurationProperties(prefix = "app.clients.lost-lives")
public record LostLivesProperties(
        @NotBlank String baseUrl,
        @NotBlank @DefaultValue("/api/accounting/courses/{courseId}/accounts") String path,
        @Positive @DefaultValue("500") int pageSize,
        @Positive @DefaultValue("100") int maxPages,
        @NotNull @DefaultValue("2s") Duration timeout,
        @NotNull @DefaultValue("8s") Duration totalTimeout,
        @NotNull @DefaultValue Token token,
        @NotNull @DefaultValue Cache cache,
        @NotNull @DefaultValue("http") ClientMode mode) {

    /** Tamaño de página por defecto (#221). */
    public static final int DEFAULT_PAGE_SIZE = 500;
    /** Tope de páginas por defecto (#221). */
    public static final int DEFAULT_MAX_PAGES = 100;
    /** Tiempo total por defecto de una lectura paginada. */
    public static final Duration DEFAULT_TOTAL_TIMEOUT = Duration.ofSeconds(8);

    /**
     * Constructor canónico con ConstructorBinding para Spring Boot properties binding.
     */
    @org.springframework.boot.context.properties.bind.ConstructorBinding
    public LostLivesProperties {
    }

    /**
     * Constructor de compatibilidad sin parámetros de paginación explícitos.
     * @param clientBaseUrl URL base de Accounting
     * @param clientPath ruta de cuentas
     * @param clientTimeout timeout de llamada
     * @param clientToken token técnico
     * @param clientCache configuración de caché
     * @param clientMode modo de cliente (http o stub)
     */
    public LostLivesProperties(String clientBaseUrl, String clientPath, Duration clientTimeout,
                               Token clientToken, Cache clientCache, ClientMode clientMode) {
        this(clientBaseUrl, clientPath, DEFAULT_PAGE_SIZE, DEFAULT_MAX_PAGES,
                clientTimeout, DEFAULT_TOTAL_TIMEOUT, clientToken, clientCache, clientMode);
    }

    /**
     * Token técnico con el que Roadmap lee el lote.
     * @param audience audience de Accounting; la misma que el resto del cliente
     * @param scope scope de lectura; el mismo que el resto del cliente
     */
    public record Token(String audience, String scope) {
    }

    /**
     * Caché del lote por curso. Evita una llamada a Accounting en cada
     * consulta del ranking y, si Accounting falla, esperar el timeout en cada una.
     * @param ttl vida de un lote leído
     * @param failureTtl tiempo sin reintentar después de una falla
     * @param maxSize tope de cursos en caché
     */
    public record Cache(@NotNull @DefaultValue("30s") Duration ttl,
                        @NotNull @DefaultValue("30s") Duration failureTtl,
                        @Positive @DefaultValue("500") int maxSize) {
    }
}
