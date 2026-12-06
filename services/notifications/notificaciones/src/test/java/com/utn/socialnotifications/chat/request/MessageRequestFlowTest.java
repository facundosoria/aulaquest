package com.utn.socialnotifications.chat.request;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.directory.global.DirectoryPerson;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.support.Organizations;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Message requests end to end, over HTTP and through the real send path: "{Nombre} quiere enviarte
 * un mensaje", inbox or spam, accept, silent decline, and writing back.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("Solicitudes de mensaje")
@SuppressWarnings("PMD.TooManyMethods")
class MessageRequestFlowTest {

    private static final String BASE = "/api/notifications/chat";

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();
    private final UUID carla = UUID.randomUUID();
    private final UUID admin = UUID.randomUUID();
    private final UUID course = UUID.randomUUID();
    private final List<UUID> channels = new ArrayList<>();

    @LocalServerPort
    private int port;

    @Autowired
    private DirectoryPersonRepository directory;

    @Autowired
    private CourseProjectionRepository courses;

    @Autowired
    private CourseMembershipProjectionRepository memberships;

    @Autowired
    private MessageRequestRepository requests;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatChannelMemberRepository memberRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private UserNotificationRepository notifications;

    @BeforeEach
    void setUp() {
        list(ana, "Ana", "Gómez", "STUDENT");
        list(bruno, "Bruno", "Díaz", "STUDENT");
        list(carla, "Carla", "Ruiz", "PROFESSOR");
        list(admin, "Ada", "Admin", "ADMIN");
        final CourseProjection programming = new CourseProjection(course, UUID.randomUUID(), CourseStatus.ACTIVE,
                Instant.now());
        programming.rememberName("Programación I", Instant.now());
        courses.saveAndFlush(programming);
        memberships.saveAndFlush(new CourseMembershipProjection(course, ana, ParticipantRole.STUDENT, Instant.now()));
        memberships.saveAndFlush(new CourseMembershipProjection(course, bruno, ParticipantRole.STUDENT, Instant.now()));
    }

    @AfterEach
    void cleanUp() {
        for (final UUID channel : channels) {
            requests.findByChannelId(channel).ifPresent(requests::delete);
            messageRepository.deleteAll(messageRepository.findByChannelId(channel));
            memberRepository.deleteAll(memberRepository.findByChannelIdAndLeftAtIsNull(channel));
            channelRepository.deleteById(channel);
        }
        notifications.deleteAll(notifications.findAll().stream()
                .filter(row -> List.of(ana, bruno, carla).contains(row.getUserId())).toList());
        memberships.deleteAll(memberships.findByCourseIdAndActiveTrue(course));
        courses.deleteById(course);
        directory.deleteAllById(List.of(ana, bruno, carla, admin));
    }

    @Test
    @DisplayName("Un compañero escribe: la solicitud llega al inbox con su mensaje y suena la campana")
    void aClassmateWritesAndTheRequestReachesTheInbox() throws Exception {
        final JsonNode sent = body(write(ana, "STUDENT", bruno, "Hola Bruno, ¿me pasás el apunte?"), 201);
        assertThat(sent.path("status").asText()).isEqualTo("PENDING");

        final JsonNode inbox = body(get(bruno, "STUDENT", "/requests?folder=inbox"), 200);
        assertThat(inbox.path("total_elements").asInt()).isEqualTo(1);
        final JsonNode row = inbox.path("content").get(0);
        assertThat(row.path("requester_name").asText()).isEqualTo("Ana Gómez");
        assertThat(row.path("preview").asText()).isEqualTo("Hola Bruno, ¿me pasás el apunte?");
        assertThat(row.path("folder").asText()).isEqualTo("INBOX");
        assertThat(row.path("shared_courses")).hasSize(1);
        assertThat(row.path("shared_courses").get(0).path("course_id").asText()).isEqualTo(course.toString());
        assertThat(row.path("shared_courses").get(0).path("name").asText()).isEqualTo("Programación I");

        final JsonNode counts = body(get(bruno, "STUDENT", "/requests/count"), 200);
        assertThat(counts.path("inbox").asInt()).isEqualTo(1);
        assertThat(counts.path("spam").asInt()).isZero();

        final List<UserNotification> bell = notifications.findAll().stream()
                .filter(n -> n.getUserId().equals(bruno)).toList();
        assertThat(bell).extracting(UserNotification::getTitle).containsExactly("Ana Gómez quiere enviarte un mensaje");
        assertThat(bell).extracting(UserNotification::getNotificationType).containsExactly("CHAT_MESSAGE_REQUEST");
        assertThat(bell).extracting(UserNotification::getBody)
                .containsExactly("Cursos en común: Programación I");
    }

