package com.utn.socialnotifications.notifications.terms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import com.utn.socialnotifications.chat.directory.DirectoryBatchEntry;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import com.utn.socialnotifications.notifications.listener.UserLifecycleEventsListener;
import com.utn.socialnotifications.notifications.repository.ProcessedEventRepository;
import com.utn.socialnotifications.notifications.service.PasswordChangedEventHandler;
import com.utn.socialnotifications.notifications.service.StudentProfileProjectionService;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * End-to-end test of the terms notices (issue #223): a raw {@code users.events} record, as tpi-users
 * publishes it (event type with underscores), goes through the listener routing, the trigger catalog and
 * the approved templates of V63, the real tpi-users adapter ({@link HttpActiveUserDirectory}) against a
 * stub of {@code GET /api/users/active-ids}, and ends as rows in {@code user_notifications} on PostgreSQL.
 *
 * <p>The stub serves three active users of different roles, two per page, so the fan-out has to follow
 * the pagination. Skipped when Docker is not available.</p>
 */
@DisplayName("#223 - Terms notices end to end (users.events -> tpi-users active-ids -> bell)")
@SuppressWarnings({"PMD.CommentSize", "PMD.AtLeastOneConstructor", "PMD.AvoidDuplicateLiterals",
        "PMD.TooManyStaticImports"})
class TermsNotificationsEndToEndIntegrationTest extends ChatPostgresIntegrationTest {

    private static final String TOKEN = "e2e-token";
    private static final UUID STUDENT = UUID.fromString("e2e00000-0000-4000-8000-000000000001");
    private static final UUID PROFESSOR = UUID.fromString("e2e00000-0000-4000-8000-000000000002");
    private static final UUID ADMIN = UUID.fromString("e2e00000-0000-4000-8000-000000000003");
    private static final List<UUID> ACTIVE_USERS = List.of(STUDENT, PROFESSOR, ADMIN);
    private static final int PAGE_SIZE = 2;

    /** Requests the stub received: query string and Authorization header. */
    private static final List<String> REQUESTS = new CopyOnWriteArrayList<>();

    /** Organization-scoped Users directory requests received by the stub. */
    private static final List<String> BY_IDS_REQUESTS = new CopyOnWriteArrayList<>();

    /** JSON mapper for the Users stub request and response bodies. */
    private static final ObjectMapper USERS_STUB_MAPPER = new ObjectMapper();

    /** Stub of tpi-users. */
    private static final HttpServer USERS = startUsersStub();

    @MockitoBean
    private ServiceTokenProvider tokenProvider;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private PasswordChangedEventHandler passwordChangedEventHandler;

    @Autowired
    private StudentProfileProjectionService studentProfileProjectionService;

    @Autowired
    private TermsNotificationService termsNotificationService;

    @Autowired
    private ActiveUserDirectory activeUserDirectory;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UserLifecycleEventsListener listener;

    @DynamicPropertySource
    static void usersStubProperties(final DynamicPropertyRegistry registry) {
        registry.add("app.chat.directory.endpoint",
                () -> "http://localhost:" + USERS.getAddress().getPort() + "/api/users");
        registry.add("app.notifications.terms.active-users.endpoint",
                () -> "http://localhost:" + USERS.getAddress().getPort() + "/api/users/active-ids");
        registry.add("app.notifications.terms.active-users.retry-delay-ms", () -> "1");
        registry.add("app.notifications.terms.fan-out-page-size", () -> String.valueOf(PAGE_SIZE));
    }

    @AfterAll
    static void stopUsersStub() {
        USERS.stop(0);
    }

    @BeforeEach
    void setUp() {
        REQUESTS.clear();
        BY_IDS_REQUESTS.clear();
        when(tokenProvider.token(anyString(), anyCollection(), isNull(), any())).thenReturn(TOKEN);
        // The listener is @Profile("kafka"); it is built here with the real beans so the test runs
        // without a broker and still goes through the same routing as a consumed record.
        listener = new UserLifecycleEventsListener(objectMapper, processedEventRepository,
                passwordChangedEventHandler, studentProfileProjectionService, termsNotificationService,
                org.mockito.Mockito.mock(com.utn.socialnotifications.chat.directory.global.DirectoryPersonSync.class));
    }

    @Test
    @DisplayName("the application wires the tpi-users adapter, so the fan-out is not skipped")
    void theAdapterIsWired() {
        assertTrue(activeUserDirectory instanceof HttpActiveUserDirectory);
        assertTrue(activeUserDirectory.isConfigured());
    }

    @Test
    @DisplayName("TERMS_VERSION_SCHEDULED creates one notice per active user of any role; "
            + "TERMS_VERSION_SCHEDULE_CANCELLED archives the notices of that version_code")
    void scheduledThenCancelled() {
        final String versionCode = "e2e-" + UUID.randomUUID().toString().substring(0, 8);
        final String otherVersion = versionCode + "-other";

        consume(UUID.randomUUID(), "TERMS_VERSION_SCHEDULED",
                "{\"version_code\":\"" + otherVersion + "\",\"effective_from\":\"2026-11-02T03:00:00.000Z\"}");
        final UUID scheduledId = UUID.randomUUID();
        final String scheduled = "{\"version_code\":\"" + versionCode
                + "\",\"effective_from\":\"2026-11-01T03:00:00.000Z\"}";
        consume(scheduledId, "TERMS_VERSION_SCHEDULED", scheduled);

        assertEquals(Map.of(STUDENT, 1, PROFESSOR, 1, ADMIN, 1),
                noticesPerUser("TERMS_VERSION_SCHEDULED", versionCode, false));
        assertTrue(REQUESTS.contains("page=0&size=2&organization_id=" + Organizations.ORG_A
                + "|Bearer " + TOKEN), REQUESTS::toString);
        assertTrue(REQUESTS.contains("page=1&size=2&organization_id=" + Organizations.ORG_A
                + "|Bearer " + TOKEN), REQUESTS::toString);
        assertTrue(BY_IDS_REQUESTS.contains("POST /api/users/by-ids?organization_id=" + Organizations.ORG_A
                + "|Bearer " + TOKEN), BY_IDS_REQUESTS::toString);
        verify(tokenProvider, org.mockito.Mockito.atLeastOnce())
                .token("users-service", java.util.List.of(HttpActiveUserDirectory.SCOPE_ACTIVE_IDS), null,
                        Organizations.ORG_A);
        assertEquals("/profile", jdbcTemplate.queryForObject(
                "SELECT DISTINCT target_url FROM user_notifications WHERE reference_key = ?",
                String.class, versionCode));
        assertTrue(jdbcTemplate.queryForObject(
                "SELECT body FROM user_notifications WHERE reference_key = ? AND user_id = ?",
                String.class, versionCode, STUDENT).contains("01/11/2026"));

        // The same record delivered again does not duplicate the notices.
        consume(scheduledId, "TERMS_VERSION_SCHEDULED", scheduled);
        assertEquals(3, count("TERMS_VERSION_SCHEDULED", versionCode, false));

        consume(UUID.randomUUID(), "TERMS_VERSION_SCHEDULE_CANCELLED", "{\"version_code\":\"" + versionCode + "\"}");

        assertEquals(0, count("TERMS_VERSION_SCHEDULED", versionCode, false));
        assertEquals(3, count("TERMS_VERSION_SCHEDULED", versionCode, true));
        assertEquals(Map.of(STUDENT, 1, PROFESSOR, 1, ADMIN, 1),
                noticesPerUser("TERMS_VERSION_SCHEDULE_CANCELLED", versionCode, false));
        // Other versions keep their notices.
        assertEquals(3, count("TERMS_VERSION_SCHEDULED", otherVersion, false));
    }

    private void consume(final UUID eventId, final String eventType, final String payload) {
        final String record = """
                {
                  "event_id": "%s",
                  "event_type": "%s",
                  "event_version": 1,
                  "timestamp": "2026-10-19T12:00:00.000Z",
                  "producer": "tema-01-users-service",
                  "payload": %s,
                  "organization_id": "%s"
                }
                """.formatted(eventId, eventType, payload, Organizations.ORG_A);
        final Acknowledgment acknowledgment = mock(Acknowledgment.class);
        listener.onUserEvent(record, acknowledgment);
        verify(acknowledgment).acknowledge();
    }

    private int count(final String notificationType, final String versionCode, final boolean archived) {
        final Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM user_notifications WHERE notification_type = ? AND reference_key = ?"
                        + " AND archived = ?",
                Integer.class, notificationType, versionCode, archived);
        return rows == null ? 0 : rows;
    }

    private Map<UUID, Integer> noticesPerUser(final String notificationType, final String versionCode,
                                              final boolean archived) {
        final Map<UUID, Integer> result = new java.util.HashMap<>();
        jdbcTemplate.query(
                "SELECT user_id, COUNT(*) AS n FROM user_notifications WHERE notification_type = ?"
                        + " AND reference_key = ? AND archived = ? GROUP BY user_id",
                row -> {
                    result.put(row.getObject("user_id", UUID.class), row.getInt("n"));
                },
                notificationType, versionCode, archived);
        return result;
    }

    private static HttpServer startUsersStub() {
        try {
            final HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            server.createContext("/api/users/active-ids", TermsNotificationsEndToEndIntegrationTest::serve);
            server.createContext("/api/users/by-ids", TermsNotificationsEndToEndIntegrationTest::serveByIds);
            server.start();
            return server;
        } catch (IOException ex) {
            throw new IllegalStateException("Could not start the tpi-users stub", ex);
        }
    }

    private static void serve(final HttpExchange exchange) throws IOException {
        final String query = exchange.getRequestURI().getQuery();
        REQUESTS.add(query + "|" + exchange.getRequestHeaders().getFirst("Authorization"));
        int page = 0;
        int size = 100;
        for (String pair : query.split("&")) {
            final String[] kv = pair.split("=", 2);
            if ("page".equals(kv[0])) {
                page = Integer.parseInt(kv[1]);
            } else if ("size".equals(kv[0])) {
                size = Integer.parseInt(kv[1]);
            }
        }
        final int from = Math.min(page * size, ACTIVE_USERS.size());
        final int to = Math.min(from + size, ACTIVE_USERS.size());
        final int totalPages = (ACTIVE_USERS.size() + size - 1) / size;
        final StringBuilder content = new StringBuilder();
        for (UUID id : ACTIVE_USERS.subList(from, to)) {
            content.append(content.isEmpty() ? "" : ",").append('"').append(id).append('"');
        }
        final byte[] body = ("{\"content\":[" + content + "],\"page\":" + page + ",\"size\":" + size
                + ",\"total_elements\":" + ACTIVE_USERS.size() + ",\"total_pages\":" + totalPages + "}")
                .getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private static void serveByIds(final HttpExchange exchange) throws IOException {
        final String uri = exchange.getRequestURI().toString();
        BY_IDS_REQUESTS.add(exchange.getRequestMethod() + " " + uri + "|"
                + exchange.getRequestHeaders().getFirst("Authorization"));
        final JsonNode request = USERS_STUB_MAPPER.readTree(exchange.getRequestBody());
        final List<DirectoryBatchEntry> entries = new ArrayList<>();
        for (JsonNode userId : request.path("user_ids")) {
            entries.add(new DirectoryBatchEntry(UUID.fromString(userId.asText()), true,
                    "Test", "User", "STUDENT", "ACTIVE"));
        }
        final byte[] body = USERS_STUB_MAPPER.writeValueAsBytes(entries);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }
}
