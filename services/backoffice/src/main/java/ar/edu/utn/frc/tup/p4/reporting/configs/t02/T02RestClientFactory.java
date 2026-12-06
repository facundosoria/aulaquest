package ar.edu.utn.frc.tup.p4.reporting.configs.t02;

import ar.edu.utn.frc.tup.p4.common.integration.IdempotentRetryInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.OrganizationServiceTokenInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.RequestIdPropagationInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Builds the RestClient to course-service through the Gateway: base URL with the
 * /api/course base path, timeouts, X-Request-Id, the service token of one
 * scope and retry of reads only. The interceptors run in that order.
 */
public final class T02RestClientFactory {

    /**
     * Not instantiable: it only holds the factory method.
     */
    private T02RestClientFactory() {
        // Utility class: only the static factory method is used.
    }

    /**
     * Creates the client from a Spring-managed builder.
     * @param builder builder that already propagates traceparent
     * @param gatewayBaseUrl base URL of the platform Gateway
     * @param properties settings of the T02 client
     * @param tokenProvider source of the Backoffice service token
     * @return the client; paths are relative to the base path
     */
    public static RestClient create(RestClient.Builder builder, String gatewayBaseUrl,
            T02ClientProperties properties, ServiceTokenProvider tokenProvider) {
        // Membership calls are tenant routes at the Gateway: the token must
        // assert the organization.
        return build(builder, gatewayBaseUrl, properties,
                new OrganizationServiceTokenInterceptor(tokenProvider, properties.getAudience(),
                        properties.getMembershipScope()));
    }

    /**
     * Creates the client of the cohort configuration, with its own scope.
     * @param builder builder that already propagates traceparent
     * @param gatewayBaseUrl base URL of the platform Gateway
     * @param properties settings of the T02 client
     * @param tokenProvider source of the Backoffice service token
     * @return the client; paths are relative to the base path
     */
    public static RestClient createForCourseConfig(RestClient.Builder builder, String gatewayBaseUrl,
            T02ClientProperties properties, ServiceTokenProvider tokenProvider) {
        return build(builder, gatewayBaseUrl, properties,
                new ServiceTokenInterceptor(tokenProvider, properties.getAudience(),
                        properties.getCourseConfigScope()));
    }

    /**
     * Creates the client of the cohort read of the course verification. It adds
     * no token: the caller signs each call with the token of its organization.
     * @param builder builder that already propagates traceparent
     * @param gatewayBaseUrl base URL of the platform Gateway
     * @param properties settings of the T02 client
     * @return the client; paths are relative to the base path
     */
    public static RestClient createForCohortVerification(RestClient.Builder builder, String gatewayBaseUrl,
            T02ClientProperties properties) {
        return build(builder, gatewayBaseUrl, properties, null);
    }

    // Builds the client with the given token interceptor, if any; each token is
    // requested and cached per audience and scope.
    private static RestClient build(RestClient.Builder builder, String gatewayBaseUrl,
            T02ClientProperties properties, ClientHttpRequestInterceptor tokenInterceptor) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(properties.getReadTimeoutMs()));
        builder
                .baseUrl(stripTrailingSlash(gatewayBaseUrl) + stripTrailingSlash(properties.getBasePath()))
                .requestFactory(requestFactory)
                .requestInterceptor(new RequestIdPropagationInterceptor());
        if (tokenInterceptor != null) {
            builder.requestInterceptor(tokenInterceptor);
        }
        return builder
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
