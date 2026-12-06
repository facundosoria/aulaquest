package ar.edu.utn.frc.tup.p4.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.HttpClientSettings;
import org.springframework.boot.http.client.HttpRedirects;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.web.client.RestClient;

/**
 * Client towards the Gateway. The {@link RestClient.Builder} is the one Spring
 * Boot auto-configures (through spring-boot-restclient), so the observation and
 * tracing customizers are already applied and every outgoing call carries the
 * trace context: this configuration only adds the target URL and propagates the
 * platform {@code X-Request-Id} header, which Micrometer does not know. The
 * client is intentionally left WITHOUT a baseUrl of its own beyond the Gateway:
 * the URL is set by the user and it is ALWAYS the Gateway's.
 *
 * <p>The client is also bounded: it uses the global HTTP client timeouts
 * ({@code spring.http.clients.connect-timeout} and
 * {@code spring.http.clients.read-timeout} in {@code application.yml}) and
 * never follows a redirect, so a Gateway answer cannot leak the bearer to
 * another host and a hung downstream degrades to a failed call instead of
 * blocking the caller's thread.
 */
@Configuration
@SuppressWarnings("PMD.CommentSize")
public class HttpClientConfig {

    /**
     * Client pointed at the Gateway with trace propagation, finite timeouts
     * and no redirects.
     * @param builder the instrumented RestClient builder of the application context
     * @param gatewayUrl Gateway base URL
     * @param connectTimeout configured connect timeout (simple or ISO-8601)
     * @param readTimeout configured read timeout (simple or ISO-8601)
     * @return the ready-to-use client
     */
    @Bean
    @Primary
    RestClient gatewayRestClient(RestClient.Builder builder,
            @Value("${app.gateway-url:http://api-gateway:8080}") String gatewayUrl,
            @Value("${spring.http.clients.connect-timeout:2s}") String connectTimeout,
            @Value("${spring.http.clients.read-timeout:10s}") String readTimeout) {
        return builder
                .baseUrl(gatewayUrl)
                .requestFactory(ClientHttpRequestFactoryBuilder.detect()
                        .build(HttpClientSettings.defaults()
                                .withRedirects(HttpRedirects.DONT_FOLLOW)
                                .withTimeouts(DurationStyle.detectAndParse(connectTimeout),
                                        DurationStyle.detectAndParse(readTimeout))))
                .requestInterceptor(new RequestIdPropagationInterceptor())
                .build();
    }
}
