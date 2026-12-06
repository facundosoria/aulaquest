package ar.edu.utn.frc.tup.p4.platform.config;

import io.micrometer.observation.ObservationRegistry;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * HTTP client for micro-to-micro calls through the Gateway.
 */
@Configuration
@SuppressWarnings({"PMD.CommentSize", "PMD.CloseResource"})
public class HttpClientConfig {

    /**
     * Spring Boot 4 does not auto-configure a {@code RestClient.Builder}
     * with starter-web.
     *
     * @return an unconfigured RestClient builder
     */
    @Bean
    RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }

    /**
     * Client for Gateway calls with trace propagation between microservices.
     * Uses a request factory whose read timeout covers the whole response wait:
     * a dependency that accepts connections without responding still releases
     * the caller instead of hanging it.
     *
     * @param builder base RestClient builder
     * @param gatewayUrl Gateway URL ({@code app.gateway-url})
     * @param connectTimeoutMs connection timeout in milliseconds
     * @param readTimeoutMs response timeout in milliseconds
     * @param observations application HTTP observation registry
     * @return the configured client
     */
    @Bean
    @Primary
    RestClient gatewayRestClient(
            RestClient.Builder builder,
            @Value("${app.gateway-url:http://api-gateway:8080}") String gatewayUrl,
            @Value("${app.http.connect-timeout-ms:20000}") long connectTimeoutMs,
            @Value("${app.http.read-timeout-ms:20000}") long readTimeoutMs,
            ObservationRegistry observations) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));

        return builder.baseUrl(gatewayUrl)
                .observationRegistry(observations)
                .requestFactory(requestFactory)
                .requestInterceptor((request, body, execution) -> {
                    var attrs = RequestContextHolder.getRequestAttributes();
                    if (attrs instanceof ServletRequestAttributes sra) {
                        HttpServletRequest entrante = sra.getRequest();
                        copiar(entrante, request, "traceparent");
                        copiar(entrante, request, IdentityHeaders.REQUEST_ID);
                    }
                    return execution.execute(request, body);
                })
                .build();
    }

    /**
     * Keeps Gateway tracing while bounding Courses parameter reads separately.
     * @param gatewayClient default Gateway client
     * @param connectTimeoutMs connection timeout in milliseconds
     * @param readTimeoutMs Courses response timeout in milliseconds
     * @return a client used only for Courses parameter reads
     */
    @Bean
    RestClient courseParametersRestClient(
            @Qualifier("gatewayRestClient") RestClient gatewayClient,
            @Value("${app.courses.parameters-connect-timeout-ms:2500}") long connectTimeoutMs,
            @Value("${app.courses.parameters-read-timeout-ms:2500}") long readTimeoutMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return gatewayClient.mutate().requestFactory(requestFactory).build();
    }

    /**
     * Client for non-blocking practical provisioning status reads.
     * Derived from the shared Gateway client so the base URL and trace propagation stay identical,
     * but with short timeouts so opening an attempt and the provisioning sweep are not held by a
     * slow Tema 05 response.
     *
     * @param gatewayClient default Gateway client
     * @param connectTimeoutMs connection timeout in milliseconds
     * @param readTimeoutMs provisioning status response timeout in milliseconds
     * @return a client used only for practical provisioning status reads
     */
    @Bean
    RestClient asyncProvisioningRestClient(
            @Qualifier("gatewayRestClient") RestClient gatewayClient,
            @Value("${app.attempts.async-provisioning.connect-timeout-ms:2500}") long connectTimeoutMs,
            @Value("${app.attempts.async-provisioning.read-timeout-ms:2500}") long readTimeoutMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return gatewayClient.mutate().requestFactory(requestFactory).build();
    }

    /**
     * Keeps Gateway tracing while bounding Accounting economic-outcome reads.
     *
     * @param gatewayClient default Gateway client
     * @param connectTimeoutMs connection timeout in milliseconds
     * @param readTimeoutMs Accounting response timeout in milliseconds
     * @return a client used only for Accounting economic-outcome reads
     */
    @Bean
    RestClient accountingEconomicOutcomeRestClient(
            @Qualifier("gatewayRestClient") RestClient gatewayClient,
            @Value("${app.accounting.economic-outcome-connect-timeout-ms:2500}") long connectTimeoutMs,
            @Value("${app.accounting.economic-outcome-read-timeout-ms:2500}") long readTimeoutMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return gatewayClient.mutate().requestFactory(requestFactory).build();
    }

    private void copiar(HttpServletRequest entrante, org.springframework.http.HttpRequest saliente, String header) {
        String valor = entrante.getHeader(header);
        if (valor != null && !valor.isBlank()) {
            saliente.getHeaders().set(header, valor);
        }
    }
}
