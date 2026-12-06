package com.utn.tpi.roadmap.clients;

import org.springframework.http.client.JdkClientHttpRequestFactory;

import java.net.http.HttpClient;
import java.time.Duration;

/**
 * Fábrica de requests HTTP salientes sobre un único {@link HttpClient}, que
 * reutiliza las conexiones al Gateway pero no limita cuántas quedan abiertas.
 * Reemplaza la fábrica autoconfigurada de Spring Boot: cada cliente necesita su
 * propio tope de lectura para degradar a indisponibilidad en vez de colgarse.
 */
public final class ClientHttpTimeouts {

    /** Espera máxima para abrir una conexión, común a todos los clientes. */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(1);

    /**
     * Cliente compartido. Fija HTTP/1.1 porque el upgrade a HTTP/2 sin TLS
     * agregaría un intercambio en cada conexión nueva, y no sigue redirecciones
     * para que el token técnico nunca viaje a un destino que no se configuró.
     */
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    private ClientHttpTimeouts() {
    }

    /**
     * Fábrica con el timeout de lectura indicado. El límite cubre el pedido
     * completo, incluida la conexión y el cuerpo de la respuesta.
     * @param readTimeout espera máxima de la respuesta; debe ser mayor a 0
     * @return fábrica configurada
     */
    public static JdkClientHttpRequestFactory requestFactory(Duration readTimeout) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(HTTP_CLIENT);
        requestFactory.setReadTimeout(readTimeout);
        return requestFactory;
    }
}
