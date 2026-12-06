package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

/**
 * HU115: el cliente HTTP hacia Usuarios (Tema 01, {@code users-service}), con sus propios tiempos limite.
 *
 * <p>Es el cliente por destino que pide {@link HttpClientConfig}: la direccion y los tiempos son de Usuarios y
 * no se comparten con Cursos. Se arma sobre el {@code RestClient.Builder} que inyecta Spring, asi la llamada
 * lleva el {@code traceparent} de la instrumentacion.</p>
 */
@Configuration(proxyBeanMethods = false)
public final class UsersClientConfig {

    /**
     * La conexion HTTP hacia Usuarios, con su tiempo limite para conectar.
     *
     * <p>Es un bean propio porque el {@code HttpClient} del JDK guarda conexiones y hilos: Spring lo cierra al
     * apagar la aplicacion. Se fuerza HTTP/1.1, igual que hacia Cursos.</p>
     *
     * @param properties los tiempos limite
     * @return la conexion hacia Usuarios
     */
    @Bean(destroyMethod = "close")
    public HttpClient usersHttpClient(final UsersClientProperties properties) {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
    }

    /**
     * El cliente hacia Usuarios, apuntado al gateway.
     *
     * @param builder    el builder de Spring, que trae la traza
     * @param httpClient la conexion hacia Usuarios
     * @param properties la direccion del gateway y el tiempo limite de lectura
     * @return el cliente hacia Usuarios
     */
    @Bean
    public RestClient usersRestClient(final RestClient.Builder builder,
                                      @Qualifier("usersHttpClient") final HttpClient httpClient,
                                      final UsersClientProperties properties) {
        final JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        return builder
                .baseUrl(properties.gatewayUrl().toString())
                .requestFactory(requestFactory)
                .build();
    }
}
