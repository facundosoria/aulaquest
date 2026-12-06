package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import java.net.http.HttpClient;

/**
 * El cliente HTTP hacia el Motor ({@code engine-challenge-service}), con sus propios tiempos limite.
 *
 * <p>Es el cliente por destino que pide {@link HttpClientConfig}: la direccion y los tiempos son del Motor y no
 * se comparten con Cursos ni con Usuarios. Se fuerza HTTP/1.1, igual que hacia Cursos.</p>
 */
@Configuration(proxyBeanMethods = false)
public final class EngineClientConfig {

    /**
     * La conexion HTTP hacia el Motor, con su tiempo limite para conectar.
     *
     * @param properties los tiempos limite
     * @return la conexion hacia el Motor
     */
    @Bean(destroyMethod = "close")
    public HttpClient engineHttpClient(final EngineClientProperties properties) {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
    }

    /**
     * El cliente hacia el Motor, apuntado al gateway.
     *
     * @param builder    el builder de Spring, que trae la traza
     * @param httpClient la conexion hacia el Motor
     * @param properties la direccion del gateway y el tiempo limite de lectura
     * @return el cliente hacia el Motor
     */
    @Bean
    public RestClient engineRestClient(final RestClient.Builder builder,
                                       @Qualifier("engineHttpClient") final HttpClient httpClient,
                                       final EngineClientProperties properties) {
        final JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        return builder
                .baseUrl(properties.gatewayUrl().toString())
                .requestFactory(requestFactory)
                .build();
    }
}
