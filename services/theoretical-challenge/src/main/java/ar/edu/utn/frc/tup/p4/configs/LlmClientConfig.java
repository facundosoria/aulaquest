package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

/**
 * HU91 (#8455): el cliente HTTP hacia el Tema 07 ({@code llm-service}), con sus propios tiempos limite.
 *
 * <p>Es el cliente por destino que pide {@link HttpClientConfig}: la direccion y los tiempos son del
 * Tema 07 y no se comparten con Cursos. Se arma sobre el {@code RestClient.Builder} que inyecta Spring,
 * asi la llamada lleva el {@code traceparent} de la instrumentacion.</p>
 *
 * <p>No tiene breaker: el pedido sale fuera del camino del alumno, de a una respuesta por vez, y una
 * falla no se reintenta (HU91-CA3). Que hacer con cada falla lo decide {@code LlmCorrectionClient}.</p>
 */
@Configuration(proxyBeanMethods = false)
public final class LlmClientConfig {

    /**
     * La conexion HTTP hacia el Tema 07, con su tiempo limite para conectar.
     *
     * <p>Es un bean propio porque el {@code HttpClient} del JDK guarda conexiones y hilos: Spring lo
     * cierra al apagar la aplicacion. Se fuerza HTTP/1.1, igual que hacia Cursos.</p>
     *
     * @param properties los tiempos limite
     * @return la conexion hacia el Tema 07
     */
    @Bean(destroyMethod = "close")
    public HttpClient llmHttpClient(final LlmClientProperties properties) {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
    }

    /**
     * El cliente hacia el Tema 07, apuntado al gateway.
     *
     * @param builder    el builder de Spring, que trae la traza
     * @param httpClient la conexion hacia el Tema 07
     * @param properties la direccion del gateway y el tiempo limite de lectura
     * @return el cliente hacia el Tema 07
     */
    @Bean
    public RestClient llmRestClient(final RestClient.Builder builder,
                                    @Qualifier("llmHttpClient") final HttpClient httpClient,
                                    final LlmClientProperties properties) {
        final JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        return builder
                .baseUrl(properties.gatewayUrl().toString())
                .requestFactory(requestFactory)
                .build();
    }
}
