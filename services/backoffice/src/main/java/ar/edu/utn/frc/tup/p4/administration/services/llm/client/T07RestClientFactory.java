package ar.edu.utn.frc.tup.p4.administration.services.llm.client;

import ar.edu.utn.frc.tup.p4.administration.configs.llm.client.T07ClientProperties;
import ar.edu.utn.frc.tup.p4.common.integration.IdempotentRetryInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.RequestIdPropagationInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Builds the RestClient to llm-service through the Gateway: base URL with the
 * /api/llm base path, timeouts, X-Request-Id, actor delegation, service token
 * with the scope of each route group and retry of reads only. The actor marker
 * is transferred into the signed token claim when configured. The interceptors
 * run in that order.
 */
public final class T07RestClientFactory {

    /**
     * Not instantiable: it only holds the factory method.
     */
    private T07RestClientFactory() {
        // Utility class: only the static factory method is used.
    }

    /**
     * Creates the client from a Spring-managed builder.
     * @param builder builder that already propagates traceparent
     * @param gatewayBaseUrl base URL of the platform Gateway
     * @param properties settings of the T07 client
     * @param tokenProvider source of the Backoffice service token
     * @return the client; paths are relative to the base path
     */
    public static RestClient create(RestClient.Builder builder, String gatewayBaseUrl,
            T07ClientProperties properties, ServiceTokenProvider tokenProvider) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));
        return builder
                .baseUrl(stripTrailingSlash(gatewayBaseUrl) + stripTrailingSlash(properties.getBasePath()))
                .requestFactory(requestFactory)
                .requestInterceptor(new RequestIdPropagationInterceptor())
                .requestInterceptor(new DelegatedUserInterceptor())
                .requestInterceptor(new ServiceTokenInterceptor(tokenProvider, properties.getAudience(),
                        new T07ScopeResolver(properties.getBasePath(), properties.getScopes()),
                        properties.isOnBehalfOfEnabled()))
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
