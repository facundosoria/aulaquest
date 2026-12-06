package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.time.Duration;

/**
 * Clientes HTTP salientes. Boot 4 no autoconfigura un {@code RestClient.Builder}
 * solo porque este starter-web, asi que se declara explicitamente: sin este bean
 * el contexto no arranca y falla con UnsatisfiedDependencyException en cada
 * cliente que lo pida.
 */
@Configuration
@EnableConfigurationProperties({GitHubRepositoryProperties.class, GitHubArchiveProperties.class})
@SuppressWarnings("PMD.CommentSize")
public class HttpClientConfig {

    /** Gateway calls use a short timeout so they do not block request threads. */
    private static final Duration GATEWAY_TIMEOUT = Duration.ofSeconds(3);
    /** Backoffice parameter reads/validation may take longer than ordinary calls. */
    private static final Duration BACKOFFICE_TIMEOUT = Duration.ofSeconds(10);
    /** GitHub rejects calls without a User-Agent. */
    private static final String GITHUB_USER_AGENT = "tpi-course-service";
    /** Header that pins the version of the GitHub REST API. */
    private static final String GITHUB_API_VERSION_HEADER = "X-GitHub-Api-Version";
    /** Version of the GitHub REST API the client was written against. */
    private static final String GITHUB_API_VERSION = "2022-11-28";


    /**
     * Builder sin baseUrl: cada cliente fija el suyo, y micro-a-micro siempre es
     * el del gateway.
     *
     * @return builder de RestClient
     */
    @Bean
    public RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }

    // Propaga traceparent y X-Request-Id: sin eso el gateway abre una traza nueva
    // y la correlacion se corta justo en el salto entre micros.
    /**
     * Cliente para llamar a otros microservicios, siempre al gateway.
     *
     * @param builder builder compartido
     * @param gatewayUrl URL base del gateway
     * @return cliente HTTP apuntado al gateway
     */
    @Bean
    @Primary
    public RestClient gatewayRestClient(RestClient.Builder builder,
            @Value("${app.gateway-url}") String gatewayUrl) {
        return configuredClient(builder, gatewayUrl, GATEWAY_TIMEOUT);
    }

    /**
     * Cliente para consultar la calibracion activa de LLM. Usa un timeout mas
     * corto que el resto de las llamadas porque corre dentro del toggle.
     *
     * @param builder builder compartido
     * @param gatewayUrl URL base del gateway
     * @param timeoutMillis tope de espera de la consulta
     * @return cliente HTTP apuntado al gateway
     */
    @Bean
    public RestClient llmRestClient(RestClient.Builder builder,
            @Value("${app.gateway-url}") String gatewayUrl,
            @Value("${app.llm.timeout-ms:1500}") long timeoutMillis) {
        return configuredClient(builder, gatewayUrl, Duration.ofMillis(timeoutMillis));
    }

    private RestClient configuredClient(RestClient.Builder builder, String gatewayUrl, Duration timeout) {
        return builder
                .baseUrl(gatewayUrl)
                .requestFactory(timeoutRequestFactory(timeout))
                .requestInterceptor((request, body, execution) -> {
                    if (RequestContextHolder.getRequestAttributes()
                            instanceof ServletRequestAttributes attributes) {
                        HttpServletRequest incoming = attributes.getRequest();
                        copyHeader(incoming, request, "traceparent");
                        copyHeader(incoming, request, IdentityHeaders.REQUEST_ID);
                    }
                    return execution.execute(request, body);
                })
                .build();
    }

    /**
     * Rest client dedicated to the Backoffice parameter integration.
     *
     * @param builder shared RestClient builder
     * @param gatewayUrl gateway base URL
     * @return client with the Backoffice-specific timeout
     */
    @Bean
    @Qualifier("backofficeRestClient")
    public RestClient backofficeRestClient(RestClient.Builder builder,
            @Value("${app.gateway-url}") String gatewayUrl) {
        return configuredClient(builder, gatewayUrl, BACKOFFICE_TIMEOUT);
    }

    /**
     * Client for the public GitHub REST API. It never goes through the gateway
     * and carries the read-only token only when one is configured.
     *
     * @param properties GitHub repository settings
     * @return client pointed at the GitHub API
     */
    @Bean
    @Qualifier("githubRestClient")
    public RestClient githubRestClient(GitHubRepositoryProperties properties) {
        // Its own builder: the shared one carries the gateway's base URL and
        // interceptor, which must not reach GitHub.
        RestClient.Builder github = RestClient.builder()
                .requestFactory(timeoutRequestFactory(properties.timeout()));
        return githubDefaults(github, properties).build();
    }

    /**
     * Client for GitHub's raw file host. Files of public repositories need no
     * token, so none is sent there.
     *
     * @param properties GitHub repository settings
     * @return client pointed at the raw file host
     */
    @Bean
    @Qualifier("githubRawRestClient")
    public RestClient githubRawRestClient(GitHubRepositoryProperties properties) {
        return RestClient.builder()
                .requestFactory(timeoutRequestFactory(properties.timeout()))
                .baseUrl(properties.rawBaseUrl())
                .defaultHeader(HttpHeaders.USER_AGENT, GITHUB_USER_AGENT)
                .build();
    }

    /**
     * Client that downloads a private repository with the teacher's token. It
     * never follows a redirect by itself: the archive is served from another
     * host, which must not receive the token. It carries no token of its own.
     *
     * @param properties GitHub repository settings
     * @param archive download settings
     * @return client pointed at the GitHub API
     */
    @Bean
    @Qualifier("githubArchiveRestClient")
    public RestClient githubArchiveRestClient(GitHubRepositoryProperties properties,
                                              GitHubArchiveProperties archive) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory() {
            @Override
            protected void prepareConnection(HttpURLConnection connection, String httpMethod) throws IOException {
                super.prepareConnection(connection, httpMethod);
                connection.setInstanceFollowRedirects(false);
            }
        };
        factory.setConnectTimeout(archive.timeout());
        factory.setReadTimeout(archive.timeout());
        return RestClient.builder()
                .requestFactory(factory)
                .baseUrl(properties.apiBaseUrl())
                .defaultHeader(HttpHeaders.USER_AGENT, GITHUB_USER_AGENT)
                .defaultHeader(GITHUB_API_VERSION_HEADER, GITHUB_API_VERSION)
                .build();
    }

    /**
     * Points a builder at GitHub with the headers every call needs.
     *
     * @param builder builder to configure
     * @param properties GitHub repository settings
     * @return the same builder
     */
    static RestClient.Builder githubDefaults(RestClient.Builder builder, GitHubRepositoryProperties properties) {
        builder.baseUrl(properties.apiBaseUrl())
                .defaultHeader(HttpHeaders.USER_AGENT, GITHUB_USER_AGENT)
                .defaultHeader(GITHUB_API_VERSION_HEADER, GITHUB_API_VERSION);
        if (properties.authenticated()) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + properties.token());
        }
        return builder;
    }

    private SimpleClientHttpRequestFactory timeoutRequestFactory(Duration timeout) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(timeout);
        factory.setReadTimeout(timeout);
        return factory;
    }

    private void copyHeader(HttpServletRequest incoming, HttpRequest outgoing, String header) {
        String value = incoming.getHeader(header);
        if (value != null && !value.isBlank()) {
            outgoing.getHeaders().set(header, value);
        }
    }
}
