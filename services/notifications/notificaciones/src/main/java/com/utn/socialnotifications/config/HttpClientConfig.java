package com.utn.socialnotifications.config;

import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.boot.restclient.RestTemplateCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.ClientHttpRequestFactory;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;

/**
 * HTTP client pool and RestTemplate infrastructure configuration.
 *
 * <p>Centralizes connection pooling with Apache HttpClient 5 to prevent socket and port
 * exhaustion (TIME_WAIT saturation), while ensuring the managed {@link RestTemplateBuilder}
 * binds Micrometer Tracing observation interceptors to all outbound requests.</p>
 */
@Configuration(proxyBeanMethods = false)
@SuppressWarnings("PMD.CommentSize")
public class HttpClientConfig {

    /** Maximum total connections across all routes. */
    private final int maxTotal;

    /** Default maximum connections per target route/host. */
    private final int defaultMaxPerRoute;

    /** Connect timeout in milliseconds. */
    private final long connectTimeoutMs;

    /** Socket/read timeout in milliseconds. */
    private final long socketTimeoutMs;

    /** Timeout in milliseconds waiting for a connection from the pool. */
    private final long connectionRequestTimeoutMs;

    /** Connection time-to-live in seconds. */
    private final long timeToLiveSeconds;

    /** Idle connection eviction threshold in seconds. */
    private final long idleEvictionSeconds;

    /**
     * Creates the HTTP pool configuration with default or custom properties.
     *
     * @param targetMaxTotal maximum total pooled connections.
     * @param targetDefaultMaxPerRoute maximum pooled connections per host.
     * @param targetConnectTimeoutMs default connection establishment timeout.
     * @param targetSocketTimeoutMs default socket read timeout.
     * @param targetConnectionRequestTimeoutMs timeout waiting for an available pooled lease.
     * @param targetTimeToLiveSeconds maximum total lifetime of a pooled connection.
     * @param targetIdleEvictionSeconds maximum idle time before connection eviction.
     */
    public HttpClientConfig(
            @Value("${app.http.pool.max-total:200}") final int targetMaxTotal,
            @Value("${app.http.pool.default-max-per-route:50}") final int targetDefaultMaxPerRoute,
            @Value("${app.http.pool.connect-timeout-ms:2000}") final long targetConnectTimeoutMs,
            @Value("${app.http.pool.socket-timeout-ms:5000}") final long targetSocketTimeoutMs,
            @Value("${app.http.pool.connection-request-timeout-ms:1000}") final long targetConnectionRequestTimeoutMs,
            @Value("${app.http.pool.time-to-live-seconds:60}") final long targetTimeToLiveSeconds,
            @Value("${app.http.pool.idle-eviction-seconds:30}") final long targetIdleEvictionSeconds) {
        this.maxTotal = targetMaxTotal;
        this.defaultMaxPerRoute = targetDefaultMaxPerRoute;
        this.connectTimeoutMs = targetConnectTimeoutMs;
        this.socketTimeoutMs = targetSocketTimeoutMs;
        this.connectionRequestTimeoutMs = targetConnectionRequestTimeoutMs;
        this.timeToLiveSeconds = targetTimeToLiveSeconds;
        this.idleEvictionSeconds = targetIdleEvictionSeconds;
    }

    /**
     * Creates the pooled connection manager for Apache HttpClient 5.
     *
     * @return configured connection pool manager.
     */
    @Bean(destroyMethod = "close")
    public PoolingHttpClientConnectionManager poolingHttpClientConnectionManager() {
        final ConnectionConfig connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(Timeout.ofMilliseconds(connectTimeoutMs))
                .setSocketTimeout(Timeout.ofMilliseconds(socketTimeoutMs))
                .setTimeToLive(TimeValue.ofSeconds(timeToLiveSeconds))
                .build();

        return PoolingHttpClientConnectionManagerBuilder.create()
                .setMaxConnTotal(maxTotal)
                .setMaxConnPerRoute(defaultMaxPerRoute)
                .setDefaultConnectionConfig(connectionConfig)
                .build();
    }

    /**
     * Creates the thread-safe {@link CloseableHttpClient} backed by the connection pool.
     *
     * @param connectionManager the pooling manager.
     * @return configured CloseableHttpClient.
     */
    @Bean(destroyMethod = "close")
    public CloseableHttpClient pooledCloseableHttpClient(
            final PoolingHttpClientConnectionManager connectionManager) {
        final RequestConfig requestConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(Timeout.ofMilliseconds(connectionRequestTimeoutMs))
                .setResponseTimeout(Timeout.ofMilliseconds(socketTimeoutMs))
                .build();

        return HttpClients.custom()
                .setConnectionManager(connectionManager)
                .setDefaultRequestConfig(requestConfig)
                .evictExpiredConnections()
                .evictIdleConnections(TimeValue.ofSeconds(idleEvictionSeconds))
                .build();
    }

    /**
     * Creates a {@link ClientHttpRequestFactory} using the pooled Apache HTTP client.
     *
     * @param httpClient the pooled CloseableHttpClient.
     * @return configured ClientHttpRequestFactory.
     */
    @Bean
    public ClientHttpRequestFactory clientHttpRequestFactory(final CloseableHttpClient httpClient) {
        return new HttpComponentsClientHttpRequestFactory(httpClient);
    }

    /**
     * Customizer for {@link RestTemplateBuilder} to use the pooled Apache HTTP client factory.
     *
     * @param httpClient the pooled CloseableHttpClient.
     * @return RestTemplateCustomizer bean.
     */
    @Bean
    public RestTemplateCustomizer pooledRestTemplateCustomizer(final CloseableHttpClient httpClient) {
        return restTemplate -> restTemplate.setRequestFactory(new HttpComponentsClientHttpRequestFactory(httpClient));
    }

    /**
     * Fallback bean for {@link RestTemplateBuilder} when auto-configuration is not loaded.
     *
     * <p>Accepts all {@link RestTemplateCustomizer} beans via {@link ObjectProvider} to avoid
     * {@code NoUniqueBeanDefinitionException} when multiple customizers are present (e.g.
     * {@code pooledRestTemplateCustomizer} and {@code observationRestTemplateCustomizer}).</p>
     *
     * @param customizers provider of all available RestTemplateCustomizer beans.
     * @return configured RestTemplateBuilder.
     */
    @Bean
    @ConditionalOnMissingBean
    public RestTemplateBuilder restTemplateBuilder(
            final ObjectProvider<RestTemplateCustomizer> customizers) {
        return new RestTemplateBuilder(
                customizers.orderedStream().toArray(RestTemplateCustomizer[]::new));
    }
}
