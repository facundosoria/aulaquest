package com.utn.tpi.roadmap.e2e;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Cliente HTTP mínimo del harness E2E sobre {@link HttpClient}. Caja negra:
 * habla con el Gateway tal cual, sin reescribir rutas ni headers. La
 * autenticación de personas viaja en la cookie {@code fu_at}, que se fija con
 * {@link #cookie(String)} y se reenvía en cada request.
 */
final class E2ERest {

    /** Timeout de cada request. */
    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    /** Cliente JDK compartido. */
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    /** Base del Gateway, sin barra final. */
    private final String gateway;

    /** Cookie de sesión vigente, o {@code null} si la request es anónima. */
    private String cookie;

    /**
     * @param gateway base del Gateway (por ejemplo {@code http://localhost:8080})
     */
    E2ERest(String gateway) {
        this.gateway = gateway.endsWith("/") ? gateway.substring(0, gateway.length() - 1) : gateway;
    }

    /**
     * @param value cookie de sesión ({@code fu_at=...}); {@code null} limpia
     */
    void cookie(String value) {
        this.cookie = value;
    }

    /**
     * @return la cookie de sesión vigente
     */
    String cookie() {
        return cookie;
    }

    /**
     * Respuesta cruda del wire.
     *
     * @param status código HTTP
     * @param body cuerpo como texto
     * @param headers headers de respuesta
     */
    record Response(int status, String body, Map<String, List<String>> headers) {
    }

    /**
     * @param path ruta relativa al Gateway, o URL absoluta
     * @return la respuesta del GET
     */
    Response get(String path) {
        return send(request(path).GET(), path);
    }

    /**
     * @param path ruta relativa al Gateway, o URL absoluta
     * @param json cuerpo JSON (puede ser nulo para enviar vacío)
     * @return la respuesta del POST
     */
    Response post(String path, String json) {
        HttpRequest.Builder builder = request(path)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json == null ? "" : json, StandardCharsets.UTF_8));
        return send(builder, path);
    }

    private HttpRequest.Builder request(String path) {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path)).timeout(TIMEOUT)
                .header("Accept", "application/json");
        if (cookie != null && !cookie.isBlank()) {
            builder.header("Cookie", cookie);
        }
        return builder;
    }

    private URI uri(String path) {
        return path.startsWith("http") ? URI.create(path) : URI.create(gateway + path);
    }

    private Response send(HttpRequest.Builder builder, String path) {
        try {
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return new Response(response.statusCode(), response.body(), response.headers().map());
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new E2ERestException("Interrumpido en " + path, exception);
        } catch (IOException exception) {
            throw new E2ERestException("I/O contra " + path + ": " + exception.getMessage(), exception);
        }
    }

    /**
     * Arma el header {@code Cookie} a partir de los {@code Set-Cookie} de una
     * respuesta. Conserva solo el par {@code nombre=valor} de cada cookie.
     * @param response respuesta del wire
     * @return el header {@code Cookie}, o {@code null} si no vino ninguna
     */
    static String cookieHeader(Response response) {
        List<String> cookies = new ArrayList<>();
        for (Map.Entry<String, List<String>> header : response.headers().entrySet()) {
            if (!"set-cookie".equalsIgnoreCase(header.getKey())) {
                continue;
            }
            for (String raw : header.getValue()) {
                String pair = raw.split(";", 2)[0].strip();
                if (!pair.isBlank()) {
                    cookies.add(pair);
                }
            }
        }
        return cookies.isEmpty() ? null : String.join("; ", cookies);
    }

    /** Falla de transporte del harness E2E. */
    static final class E2ERestException extends RuntimeException {
        E2ERestException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
