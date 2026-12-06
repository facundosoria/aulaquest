package ar.edu.utn.frc.tup.p4.platform.config;

import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

/**
 * Development-only CORS support for the G09-HU11 demo frontend.
 *
 * <p>FOLLOW-UP (demo-only, do not promote beyond develop): lets the static
 * demo under {@code docs/demo/} call this service from a browser until the
 * Gateway resolves CORS centrally. Delete with the {@code app.cors} property
 * once that happens. Without the property this bean is absent everywhere else.
 */
@SuppressWarnings("PMD.CommentSize")
@Configuration
@Profile("dev & !prod")
@ConditionalOnProperty(name = "app.cors.allowed-origins")
public class DevCorsConfig {

    /**
     * Demo origins allowed to call this service from a browser.
     *
     * @param configuredOrigins comma-separated demo origins from configuration
     */
    public DevCorsConfig(
            @Value("${app.cors.allowed-origins}") String configuredOrigins) {
        // FOLLOW-UP (demo-only, see class Javadoc): validated eagerly so a
        // misconfigured demo origin fails fast at startup instead of
        // silently leaving the demo blocked by the browser.
        if (configuredOrigins == null || configuredOrigins.isBlank()) {
            throw new IllegalStateException(
                    "app.cors.allowed-origins must list at least one demo origin");
        }
    }

    /**
     * CORS rules for the demo origins.
     *
     * <p>FOLLOW-UP (demo-only): closed origin list, no credentials, open
     * headers for the {@code X-*} identity and signature preflight. Delete
     * with this class when the demo scaffolding goes.
     *
     * @param configuredOrigins comma-separated demo origins from configuration
     * @return CORS source applied by Spring Security when this bean exists
     */
    @Bean
    CorsConfigurationSource corsConfigurationSource(
            @Value("${app.cors.allowed-origins}") String configuredOrigins) {
        List<String> origins = Arrays.stream(configuredOrigins.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(origins);
        configuration.setAllowedMethods(
                List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        configuration.setAllowedHeaders(List.of("*"));
        configuration.setAllowCredentials(false);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
