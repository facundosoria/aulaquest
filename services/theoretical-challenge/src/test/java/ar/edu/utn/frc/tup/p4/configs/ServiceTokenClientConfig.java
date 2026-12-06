package ar.edu.utn.frc.tup.p4.configs;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;

/**
 * El cliente HTTP con el que se pide el token de servicio a users-service, por el gateway (HU23).
 *
 * <p>Es un cliente aparte del de Cursos: el destino es otro (users-service) y sus tiempos limite
 * tambien ({@link ServiceTokenProperties}). Se arma sobre el {@code RestClient.Builder} de Spring, asi
 * el pedido lleva el {@code X-Request-Id} y la traza de la request que entro, como cualquier llamada
 * saliente ({@link HttpClientConfig}).</p>
 */
public final class ServiceTokenClientConfig {

    /**
     * La conexion HTTP para pedir el token. Spring la cierra al apagar la aplicacion.
     *
     * <p>HTTP/1.1 por lo mismo que en {@link CoursesClientConfig#coursesHttpClient}.</p>
     *
     * @param properties los tiempos limite
     * @return la conexion
     */
    public HttpClient serviceTokenHttpClient(final ServiceTokenProperties properties) {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(properties.connectTimeout())
                .build();
    }

    /**
     * El cliente para pedir el token, apuntado al gateway.
     *
     * @param builder    el builder de Spring, que trae la correlacion y la traza
     * @param httpClient la conexion para pedir el token
     * @param properties la direccion del gateway y el tiempo limite de lectura
     * @return el cliente
     */
    public RestClient serviceTokenRestClient(final RestClient.Builder builder,
                                             @Qualifier("serviceTokenHttpClient") final HttpClient httpClient,
                                             final ServiceTokenProperties properties) {
        final JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(properties.readTimeout());
        return builder
                .baseUrl(properties.gatewayUrl().toString())
                .requestFactory(requestFactory)
                .build();
    }
}
