package ar.edu.utn.frc.tup.p4.reporting.configs.t05;

import ar.edu.utn.frc.tup.p4.common.integration.IdempotentRetryInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.ManagedRestClientBuilders;
import ar.edu.utn.frc.tup.p4.common.integration.RequestIdPropagationInterceptor;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.T01ClientProperties;
import lombok.NoArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.time.Duration;

/**
 * Wires the client of practical-challenge-service (T05) for the refresh of
 * the attempt summaries, only with reporting.practice.sync-enabled: off,
 * nothing is called and "late submissions" has no data.
 */
// The @param of every bean dependency exceeds PMD CommentSize; Checkstyle requires them.
@SuppressWarnings("PMD.CommentSize")
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(T05ClientProperties.class)
@NoArgsConstructor
public class PracticeClientConfig {

    /** Switch of the refresh of the attempt summaries. */
    public static final String ENABLED_PROPERTY = "reporting.practice.sync-enabled";

    /**
     * Client of practical-challenge-service; fails without a service client.
     * @param builders managed RestClient builders
     * @param gateway Gateway settings
     * @param t05 settings of practical-challenge-service
     * @param tokenProvider provider of the service tokens
     * @return the client and its token provider
     */
    @Bean
    @ConditionalOnProperty(name = ENABLED_PROPERTY, havingValue = "true")
    public PracticeClient practiceClient(ManagedRestClientBuilders builders, T01ClientProperties gateway,
            T05ClientProperties t05, ServiceTokenProvider tokenProvider) {
        if (!tokenProvider.isProvisioned()) {
            throw new IllegalStateException("app.integration.service-client.client-id and client-secret "
                    + "must be set when " + ENABLED_PROPERTY + "=true");
        }
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofMillis(t05.getConnectTimeoutMs()));
        requestFactory.setReadTimeout(Duration.ofMillis(t05.getReadTimeoutMs()));
        RestClient http = builders.create()
                .baseUrl(stripTrailingSlash(gateway.getBaseUrl()) + stripTrailingSlash(t05.getBasePath()))
                .requestFactory(requestFactory)
                .requestInterceptor(new RequestIdPropagationInterceptor())
                .requestInterceptor(new IdempotentRetryInterceptor(
                        t05.getMaxReadAttempts(), Duration.ofMillis(t05.getRetryBackoffMs())))
                .build();
        return new PracticeClient(http, tokenProvider);
    }

    private static String stripTrailingSlash(String url) {
        if (url == null || url.isEmpty()) {
            return "";
        }
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
