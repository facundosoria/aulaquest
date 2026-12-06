package ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.github;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderAuthException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderClientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderNotFoundException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderRateLimitException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.ProviderTransientException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.RepositoryConflictException;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.WorkspaceGitProperties;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit check of the HTTP status to module exception mapping of the shared REST
 * client, including every branch of the Retry-After parsing. The client is
 * built on a request interceptor that throws a crafted response, so every
 * branch, even the one with absent response headers, can be exercised without
 * a real provider.
 */
class AbstractRestGitClientTest {

    private static final ParameterizedTypeReference<String> STRING_TYPE =
            new ParameterizedTypeReference<>() {
            };

    private static final String PATH = "/repos/owner/repo";

    private static final long DEFAULT_RETRY_AFTER_SECONDS = 60L;

    @Test
    void mapsUnauthorizedToAnAuthException() {
        assertThatThrownBy(() -> clientThrowing(response(401, new HttpHeaders())).getBody(PATH))
                .isInstanceOf(ProviderAuthException.class)
                .hasMessageContaining("missing or expired");
    }

    @Test
    void mapsForbiddenToAnAuthExceptionWithThePermissionDetail() {
        assertThatThrownBy(() -> clientThrowing(response(403, new HttpHeaders())).getBody(PATH))
                .isInstanceOf(ProviderAuthException.class)
                .hasMessageContaining("write permission");
    }

    @Test
    void mapsANotFoundOnTheCheckedGetToANotFoundException() {
        assertThatThrownBy(() -> clientThrowing(response(404, new HttpHeaders())).getBody(PATH))
                .isInstanceOf(ProviderNotFoundException.class)
                .isInstanceOf(ProviderClientException.class);
    }

    @Test
    void mapsConflictToAConflictException() {
        assertThatThrownBy(() -> clientThrowing(response(409, new HttpHeaders())).getBody(PATH))
                .isInstanceOf(RepositoryConflictException.class);
    }

    @Test
    void mapsRateLimitWithAValidRetryAfterHeader() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "42");

        assertThatThrownBy(() -> clientThrowing(response(429, headers)).getBody(PATH))
                .isInstanceOf(ProviderRateLimitException.class)
                .satisfies(exception -> assertThat(((ProviderRateLimitException) exception).getRetryAfterSeconds())
                        .isEqualTo(42L));
    }

    @Test
    void mapsRateLimitWithoutAHeaderToTheDefaultWait() {
        assertRateLimitWithDefaultWait(new HttpHeaders());
    }

    @Test
    void mapsRateLimitWithABlankHeaderToTheDefaultWait() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "  ");

        assertRateLimitWithDefaultWait(headers);
    }

    @Test
    void mapsRateLimitWithANonNumericHeaderToTheDefaultWait() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "soon");

        assertRateLimitWithDefaultWait(headers);
    }

    @Test
    void mapsRateLimitWithAbsentResponseHeadersToTheDefaultWait() {
        assertRateLimitWithDefaultWait(null);
    }

    @Test
    void mapsServerErrorsToATransientException() {
        assertThatThrownBy(() -> clientThrowing(response(500, new HttpHeaders())).getBody(PATH))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void mapsTheOtherClientErrorsToAClientException() {
        assertThatThrownBy(() -> clientThrowing(response(400, new HttpHeaders())).getBody(PATH))
                .isInstanceOf(ProviderClientException.class);
    }

    @Test
    void aRejectionLogsTheProviderExplanationCutShortAndNeverTheHeaders() {
        Logger logger = (Logger) LoggerFactory.getLogger(AbstractRestGitClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.set(HttpHeaders.AUTHORIZATION, "Bearer ghs_secret_token_value");
            String body = "{\"message\":\"Invalid tree info\",\n  \"detail\":\"" + "x".repeat(600) + "\"}";
            RestClientResponseException rejected = new RestClientResponseException("rejected", 422, "status",
                    headers, body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);

            assertThatThrownBy(() -> clientThrowing(rejected).getBody(PATH))
                    .isInstanceOf(ProviderClientException.class);

            String logged = appender.list.stream().map(ILoggingEvent::getFormattedMessage)
                    .reduce("", (left, right) -> left + right);
            assertThat(logged).contains("status 422", "Invalid tree info").doesNotContain("\n")
                    .doesNotContain("ghs_secret_token_value").endsWith("...");
            assertThat(logged.length()).isLessThan(500);
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    void mapsAConnectionFailureToATransientException() {
        assertThatThrownBy(() -> clientThrowing(new ResourceAccessException("timeout")).getBody(PATH))
                .isInstanceOf(ProviderTransientException.class);
    }

    @Test
    void getOptionalTurnsANotFoundIntoEmpty() {
        assertThat(clientThrowing(response(404, new HttpHeaders())).getOptionalBody(PATH)).isEmpty();
    }

    @Test
    void getOptionalMapsTheOtherErrorsToModuleExceptions() {
        assertThatThrownBy(() -> clientThrowing(response(500, new HttpHeaders())).getOptionalBody(PATH))
                .isInstanceOf(ProviderTransientException.class);
        assertThatThrownBy(() -> clientThrowing(response(401, new HttpHeaders())).getOptionalBody(PATH))
                .isInstanceOf(ProviderAuthException.class);
        assertThatThrownBy(() -> clientThrowing(new ResourceAccessException("timeout")).getOptionalBody(PATH))
                .isInstanceOf(ProviderTransientException.class);
    }

    private static void assertRateLimitWithDefaultWait(HttpHeaders headers) {
        assertThatThrownBy(() -> clientThrowing(response(429, headers)).getBody(PATH))
                .isInstanceOf(ProviderRateLimitException.class)
                .satisfies(exception -> assertThat(((ProviderRateLimitException) exception).getRetryAfterSeconds())
                        .isEqualTo(DEFAULT_RETRY_AFTER_SECONDS));
    }

    private static TestRestGitClient clientThrowing(RuntimeException failure) {
        WorkspaceGitProperties properties = new WorkspaceGitProperties();
        properties.setRequestTimeoutMs(1000);
        RestClient.Builder builder = RestClient.builder()
                .requestInterceptor((request, body, execution) -> {
                    throw failure;
                });
        return new TestRestGitClient(builder, properties, "https://api.test");
    }

    private static RestClientResponseException response(int status, HttpHeaders headers) {
        return new RestClientResponseException("rejected", status, "status", headers,
                new byte[0], StandardCharsets.UTF_8);
    }

    /**
     * Minimal concrete client that exposes the protected GET helpers.
     */
    private static final class TestRestGitClient extends AbstractRestGitClient {

        private TestRestGitClient(RestClient.Builder clientBuilder, WorkspaceGitProperties properties, String baseUrl) {
            super(clientBuilder, properties, baseUrl);
        }

        private String getBody(String path) {
            return get(path, "credential", STRING_TYPE);
        }

        private Optional<String> getOptionalBody(String path) {
            return getOptional(path, "credential", STRING_TYPE);
        }
    }
}
