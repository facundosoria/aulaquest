package ar.edu.utn.frc.tup.p4.demo;

import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * CORS policy of the demo mode: it lets the Tauri app (each platform serves
 * its webview from a different scheme) and any local dev server call the API.
 * It is its own type so the security chain can pick it up unambiguously,
 * next to the MVC introspector that is also a CORS source.
 */
public final class DemoCorsConfigurationSource extends UrlBasedCorsConfigurationSource {

    /**
     * Origins of the Tauri webviews and of local dev servers.
     */
    private static final List<String> ALLOWED_ORIGIN_PATTERNS = List.of(
            "tauri://localhost", "http://tauri.localhost", "https://tauri.localhost",
            "http://localhost:*", "http://127.0.0.1:*");

    /**
     * HTTP methods the front uses.
     */
    private static final List<String> ALLOWED_METHODS = List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS");

    /**
     * Creates the policy for every path.
     */
    public DemoCorsConfigurationSource() {
        super();
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOriginPatterns(ALLOWED_ORIGIN_PATTERNS);
        configuration.setAllowedMethods(ALLOWED_METHODS);
        configuration.setAllowedHeaders(List.of("*"));
        registerCorsConfiguration("/**", configuration);
    }
}
