package com.utn.socialnotifications.notifications.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.support.Organizations;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * The SSE re-dispatch runs on Tomcat. MockMvc never enters {@code CoyoteAdapter.asyncDispatch}.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.notifications.stream.heartbeat-interval=200",
        "app.notifications.stream.timeout=800"
})
class NotificationStreamAsyncSecurityTest {

    private static final String USER = "11111111-1111-1111-1111-111111111111";

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @LocalServerPort
    private int port;

    @Test
    void anAnonymousStreamIsRejected() throws Exception {
        HttpResponse<String> response = client.send(get("/api/notifications/stream").build(),
                HttpResponse.BodyHandlers.ofString());

        assertEquals(401, response.statusCode());
    }

    @Test
    void aServicePrincipalCannotOpenTheStream() throws Exception {
        HttpRequest request = get("/api/notifications/stream")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, "ms-1")
                .header(IdentityHeaders.SERVICE_SCOPES, "MS")
                .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(403, response.statusCode());
    }

    @Test
    void anAuthenticatedUserMustHaveOrganizationContextToOpenTheStream() throws Exception {
        HttpRequest request = get("/api/notifications/stream")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, USER)
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header("Accept", "text/event-stream")
                .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertEquals(404, response.statusCode());
    }

    @Test
    void aClosedClientAndATimeoutDoNotDenyTheAsyncDispatch() throws Exception {
        ListAppender<ILoggingEvent> logs = attach();
        try {
            HttpRequest request = userStream();
            HttpResponse<InputStream> opened = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200, opened.statusCode());
            assertTrue(opened.body().readNBytes(8).length > 0);
            opened.body().close();
            Thread.sleep(500);

            HttpResponse<InputStream> timed = client.send(userStream(), HttpResponse.BodyHandlers.ofInputStream());
            assertEquals(200, timed.statusCode());
            timed.body().readNBytes(8);
            Thread.sleep(1200);
            timed.body().close();
        } finally {
            detach(logs);
        }

        assertFalse(logs.list.stream().anyMatch(NotificationStreamAsyncSecurityTest::isAsyncDenial),
                () -> logs.list.stream().map(ILoggingEvent::getFormattedMessage).toList().toString());
    }

    private HttpRequest userStream() {
        return get("/api/notifications/stream")
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, USER)
                .header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString())
                .header("Accept", "text/event-stream")
                .build();
    }

    private HttpRequest.Builder get(final String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(5))
                .GET();
    }

    private static ListAppender<ILoggingEvent> attach() {
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        return appender;
    }

    private static void detach(final ListAppender<ILoggingEvent> appender) {
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        root.detachAppender(appender);
    }

    private static boolean isAsyncDenial(final ILoggingEvent event) {
        String message = event.getFormattedMessage();
        if (message.contains("Access Denied") || message.contains("Unable to handle the Spring Security Exception")) {
            return true;
        }
        return event.getThrowableProxy() != null
                && event.getThrowableProxy().getClassName().contains("AuthorizationDeniedException");
    }
}
