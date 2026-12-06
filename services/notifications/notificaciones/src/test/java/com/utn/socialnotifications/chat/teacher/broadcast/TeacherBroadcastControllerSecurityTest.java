package com.utn.socialnotifications.chat.teacher.broadcast;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.support.BroadcastHttpTestSupport;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Security and HTTP dispatch integration tests for {@link TeacherBroadcastController} (L5).
 */
@SuppressWarnings("PMD.CommentSize")
class TeacherBroadcastControllerSecurityTest extends BroadcastHttpTestSupport {

    private static final String BROADCAST_PATH = "/api/notifications/chat/teacher/broadcast";

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    private HttpResponse<String> post(final String path, final Object body, final Map<String, String> headers)
            throws IOException, InterruptedException {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)));
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static Map<String, String> user(final String roles, final UUID userId) {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString(),
                IdentityHeaders.USER_ID, userId.toString(),
                IdentityHeaders.USER_ROLES, roles);
    }

    @Test
    void rejectsAnonymousRequests() throws Exception {
        final BroadcastBatchRequest body = new BroadcastBatchRequest(List.of(UUID.randomUUID()), "Aviso", null);
        assertEquals(401, post(BROADCAST_PATH, body, Map.of()).statusCode());
    }

    @Test
    void rejectsStudentsFromBroadcasting() throws Exception {
        final UUID studentId = UUID.randomUUID();
        final BroadcastBatchRequest body = new BroadcastBatchRequest(List.of(UUID.randomUUID()), "Aviso", null);
        assertEquals(403, post(BROADCAST_PATH, body, user("STUDENT", studentId)).statusCode());
    }

    @Test
    void rejectsAdministratorsAndGestoresBecauseTheyHaveNoChat() throws Exception {
        final BroadcastBatchRequest body = new BroadcastBatchRequest(List.of(UUID.randomUUID()), "Aviso", null);
        assertEquals(403, post(BROADCAST_PATH, body, user("ADMIN", UUID.randomUUID())).statusCode());
        assertEquals(403, post(BROADCAST_PATH, body, user("GESTOR", UUID.randomUUID())).statusCode());
    }

    @Test
    void allowsProfessorAndReturnsCreated() throws Exception {
        final UUID teacherId = UUID.randomUUID();
        final UUID studentId = UUID.randomUUID();
        final BroadcastBatchRequest body = new BroadcastBatchRequest(List.of(studentId), "Aviso", "batch-prof");
        final BroadcastBatchResponse response = new BroadcastBatchResponse(
                "batch-prof", 1, 1, 0,
                List.of(new BroadcastRecipientResult(studentId, UUID.randomUUID(), UUID.randomUUID(),
                        BroadcastDeliveryStatus.SENT, null)));

        when(broadcastService.broadcast(any(), any(), any())).thenReturn(response);

        final HttpResponse<String> httpResponse = post(BROADCAST_PATH, body, user("PROFESSOR", teacherId));
        assertEquals(201, httpResponse.statusCode());
    }

    @Test
    void allowsTeacherAndReturnsCreated() throws Exception {
        final UUID teacherId = UUID.randomUUID();
        final UUID studentId = UUID.randomUUID();
        final BroadcastBatchRequest body = new BroadcastBatchRequest(List.of(studentId), "Aviso", "batch-1");
        final BroadcastBatchResponse response = new BroadcastBatchResponse(
                "batch-1", 1, 1, 0,
                List.of(new BroadcastRecipientResult(studentId, UUID.randomUUID(), UUID.randomUUID(), BroadcastDeliveryStatus.SENT, null)));

        when(broadcastService.broadcast(any(), any(), any())).thenReturn(response);

        final HttpResponse<String> httpResponse = post(BROADCAST_PATH, body, user("TEACHER", teacherId));
        assertEquals(201, httpResponse.statusCode());
    }
}
