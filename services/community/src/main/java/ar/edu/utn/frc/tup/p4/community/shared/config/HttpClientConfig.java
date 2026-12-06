package ar.edu.utn.frc.tup.p4.community.shared.config;

import ar.edu.utn.frc.tup.p4.community.shared.security.IdentityHeaders;
import jakarta.servlet.http.HttpServletRequest;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Gateway client for micro-to-micro calls (R2: the base URL is ALWAYS the
 * gateway). Declares the RestClient.Builder Spring Boot 4 does not provide
 * (prototype, so baseUrl never leaks between consumers) and copies traceparent,
 * X-Request-Id and X-Tpi-Variant from the incoming request to outgoing calls.
 */
@SuppressWarnings("PMD.CommentSize")
@Configuration(proxyBeanMethods = false)
public class HttpClientConfig {

    /** Headers copied from the incoming request to every outgoing gateway call. */
    private static final String[] PROPAGATED = {"traceparent", IdentityHeaders.REQUEST_ID, "X-Tpi-Variant"};

    /**
     * Declares the builder Spring Boot 4 does not provide. Every client built from it
     * (gateway, M2M token, JWKS refresh) gets a connect and a read timeout, so a hung
     * peer ends in a {@code ResourceAccessException} instead of holding the thread forever.
     * @param connectTimeout max time to establish the connection
     * @param readTimeout max time waiting for the response
     * @return a fresh builder per injection point
     */
    @Bean
    // Revisit if starter-restclient is added: Boot builder would back off.
    @Scope("prototype")
    @SuppressWarnings("PMD.CloseResource")
    RestClient.Builder restClientBuilder(
            @Value("${app.http.connect-timeout:2s}") final Duration connectTimeout,
            @Value("${app.http.read-timeout:3s}") final Duration readTimeout) {
        final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
        final JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);
        return RestClient.builder().requestFactory(requestFactory);
    }

    /**
     * Client towards the gateway with trace propagation.
     * @param builder fresh builder
     * @param gatewayUrl gateway base URL, from configuration
     * @return the gateway client
     */
    @Bean
    RestClient gatewayRestClient(final RestClient.Builder builder,
            @Value("${app.gateway-url}") final String gatewayUrl) {
        return builder
                .baseUrl(gatewayUrl)
                .requestInterceptor((request, body, execution) -> {
                    final HttpServletRequest incoming = currentRequest();
                    if (incoming != null) {
                        for (final String header : PROPAGATED) {
                            copy(incoming, request, header);
                        }
                    }
                    return execution.execute(request, body);
                })
                .build();
    }

    private static HttpServletRequest currentRequest() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes sra
                ? sra.getRequest() : null;
    }

    private static void copy(final HttpServletRequest incoming, final HttpRequest outgoing, final String header) {
        final String value = incoming.getHeader(header);
        if (value != null && !value.isBlank()) {
            outgoing.getHeaders().set(header, value);
        }
    }
}
