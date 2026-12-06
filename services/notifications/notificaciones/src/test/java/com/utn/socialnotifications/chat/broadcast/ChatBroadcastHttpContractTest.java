package com.utn.socialnotifications.chat.broadcast;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.support.BroadcastHttpTestSupport;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * What a client of {@code /api/notifications/chat/broadcasts} sees over real HTTP, with the real
 * security filters and exception handlers and the service replaced: who may call, which identity the
 * service receives, the exact JSON of every answer and the status each refusal maps to. A change to
 * any of those breaks the front without a single unit test noticing.
 */
@SuppressWarnings("PMD.CommentSize")
class ChatBroadcastHttpContractTest extends BroadcastHttpTestSupport {

    private static final String PATH = "/api/notifications/chat/broadcasts";

    private final HttpClient client = HttpClient.newHttpClient();

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper json;

    private final UUID teacher = UUID.randomUUID();
    private final UUID student = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();
    private final UUID campaign = UUID.randomUUID();

    @Test
    void anonymousCallersAreRefusedOnEveryEndpoint() throws Exception {
        assertThat(call("POST", PATH, createBody(), Map.of()).statusCode()).isEqualTo(401);
        assertThat(call("GET", PATH, null, Map.of()).statusCode()).isEqualTo(401);
        assertThat(call("GET", PATH + "/" + campaign, null, Map.of()).statusCode()).isEqualTo(401);
        assertThat(call("GET", PATH + "/" + campaign + "/messages", null, Map.of()).statusCode()).isEqualTo(401);
        assertThat(call("POST", PATH + "/" + campaign + "/messages", Map.of("body", "x"), Map.of()).statusCode())
                .isEqualTo(401);
        assertThat(call("DELETE", PATH + "/" + campaign, null, Map.of()).statusCode()).isEqualTo(401);
        verifyNoInteractions(service);
    }

    @Test
    void aStudentCannotUseAnyEndpoint() throws Exception {
        final Map<String, String> asStudent = identity("STUDENT", student);

        assertThat(call("POST", PATH, createBody(), asStudent).statusCode()).isEqualTo(403);
        assertThat(call("GET", PATH, null, asStudent).statusCode()).isEqualTo(403);
        assertThat(call("GET", PATH + "/" + campaign, null, asStudent).statusCode()).isEqualTo(403);
        assertThat(call("GET", PATH + "/" + campaign + "/messages", null, asStudent).statusCode()).isEqualTo(403);
        assertThat(call("POST", PATH + "/" + campaign + "/messages", Map.of("body", "x"), asStudent).statusCode())
                .isEqualTo(403);
        assertThat(call("DELETE", PATH + "/" + campaign, null, asStudent).statusCode()).isEqualTo(403);
        verifyNoInteractions(service);
    }

