package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.support.TokenStubs;
import ar.edu.utn.frc.tup.p4.configs.AccountingClientProperties;
import ar.edu.utn.frc.tup.p4.configs.ServiceTokenProperties;
import ar.edu.utn.frc.tup.p4.dtos.accounting.AccountingEquipSummaryDto;
import ar.edu.utn.frc.tup.p4.exceptions.AccountingServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ServiceTokenUnavailableException;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Exercises the real Accounting client against a local HTTP server standing
 * in for the Gateway (US-6268 T01). Every answer that does not prove the
 * student's lives fails closed with {@link AccountingServiceUnavailableException},
 * except Accounting's own {@code ACCOUNT_NOT_FOUND}. The token comes from a
 * stub {@link ServiceTokenProvider} through the real
 * {@link ServiceTokenBearerInterceptor} bound to the Accounting destination
 * (US-5193 T09).
 */
class GatewayAccountingEquipSummaryClientTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";
    private static final String STUDENT_ID = "usr-student-001";
    private static final String EXPECTED_PATH =
            "/api/accounting/courses/COURSE_PROG4_2026/accounts/usr-student-001/equip-summary";
    private static final String AUDIENCE = ServiceTokenProperties.DEFAULT_ACCOUNTING_AUDIENCE;
    private static final String SCOPE = ServiceTokenProperties.DEFAULT_ACCOUNTING_SCOPE;
    private static final String SCOPE_PROPERTY = "market.service-token.accounting-scope";
    private static final String SUMMARY = "{\"currentLives\":2,\"reservedLives\":1,\"equippedItems\":[]}";
    private static final String FIRST_TOKEN = "first-accounting-token";
    private static final String SECOND_TOKEN = "second-accounting-token";

    private final ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
    private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();
    private final List<String> authorizations = new CopyOnWriteArrayList<>();
    private final AtomicReference<String> requestedPath = new AtomicReference<>();
    private HttpServer server;
    private long delayMillis;

    @BeforeEach
    void startServer() throws IOException {
        when(TokenStubs.token(provider, AUDIENCE, SCOPE)).thenReturn(FIRST_TOKEN, SECOND_TOKEN);
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            requestedPath.set(exchange.getRequestURI().getPath());
            authorizations.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            sleep(delayMillis);
            Reply reply = replies.size() > 1 ? replies.poll() : replies.peek();
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(reply.status(), bytes.length == 0 ? -1 : bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            } catch (IOException ignored) {
                // client already gave up (timeout scenario)
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    @DisplayName("Given Accounting answers 200, when the summary is read, then the lives are mapped and the "
            + "Accounting token is sent")
    void readsSummaryWithServiceToken() {
        respond(200, SUMMARY);

        Optional<AccountingEquipSummaryDto> summary = client().getEquipSummary(COURSE_ID, STUDENT_ID);

        assertThat(summary).contains(new AccountingEquipSummaryDto(2, 1));
        assertThat(requestedPath.get()).isEqualTo(EXPECTED_PATH);
        assertThat(authorizations).containsExactly("Bearer " + FIRST_TOKEN);
        TokenStubs.token(verify(provider), AUDIENCE, SCOPE);
    }

    @Test
    @DisplayName("Given Accounting answers 404 ACCOUNT_NOT_FOUND, when the summary is read, then it is empty")
    void accountNotFoundIsEmpty() {
        respond(404, "{\"status\":404,\"error\":\"ACCOUNT_NOT_FOUND\",\"message\":\"Cuenta inexistente\"}");

        assertThat(client().getEquipSummary(COURSE_ID, STUDENT_ID)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"error\":\"RESOURCE_NOT_FOUND\"}", "{}", "not json", ""})
    @DisplayName("Given any other 404 (missing route, Gateway without the route, unreadable body), then it fails closed")
    void otherNotFoundIsUnavailable(String body) {
        respond(404, body);

        assertThatThrownBy(() -> client().getEquipSummary(COURSE_ID, STUDENT_ID))
                .isInstanceOf(AccountingServiceUnavailableException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"reservedLives\":0}", "{\"currentLives\":-1}", "{\"currentLives\":", "null"})
    @DisplayName("Given a 200 without a valid currentLives (empty, missing, negative, malformed), then it fails closed")
    void invalidSuccessBodyIsUnavailable(String body) {
        respond(200, body);

        assertThatThrownBy(() -> client().getEquipSummary(COURSE_ID, STUDENT_ID))
                .isInstanceOf(AccountingServiceUnavailableException.class);
    }

    @ParameterizedTest
    @CsvSource({"500", "503"})
    @DisplayName("Given Accounting answers 5xx, when the summary is read, then AccountingServiceUnavailableException "
            + "is thrown")
    void errorStatusIsUnavailable(int status) {
        respond(status, "{}");

        assertThatThrownBy(() -> client().getEquipSummary(COURSE_ID, STUDENT_ID))
                .isInstanceOf(AccountingServiceUnavailableException.class);
    }

    @Test
    @DisplayName("Given Accounting answers 401, when the summary is read, then the request is not retried (the shared "
            + "provider has no invalidation) and the call fails closed")
    void unauthorizedIsNotRetried() {
        respond(401, "{}");
        respond(200, SUMMARY);

        assertThatThrownBy(() -> client().getEquipSummary(COURSE_ID, STUDENT_ID))
                .isInstanceOf(AccountingServiceUnavailableException.class);
        assertThat(authorizations).containsExactly("Bearer " + FIRST_TOKEN);
    }

    @ParameterizedTest(name = "status {0}: {1} request(s)")
    @CsvSource({"401, 1", "403, 1"})
    @DisplayName("Given Accounting rejects the token, then it is never retried and the call fails closed")
    void rejectedTokenIsUnavailable(int status, int requests) {
        respond(status, "{}");

        assertThatThrownBy(() -> client().getEquipSummary(COURSE_ID, STUDENT_ID))
                .isInstanceOf(AccountingServiceUnavailableException.class);
        assertThat(authorizations).hasSize(requests);
    }

    @Test
    @DisplayName("Given no service token can be obtained, then no request reaches Accounting and the call fails "
            + "closed keeping the cause")
    void tokenUnavailableIsUnavailable() {
        ServiceTokenUnavailableException cause = new ServiceTokenUnavailableException("Service token unavailable");
        when(TokenStubs.token(provider, AUDIENCE, SCOPE)).thenThrow(cause);
        respond(200, SUMMARY);

        assertThatThrownBy(() -> client().getEquipSummary(COURSE_ID, STUDENT_ID))
                .isInstanceOf(AccountingServiceUnavailableException.class)
                .hasCause(cause);
        assertThat(authorizations).isEmpty();
    }

    @Test
    @DisplayName("Given Accounting answers 403, then the log points at APP_CLIENT_SECRET and the scope property, never "
            + "at the token, a hardcoded scope or ACCOUNTING_SERVICE_TOKEN")
    void rejectedTokenLogNamesTheConfigurationToCheck() {
        respond(403, "{}");
        Logger logger = (Logger) LoggerFactory.getLogger(GatewayAccountingEquipSummaryClient.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatThrownBy(() -> client().getEquipSummary(COURSE_ID, STUDENT_ID))
                    .isInstanceOf(AccountingServiceUnavailableException.class);
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).singleElement().satisfies(event -> {
            assertThat(event.getFormattedMessage())
                    .contains("APP_CLIENT_SECRET", SCOPE_PROPERTY)
                    .doesNotContain(FIRST_TOKEN, SCOPE, "ACCOUNTING_SERVICE_TOKEN");
            assertThat(Arrays.toString(event.getArgumentArray())).doesNotContain(FIRST_TOKEN);
            assertThat(event.getThrowableProxy()).isNull();
        });
    }

    @Test
    @DisplayName("Given Accounting answers slower than the read timeout, then AccountingServiceUnavailableException is thrown")
    void readTimeoutIsUnavailable() {
        delayMillis = 1500;
        respond(200, "{\"currentLives\":0}");

        assertThatThrownBy(() -> client().getEquipSummary(COURSE_ID, STUDENT_ID))
                .isInstanceOf(AccountingServiceUnavailableException.class);
    }

    @Test
    @DisplayName("Given nothing listens on the Gateway port, when the summary is read, then AccountingServiceUnavailableException is thrown")
    void connectionFailureIsUnavailable() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        GatewayAccountingEquipSummaryClient client = new GatewayAccountingEquipSummaryClient(
                RestClient.builder().baseUrl("http://localhost:" + closedPort).build(), properties(), interceptor());

        assertThatThrownBy(() -> client.getEquipSummary(COURSE_ID, STUDENT_ID))
                .isInstanceOf(AccountingServiceUnavailableException.class);
    }

    private static AccountingClientProperties properties() {
        AccountingClientProperties properties = new AccountingClientProperties();
        properties.setConnectTimeoutMs(500);
        properties.setReadTimeoutMs(300);
        return properties;
    }

    private ServiceTokenBearerInterceptor interceptor() {
        return new ServiceTokenBearerInterceptor(provider, AUDIENCE, SCOPE);
    }

    private GatewayAccountingEquipSummaryClient client() {
        RestClient gateway = RestClient.builder()
                .baseUrl("http://localhost:" + server.getAddress().getPort())
                .build();
        return new GatewayAccountingEquipSummaryClient(gateway, properties(), interceptor());
    }

    /**
     * Queues one answer; the last queued answer repeats for every later request.
     */
    private void respond(int status, String body) {
        replies.add(new Reply(status, body));
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private record Reply(int status, String body) { }
}