    @Test
    @DisplayName("Hasta que acepten, quien escribió no puede mandar otro mensaje")
    void untilAcceptedTheRequesterCannotWriteMore() throws Exception {
        final UUID channel = channelOf(body(write(ana, "STUDENT", bruno, "Hola"), 201));

        assertThat(code(write(ana, "STUDENT", bruno, "¿Estás?"), 403)).isEqualTo("NOTIFICATIONS_CHAT_REQUEST_PENDING");
        assertThat(code(post(ana, "STUDENT", "/channels/" + channel + "/messages", "{\"content\":\"¿Hola?\"}"), 403))
                .isEqualTo("NOTIFICATIONS_CHAT_REQUEST_PENDING");
        assertThat(post(bruno, "STUDENT", "/channels/" + channel + "/messages", "{\"content\":\"hola\"}").statusCode())
                .isEqualTo(403);
    }

    @Test
    @DisplayName("Al aceptar, los dos escriben en la misma sala")
    void onceAcceptedBothWriteInTheSameRoom() throws Exception {
        final UUID channel = channelOf(body(write(ana, "STUDENT", bruno, "Hola"), 201));
        final String requestId = body(get(bruno, "STUDENT", "/requests"), 200).path("content").get(0)
                .path("request_id").asText();

        final JsonNode accepted = body(post(bruno, "STUDENT", "/requests/" + requestId + "/accept", ""), 200);

        assertThat(accepted.path("status").asText()).isEqualTo("ACCEPTED");
        assertThat(post(bruno, "STUDENT", "/channels/" + channel + "/messages", "{\"content\":\"¡Hola!\"}").statusCode())
                .isEqualTo(201);
        assertThat(body(write(ana, "STUDENT", bruno, "Gracias"), 201).path("status").asText()).isEqualTo("ACCEPTED");
        assertThat(body(get(bruno, "STUDENT", "/requests/count"), 200).path("inbox").asInt()).isZero();
    }

    @Test
    @DisplayName("Sin curso en común va a spam, sin campana; rechazar avisa a quien escribió")
    void withoutASharedCourseItGoesToSpamAndADeclineTellsTheRequester() throws Exception {
        channelOf(body(write(carla, "PROFESSOR", ana, "Hola Ana, soy Carla"), 201));

        assertThat(body(get(ana, "STUDENT", "/requests?folder=inbox"), 200).path("total_elements").asInt()).isZero();
        final JsonNode spam = body(get(ana, "STUDENT", "/requests?folder=spam"), 200);
        assertThat(spam.path("total_elements").asInt()).isEqualTo(1);
        assertThat(spam.path("content").get(0).path("shared_courses")).isEmpty();
        assertThat(notifications.findAll().stream().filter(n -> n.getUserId().equals(ana)).toList()).isEmpty();

        assertThat(body(get(carla, "PROFESSOR", "/requests/sent"), 200).path("content").get(0).path("status").asText())
                .isEqualTo("PENDING");
        final String requestId = spam.path("content").get(0).path("request_id").asText();
        assertThat(post(ana, "STUDENT", "/requests/" + requestId + "/decline", "").statusCode()).isEqualTo(204);

        assertThat(body(get(ana, "STUDENT", "/requests?folder=spam"), 200).path("total_elements").asInt()).isZero();
        final JsonNode waiting = body(get(carla, "PROFESSOR", "/requests/sent"), 200);
        assertThat(waiting.path("total_elements").asInt()).isEqualTo(1);
        assertThat(waiting.path("content").get(0).path("status").asText()).isEqualTo("DECLINED");
        assertThat(code(write(carla, "PROFESSOR", ana, "¿Me leíste?"), 403)).isEqualTo("NOTIFICATIONS_CHAT_REQUEST_DECLINED");
        assertThat(notifications.findAll().stream().filter(n -> n.getUserId().equals(carla)).toList())
                .extracting(UserNotification::getNotificationType).containsExactly("CHAT_MESSAGE_REQUEST_DECLINED");
    }

    @Test
    @DisplayName("Quien rechazó puede escribir después, y eso abre la conversación")
    void whoeverDeclinedMayWriteLaterAndThatOpensTheConversation() throws Exception {
        body(write(carla, "PROFESSOR", ana, "Hola Ana"), 201);
        final String requestId = body(get(ana, "STUDENT", "/requests?folder=spam"), 200).path("content").get(0)
                .path("request_id").asText();
        post(ana, "STUDENT", "/requests/" + requestId + "/decline", "");

        final JsonNode reply = body(write(ana, "STUDENT", carla, "Perdón, ahora sí"), 201);

        assertThat(reply.path("status").asText()).isEqualTo("ACCEPTED");
        assertThat(body(write(carla, "PROFESSOR", ana, "¡Genial!"), 201).path("status").asText()).isEqualTo("ACCEPTED");
    }