    @Test
    void creatingAnswers201WithTheExactJsonTheFrontReads() throws Exception {
        final UUID messageId = UUID.randomUUID();
        final UUID channelId = UUID.randomUUID();
        final Instant at = Instant.parse("2026-11-12T10:00:00Z");
        final BroadcastMessageResponse message = new BroadcastMessageResponse(campaign, messageId, "Hola", at, 2, 1, 1,
                List.of(
                        new BroadcastRecipientResponse(student, course, channelId, UUID.randomUUID(),
                                BroadcastRecipientStatus.SENT, null),
                        new BroadcastRecipientResponse(UUID.randomUUID(), course, null, null,
                                BroadcastRecipientStatus.FAILED, "NOT_ELIGIBLE")));
        when(service.broadcast(eq(teacher), eq(ParticipantRole.PROFESSOR), eq(Organizations.ORG_A), any(), any()))
                .thenReturn(new BroadcastResponse(campaign, "Aviso", at, 2, List.of("Programación IV"), message));

        final HttpResponse<String> response = call("POST", PATH, createBody(), identity("PROFESSOR", teacher));

        assertThat(response.statusCode()).isEqualTo(201);
        final JsonNode body = json.readTree(response.body());
        assertThat(body.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("broadcast_id", "name", "created_at", "recipient_count", "course_names",
                        "message");
        assertThat(body.get("broadcast_id").asText()).isEqualTo(campaign.toString());
        assertThat(body.get("course_names").get(0).asText()).isEqualTo("Programación IV");
        final JsonNode sent = body.get("message");
        assertThat(sent.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("broadcast_id", "message_id", "body", "sent_at", "recipient_count",
                        "sent_count", "failed_count", "recipients");
        assertThat(sent.get("sent_count").asInt()).isEqualTo(1);
        assertThat(sent.get("failed_count").asInt()).isEqualTo(1);
        // A recipient that failed does not fail the request: its own row says why, with a fixed code.
        final JsonNode failed = sent.get("recipients").get(1);
        assertThat(failed.get("status").asText()).isEqualTo("FAILED");
        assertThat(failed.get("error").asText()).isEqualTo("NOT_ELIGIBLE");
        assertThat(sent.get("recipients").get(0).fieldNames()).toIterable()
                .containsExactlyInAnyOrder("user_id", "course_id", "channel_id", "message_id", "status", "error");
    }

    @Test
    void theServiceReceivesTheIdentityOfTheHeadersAndTheIdempotencyKey() throws Exception {
        when(service.broadcast(any(), any(), any(), any(), any())).thenReturn(emptyResponse());

        final Map<String, String> headers = new HashMap<>(identity("PROFESSOR", teacher));
        headers.put("Idempotency-Key", "create-1");
        call("POST", PATH, createBody(), headers);

        verify(service).broadcast(eq(teacher), eq(ParticipantRole.PROFESSOR), eq(Organizations.ORG_A),
                any(CreateBroadcastRequest.class), eq("create-1"));
    }

    @Test
    void theBodyIsReadWithSnakeCaseNames() throws Exception {
        when(service.broadcast(any(), any(), any(), any(), any())).thenReturn(emptyResponse());

        call("POST", PATH, createBody(), identity("PROFESSOR", teacher));

        final org.mockito.ArgumentCaptor<CreateBroadcastRequest> sent =
                org.mockito.ArgumentCaptor.forClass(CreateBroadcastRequest.class);
        verify(service).broadcast(any(), any(), any(), sent.capture(), isNull());
        assertThat(sent.getValue().name()).isEqualTo("Aviso");
        assertThat(sent.getValue().body()).isEqualTo("Hola");
        assertThat(sent.getValue().recipients()).singleElement().satisfies(recipient -> {
            assertThat(recipient.userId()).isEqualTo(student);
            assertThat(recipient.courseId()).isEqualTo(course);
        });
    }

    @Test
    void administratorsAndGestoresHaveNoChatSoTheyHaveNoDiffusions() throws Exception {
        for (final String role : List.of("ADMIN", "GESTOR")) {
            final Map<String, String> person = identity(role, UUID.randomUUID());

            assertThat(call("POST", PATH, createBody(), person).statusCode()).as(role).isEqualTo(403);
            assertThat(call("GET", PATH, null, person).statusCode()).as(role).isEqualTo(403);
            assertThat(call("GET", PATH + "/" + campaign, null, person).statusCode()).as(role).isEqualTo(403);
            assertThat(call("POST", PATH + "/" + campaign + "/messages", Map.of("body", "x"), person).statusCode())
                    .as(role).isEqualTo(403);
            assertThat(call("DELETE", PATH + "/" + campaign, null, person).statusCode()).as(role).isEqualTo(403);
        }
        verifyNoInteractions(service);
    }

    @Test
    void theTeacherRoleSendsAsAProfessor() throws Exception {
        when(service.broadcast(any(), any(), any(), any(), any())).thenReturn(emptyResponse());

        final HttpResponse<String> response = call("POST", PATH, createBody(), identity("TEACHER", teacher));

        assertThat(response.statusCode()).isEqualTo(201);
        verify(service).broadcast(eq(teacher), eq(ParticipantRole.PROFESSOR), any(), any(), any());
    }

    @Test
    void aCallWithoutOrganizationContextIsNotFoundAndReachesNoService() throws Exception {
        final Map<String, String> noOrganization = new HashMap<>(identity("PROFESSOR", teacher));
        noOrganization.remove(IdentityHeaders.ORGANIZATION_ID);

        assertThat(call("POST", PATH, createBody(), noOrganization).statusCode()).isEqualTo(404);
        assertThat(call("POST", PATH + "/" + campaign + "/messages", Map.of("body", "x"), noOrganization)
                .statusCode()).isEqualTo(404);
        verify(service, never()).broadcast(any(), any(), any(), any(), any());
        verify(service, never()).appendMessage(any(), any(), any(), any(), any(), any());
    }

    @Test
    void aRecipientTheServerRefusesIsAFieldedBadRequestTheFrontCanName() throws Exception {
        when(service.broadcast(any(), any(), any(), any(), any()))
                .thenThrow(InvalidChatRequestException.invalid("recipients.user_id"));

        final HttpResponse<String> response = call("POST", PATH, createBody(), identity("PROFESSOR", teacher));

        assertThat(response.statusCode()).isEqualTo(400);
        final JsonNode body = json.readTree(response.body());
        assertThat(body.get("status").asInt()).isEqualTo(400);
        assertThat(body.get("code").asText()).isNotBlank();
        assertThat(body.get("errors")).isNotEmpty();
        assertThat(body.get("errors").get(0).get("field").asText()).isEqualTo("recipients.user_id");
        // The user never sees backend text: the answer carries no exception message of the service.
        assertThat(response.body()).doesNotContain("InvalidChatRequestException");
    }

    @Test
    void aRequestThatIsStillBeingSentIsAConflictWithTheCodeTheFrontAlreadyExplains() throws Exception {
        when(service.broadcast(any(), any(), any(), any(), any()))
                .thenThrow(new BroadcastRequestInProgressException(
                        new org.springframework.dao.DataIntegrityViolationException("uq_chat_broadcast_sender_request")));
        when(service.appendMessage(any(), any(), any(), any(), any(), any()))
                .thenThrow(new BroadcastRequestInProgressException(
                        new org.springframework.dao.DataIntegrityViolationException("uq_chat_broadcast_message_request")));
        final Map<String, String> asTeacher = identity("PROFESSOR", teacher);

        for (final HttpResponse<String> response : List.of(
                call("POST", PATH, createBody(), asTeacher),
                call("POST", PATH + "/" + campaign + "/messages", Map.of("body", "x"), asTeacher))) {
            assertThat(response.statusCode()).isEqualTo(409);
            final JsonNode body = json.readTree(response.body());
            assertThat(body.get("code").asText()).isEqualTo("NOTIFICATIONS_CHAT_SEND_IN_PROGRESS");
            // The user sees the front's own text for the code, never the database detail.
            assertThat(response.body()).doesNotContain("uq_chat_broadcast");
        }
    }

    @Test
    void aMalformedBodyIsABadRequestAndNeverReachesTheService() throws Exception {
        final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + PATH))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"name\": "))
                .headers(flatten(identity("PROFESSOR", teacher)))
                .build();

        final HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(400);
        verifyNoInteractions(service);
    }

    @Test
    void aCampaignOfSomeoneElseIsNotFoundOnEveryEndpoint() throws Exception {
        when(service.detail(any(), any())).thenThrow(new BroadcastNotFoundException());
        when(service.messagePage(any(), any(), anyInt(), anyInt())).thenThrow(new BroadcastNotFoundException());
        when(service.appendMessage(any(), any(), any(), any(), any(), any()))
                .thenThrow(new BroadcastNotFoundException());
        org.mockito.Mockito.doThrow(new BroadcastNotFoundException()).when(service).delete(any(), any());
        final Map<String, String> asTeacher = identity("PROFESSOR", teacher);

        assertThat(call("GET", PATH + "/" + campaign, null, asTeacher).statusCode()).isEqualTo(404);
        assertThat(call("GET", PATH + "/" + campaign + "/messages", null, asTeacher).statusCode()).isEqualTo(404);
        assertThat(call("POST", PATH + "/" + campaign + "/messages", Map.of("body", "x"), asTeacher).statusCode())
                .isEqualTo(404);
        assertThat(call("DELETE", PATH + "/" + campaign, null, asTeacher).statusCode()).isEqualTo(404);
    }

    @Test
    void historyUsesTheCallersIdAndDefaultsToTheFirstPageOfTwenty() throws Exception {
        when(service.history(any(), anyInt(), anyInt())).thenReturn(new BroadcastPage(List.of(), 0, 20, 0, 0));

        final HttpResponse<String> response = call("GET", PATH, null, identity("PROFESSOR", teacher));

        assertThat(response.statusCode()).isEqualTo(200);
        verify(service).history(teacher, 0, 20);
        final JsonNode body = json.readTree(response.body());
        assertThat(body.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("content", "page", "size", "total_elements", "total_pages");
    }

    @Test
    void historyAndMessagesPassThePageAndSizeOfTheQuery() throws Exception {
        when(service.history(any(), anyInt(), anyInt())).thenReturn(new BroadcastPage(List.of(), 2, 5, 0, 0));
        when(service.messagePage(any(), any(), anyInt(), anyInt()))
                .thenReturn(new BroadcastMessagePage(List.of(), 1, 7, 0, 0));
        final Map<String, String> asTeacher = identity("PROFESSOR", teacher);

        call("GET", PATH + "?page=2&size=5", null, asTeacher);
        call("GET", PATH + "/" + campaign + "/messages?page=1&size=7", null, asTeacher);

        verify(service).history(teacher, 2, 5);
        verify(service).messagePage(teacher, campaign, 1, 7);
    }

    @Test
    void deletingAnswers204WithNoBody() throws Exception {
        final HttpResponse<String> response = call("DELETE", PATH + "/" + campaign, null,
                identity("PROFESSOR", teacher));

        assertThat(response.statusCode()).isEqualTo(204);
        assertThat(response.body()).isEmpty();
        verify(service).delete(teacher, campaign);
    }

    @Test
    void anAppendedMessageAnswers201AndCarriesItsKey() throws Exception {
        final BroadcastMessageResponse message = new BroadcastMessageResponse(campaign, UUID.randomUUID(), "Otro",
                Instant.parse("2026-11-12T10:00:00Z"), 1, 1, 0, List.of());
        when(service.appendMessage(any(), any(), any(), any(), any(), any())).thenReturn(message);
        final Map<String, String> headers = new HashMap<>(identity("PROFESSOR", teacher));
        headers.put("Idempotency-Key", "append-1");

        final HttpResponse<String> response = call("POST", PATH + "/" + campaign + "/messages",
                Map.of("body", "Otro"), headers);

        assertThat(response.statusCode()).isEqualTo(201);
        verify(service).appendMessage(eq(teacher), eq(ParticipantRole.PROFESSOR), eq(Organizations.ORG_A),
                eq(campaign), any(AppendBroadcastMessageRequest.class), eq("append-1"));
    }

    private BroadcastResponse emptyResponse() {
        return new BroadcastResponse(campaign, "Aviso", Instant.parse("2026-11-12T10:00:00Z"), 0, List.of(), null);
    }

    private Map<String, Object> createBody() {
        return Map.of("name", "Aviso", "body", "Hola",
                "recipients", List.of(Map.of("user_id", student.toString(), "course_id", course.toString())));
    }

    private static Map<String, String> identity(final String roles, final UUID userId) {
        return Map.of(IdentityHeaders.PRINCIPAL_TYPE, "user",
                IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString(),
                IdentityHeaders.USER_ID, userId.toString(),
                IdentityHeaders.USER_ROLES, roles);
    }

    private static String[] flatten(final Map<String, String> headers) {
        return headers.entrySet().stream().flatMap(entry -> java.util.stream.Stream.of(entry.getKey(),
                entry.getValue())).toArray(String[]::new);
    }

    private HttpResponse<String> call(final String method, final String path, final Object body,
                                      final Map<String, String> headers) throws IOException, InterruptedException {
        final HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json");
        final HttpRequest.BodyPublisher publisher = body == null
                ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body));
        builder.method(method, publisher);
        headers.forEach(builder::header);
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
