package ar.edu.utn.frc.tup.p4.reporting.configs.names;

import ar.edu.utn.frc.tup.p4.common.integration.IdempotentRetryInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.RequestIdPropagationInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.reporting.configs.t01.T01UsersClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t02.T02ClientProperties;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * Builds the clients of the export names adapter (#254): both go through the
 * Gateway, propagate X-Request-Id and retry only reads, so the batch lookup of
 * users (a POST) is sent once. They add no token: the lookups put one on each
 * call, because it asserts the organization of that call.
 */
// The @param of every factory argument exceeds PMD CommentSize; Checkstyle requires them.
@SuppressWarnings("PMD.CommentSize")
public final class ExportNamesRestClientFactory {

    private ExportNamesRestClientFactory() {
        // Utility class: only the static factory method is used.
    }

    /**
     * Creates the two clients.
     *
     * @param builders source of a new builder per client
     * @param gatewayBaseUrl base URL of the Gateway
     * @param t01 settings of users-service: base path, audience and timeouts
     * @param t02 settings of course-service: base path, audience, timeouts and retries
     * @param tokenProvider provider of the service tokens
     * @return the users and courses clients
     */
    public static ExportNameClients create(Supplier<RestClient.Builder> builders, String gatewayBaseUrl,
            T01UsersClientProperties t01, T02ClientProperties t02, ServiceTokenProvider tokenProvider) {
        String gateway = stripTrailingSlash(gatewayBaseUrl);
        IdempotentRetryInterceptor retry = new IdempotentRetryInterceptor(
                t02.getMaxReadAttempts(), Duration.ofMillis(t02.getRetryBackoffMs()));
        RestClient users = builders.get()
                .baseUrl(gateway + stripTrailingSlash(t01.getBasePath()))
                .requestFactory(requestFactory(t01.getConnectTimeoutMs(), t01.getReadTimeoutMs()))
                .requestInterceptor(new RequestIdPropagationInterceptor())
                .build();
        RestClient courses = builders.get()
                .baseUrl(gateway + stripTrailingSlash(t02.getBasePath()))
                .requestFactory(requestFactory(t02.getConnectTimeoutMs(), t02.getReadTimeoutMs()))
                .requestInterceptor(new RequestIdPropagationInterceptor())
                .requestInterceptor(retry)
                .build();
        return new ExportNameClients(users, t01.getAudience(), courses, t02.getAudience(), tokenProvider);
    }

    private static SimpleClientHttpRequestFactory requestFactory(long connectTimeoutMs, long readTimeoutMs) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(connectTimeoutMs));
        requestFactory.setReadTimeout(Duration.ofMillis(readTimeoutMs));
        return requestFactory;
    }

    private static String stripTrailingSlash(String url) {
        if (url == null || url.isEmpty()) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