    @Test
    @DisplayName("Solo alumnos y profesores: ni un admin escribe ni se le puede escribir")
    void onlyStudentsAndProfessors() throws Exception {
        assertThat(write(admin, "ADMIN", ana, "Hola").statusCode()).isEqualTo(403);
        assertThat(write(ana, "STUDENT", admin, "Hola").statusCode()).isEqualTo(404);
        assertThat(write(ana, "STUDENT", ana, "Hola").statusCode()).isEqualTo(409);
    }

    @Test
    @DisplayName("Nadie más que el destinatario ve o decide la solicitud")
    void nobodyButTheRecipientDecides() throws Exception {
        body(write(ana, "STUDENT", bruno, "Hola"), 201);
        final String requestId = body(get(bruno, "STUDENT", "/requests"), 200).path("content").get(0)
                .path("request_id").asText();

        assertThat(code(post(ana, "STUDENT", "/requests/" + requestId + "/accept", ""), 404))
                .isEqualTo("NOTIFICATIONS_CHAT_REQUEST_NOT_FOUND");
        assertThat(body(get(carla, "PROFESSOR", "/requests"), 200).path("total_elements").asInt()).isZero();
    }

    @Test
    @DisplayName("El contrato nuevo crea una solicitud sin preview")
    void frontContractCreatesARequestWithoutPreview() throws Exception {
        final com.fasterxml.jackson.databind.node.ObjectNode body = json.createObjectNode();
        body.put("peer_id", bruno.toString());
        body.putNull("course_id");
        body.putNull("preview");

        final HttpResponse<String> response = post(ana, "STUDENT", "/requests", json.writeValueAsString(body));
        assertThat(body(response, 201).path("channel_id").asText()).isNotBlank();

        final JsonNode inbox = body(get(bruno, "STUDENT", "/requests?folder=inbox"), 200);
        assertThat(inbox.path("content").get(0).path("preview").isNull()).isTrue();
    }

    @Test
    @DisplayName("Una solicitud sin preview suena una sola vez en la campana")
    void aRequestWithoutPreviewRingsOnce() throws Exception {
        final com.fasterxml.jackson.databind.node.ObjectNode body = json.createObjectNode();
        body.put("peer_id", bruno.toString());
        body.putNull("course_id");
        body.putNull("preview");

        channelOf(body(post(ana, "STUDENT", "/requests", json.writeValueAsString(body)), 201));
        assertThat(bellRowsFor(bruno)).isEqualTo(1);

        body(post(ana, "STUDENT", "/requests", json.writeValueAsString(body)), 201);
        assertThat(bellRowsFor(bruno)).isEqualTo(1);

        write(ana, "STUDENT", bruno, "Ahora si");
        assertThat(bellRowsFor(bruno)).isEqualTo(1);
    }

    private long bellRowsFor(final UUID userId) {
        return notifications.findAll().stream().filter(row -> row.getUserId().equals(userId)).count();
    }

    private void list(final UUID id, final String first, final String last, final String role) {
        final DirectoryPerson person = new DirectoryPerson(id);
        person.apply(first, last, role, DirectoryPerson.ACTIVE, Instant.now());
        directory.saveAndFlush(person);
    }

    private UUID channelOf(final JsonNode outcome) {
        final UUID channel = UUID.fromString(outcome.path("channel_id").asText());
        channels.add(channel);
        return channel;
    }

    private HttpResponse<String> write(final UUID from, final String role, final UUID to, final String text)
            throws IOException, InterruptedException {
        final HttpResponse<String> response = post(from, role, "/requests",
                json.writeValueAsString(java.util.Map.of("recipient_id", to.toString(), "content", text)));
        if (response.statusCode() == 201) {
            final UUID channel = UUID.fromString(json.readTree(response.body()).path("channel_id").asText());
            if (!channels.contains(channel)) {
                channels.add(channel);
            }
        }
        return response;
    }

    private HttpResponse<String> get(final UUID caller, final String role, final String path)
            throws IOException, InterruptedException {
        return client.send(request(caller, role, path).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(final UUID caller, final String role, final String path, final String content)
            throws IOException, InterruptedException {
        return client.send(request(caller, role, path)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(content)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(final UUID caller, final String role, final String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + BASE + path))
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, caller.toString())
                .header(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, role);
    }

    private JsonNode body(final HttpResponse<String> response, final int expected) throws IOException {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(expected);
        return response.body().isBlank() ? json.createObjectNode() : json.readTree(response.body());
    }

    private String code(final HttpResponse<String> response, final int expected) throws IOException {
        return body(response, expected).path("code").asText();
    }
}
