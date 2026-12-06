package ar.edu.utn.frc.tup.p4.reporting.configs.t01;

import ar.edu.utn.frc.tup.p4.common.integration.IdempotentRetryInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.RequestIdPropagationInterceptor;
import java.io.IOException;
import java.net.HttpURLConnection;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Builds the RestClient to users-service through the Gateway: base URL with
 * the /api/users base path, timeouts, X-Request-Id and retry of reads only.
 * It adds no token: the adapter puts it on each call, because it asserts
 * the organization of that call.
 */
public final class T01OrganizationRestClientFactory {

    private T01OrganizationRestClientFactory() {
        // Utility class: only the static factory method is used.
    }

    /**
     * Creates the client from a Spring-managed builder.
     * @param builder builder that already propagates traceparent
     * @param gatewayBaseUrl base URL of the platform Gateway
     * @param users shared settings of the clients to users-service
     * @return the client; paths are relative to the base path
     */
    public static RestClient create(final RestClient.Builder builder,
                                    final String gatewayBaseUrl,
                                    final T01UsersClientProperties users) {
        final SimpleClientHttpRequestFactory requestFactory =
                new SimpleClientHttpRequestFactory() {
                    @Override
                    protected void prepareConnection(
                            final HttpURLConnection connection,
                            final String httpMethod) throws IOException {
                        super.prepareConnection(connection, httpMethod);
                        connection.setInstanceFollowRedirects(false);
                    }
                };
        requestFactory.setConnectTimeout(
                Duration.ofMillis(users.getConnectTimeoutMs()));
        requestFactory.setReadTimeout(
                Duration.ofMillis(users.getReadTimeoutMs()));
        return builder
                .baseUrl(stripTrailingSlash(gatewayBaseUrl)
                        + stripTrailingSlash(users.getBasePath()))
                .requestFactory(requestFactory)
                .requestInterceptor(new RequestIdPropagationInterceptor())
                .requestInterceptor(new IdempotentRetryInterceptor(
                        users.getMaxReadAttempts(),
                        Duration.ofMillis(users.getRetryBackoffMs())))
                .build();
    }

    // Removes a trailing slash, so joining the parts never yields "//".
    private static String stripTrailingSlash(final String url) {
        if (url == null || url.isEmpty()) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
