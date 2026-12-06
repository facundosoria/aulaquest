package ar.edu.utn.frc.tup.p4.reporting.configs.t08;

import ar.edu.utn.frc.tup.p4.common.integration.IdempotentRetryInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.RequestIdPropagationInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Builds the RestClient to accounting-service through the Gateway: base URL
 * with the /api/accounting base path, timeouts, X-Request-Id, the service
 * token of the lives scope and retry of reads only, in that order.
 */
public final class T08RestClientFactory {

    /**
     * Not instantiable: it only holds the factory method.
     */
    private T08RestClientFactory() {
        // Utility class: only the static factory method is used.
    }

    /**
     * Creates the client of the lives read from a Spring-managed builder.
     * @param builder builder that already propagates traceparent
     * @param gatewayBaseUrl base URL of the platform Gateway
     * @param properties settings of the T08 client
     * @param tokenProvider source of the Backoffice service token
     * @return the client; paths are relative to the base path
     */
    public static RestClient createForLives(RestClient.Builder builder, String gatewayBaseUrl,
            T08ClientProperties properties, ServiceTokenProvider tokenProvider) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));
        return builder
                .baseUrl(stripTrailingSlash(gatewayBaseUrl) + stripTrailingSlash(properties.getBasePath()))
                .requestFactory(requestFactory)
                .requestInterceptor(new RequestIdPropagationInterceptor())
                .requestInterceptor(new ServiceTokenInterceptor(tokenProvider, properties.getAudience(),
                        properties.getLivesScope()))
                .requestInterceptor(new IdempotentRetryInterceptor(
                        properties.getMaxReadAttempts(), Duration.ofMillis(properties.getRetryBackoffMs())))
                .build();
    }

    /**
     * Removes a trailing slash, so joining the parts never yields "//".
     *
     * @param url the Gateway base URL or the base path
     * @return the value without a trailing slash; empty when null or empty
     */
    private static String stripTrailingSlash(String url) {
        if (url == null || url.isEmpty()) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
