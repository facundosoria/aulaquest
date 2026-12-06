package ar.edu.utn.frc.tup.p4.configs;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpRequest;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Client towards the Gateway. Spring Boot does NOT auto-configure a
 * {@link RestClient.Builder} just because {@code starter-web} is on the
 * classpath, so it is declared explicitly here — without this bean the
 * context does NOT start.
 *
 * <p>It is deliberately left WITHOUT baseUrl: the URL is set by whoever uses
 * it, and in this service it is ALWAYS the Gateway URL. A builder with a
 * shared baseUrl invites someone to reuse it pointing straight at another
 * micro, which is exactly what must not be done.</p>
 *
 * <p>It also propagates the trace: copies {@code traceparent} and
 * {@code X-Request-Id} from the incoming request to the outgoing one.
 * Without this the gateway generates a new trace and the correlation breaks
 * right at the hop between micros, which is where it is most useful.</p>
 */
@Configuration
public class HttpClientConfig {

    /**
     * Name of the bean of the client pointed at the API Gateway, to be used
     * as a {@code @Qualifier} by every client that calls a peer through it.
     */
    public static final String GATEWAY_CLIENT_BEAN = "gatewayRestClient";

    /**
     * Base {@link RestClient.Builder} bean, required for Spring Boot to wire
     * any {@link RestClient} elsewhere in the application.
     *
     * @return a fresh, unconfigured builder
     */
    @Bean
    RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }

    /**
     * RestClient pointed at the API Gateway, propagating the incoming
     * request's trace headers to the outgoing one.
     *
     * @param builder the shared {@link RestClient.Builder}
     * @param gatewayUrl the gateway base URL
     * @return a configured {@link RestClient}
     */
    @Bean
    RestClient gatewayRestClient(RestClient.Builder builder,
            @Value("${app.gateway-url:http://api-gateway:8080}") String gatewayUrl) {
        return builder
                .baseUrl(gatewayUrl)
                .requestInterceptor((request, body, execution) -> {
                    HttpServletRequest incoming = currentRequest();
                    if (incoming != null) {
                        copy(incoming, request, "traceparent");
                        copy(incoming, request, IdentityHeaders.REQUEST_ID);
                    }
                    return execution.execute(request, body);
                })
                .build();
    }

    /**
     * Resolves the current servlet request, if any.
     *
     * @return the current {@link HttpServletRequest}, or {@code null}
     */
    private HttpServletRequest currentRequest() {
        var attrs = RequestContextHolder.getRequestAttributes();
        return attrs instanceof ServletRequestAttributes sra ? sra.getRequest() : null;
    }

    /**
     * Copies a header from the incoming request to the outgoing one, when
     * present.
     *
     * @param incoming the incoming servlet request
     * @param outgoing the outgoing HTTP request
     * @param header the header name to propagate
     */
    private void copy(HttpServletRequest incoming, HttpRequest outgoing, String header) {
        String value = incoming.getHeader(header);
        if (value != null && !value.isBlank()) {
            outgoing.getHeaders().set(header, value);
        }
    }
}
