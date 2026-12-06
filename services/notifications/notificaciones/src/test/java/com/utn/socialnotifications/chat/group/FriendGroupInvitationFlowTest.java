package com.utn.socialnotifications.chat.group;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.directory.global.DirectoryPerson;
import com.utn.socialnotifications.chat.directory.global.DirectoryPersonRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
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
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Invitations to friend groups end to end, over HTTP (HU-06 T03): nobody is put in a group without
 * asking, the invitation rings the bell and waits until the person accepts or declines it.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DisplayName("Invitaciones a grupos de amigos")
class FriendGroupInvitationFlowTest {

    private static final String BASE = "/api/notifications/chat";

    private final HttpClient client = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();
    private final UUID carla = UUID.randomUUID();
    private final List<UUID> groups = new ArrayList<>();

    @LocalServerPort
    private int port;

    @Autowired
    private DirectoryPersonRepository directory;

    @Autowired
    private GroupInvitationRepository invitations;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatChannelMemberRepository memberRepository;

    @Autowired
    private UserNotificationRepository notifications;

    @BeforeEach
    void setUp() {
        list(ana, "Ana", "Gómez");
        list(bruno, "Bruno", "Díaz");
        list(carla, "Carla", "Ruiz");
    }

    @AfterEach
    void cleanUp() {
        invitations.deleteAll(invitations.findAll().stream()
                .filter(invitation -> groups.contains(invitation.getChannelId())).toList());
        memberRepository.deleteAll(memberRepository.findAll().stream()
                .filter(member -> groups.contains(member.getChannelId())).toList());
        channelRepository.deleteAllById(groups);
        notifications.deleteAll(notifications.findAll().stream()
                .filter(row -> List.of(ana, bruno, carla).contains(row.getUserId())).toList());
        directory.deleteAllById(List.of(ana, bruno, carla));
    }

    @Test
    @DisplayName("Crear un grupo invita a los demás: no entran hasta aceptar y suena la campana")
    void creatingAGroupInvitesTheOthers() throws Exception {
        final JsonNode group = create(ana, "Estudio", bruno);

        assertThat(memberIds(group)).containsExactly(ana.toString());
        final JsonNode pending = body(get(bruno, "/groups/invitations"), 200);
        assertThat(pending).hasSize(1);
        assertThat(pending.get(0).path("group_title").asText()).isEqualTo("Estudio");
        assertThat(pending.get(0).path("inviter_id").asText()).isEqualTo(ana.toString());
        assertThat(pending.get(0).path("inviter_name").asText()).isEqualTo("Ana Gómez");

        final List<UserNotification> bell = notifications.findAll().stream()
                .filter(row -> row.getUserId().equals(bruno)).toList();
        assertThat(bell).extracting(UserNotification::getTitle).containsExactly("Ana Gómez te invitó al grupo Estudio");
        assertThat(bell).extracting(UserNotification::getNotificationType).containsExactly("CHAT_GROUP_INVITATION");
        assertThat(bell).extracting(UserNotification::getTargetUrl).containsExactly("/chat/invitations");
    }

    @Test
    @DisplayName("Aceptar suma al grupo; la invitación ya no se puede volver a responder")
    void acceptingJoinsTheGroup() throws Exception {
        final JsonNode group = create(ana, "Estudio", bruno);
        final String invitationId = firstInvitation(bruno);

        final JsonNode joined = body(post(bruno, "/groups/invitations/" + invitationId + "/accept", ""), 200);

        assertThat(joined.path("id").asText()).isEqualTo(group.path("id").asText());
        assertThat(memberIds(joined)).containsExactlyInAnyOrder(ana.toString(), bruno.toString());
        assertThat(body(get(bruno, "/groups/invitations"), 200)).isEmpty();
        assertThat(code(post(bruno, "/groups/invitations/" + invitationId + "/accept", ""), 409))
                .isEqualTo("NOTIFICATIONS_CHAT_INVITATION_ALREADY_DECIDED");
    }

    @Test
    @DisplayName("Rechazar no suma al grupo, y un miembro puede volver a invitar")
    void decliningKeepsThePersonOutUntilInvitedAgain() throws Exception {
        final JsonNode group = create(ana, "Estudio", bruno);
        final String groupId = group.path("id").asText();

        assertThat(post(bruno, "/groups/invitations/" + firstInvitation(bruno) + "/decline", "").statusCode())
                .isEqualTo(204);
        assertThat(body(get(bruno, "/groups/invitations"), 200)).isEmpty();
        assertThat(memberRepository.existsByChannelIdAndUserIdAndLeftAtIsNull(UUID.fromString(groupId), bruno))
                .isFalse();

        body(post(ana, "/groups/" + groupId + "/members",
                json.writeValueAsString(Map.of("member_ids", List.of(bruno.toString())))), 200);
        assertThat(body(get(bruno, "/groups/invitations"), 200)).hasSize(1);
    }

    @Test
    @DisplayName("Nadie más que el invitado responde la invitación")
    void nobodyButTheInvitedPersonAnswers() throws Exception {
        create(ana, "Estudio", bruno);
        final String invitationId = firstInvitation(bruno);

        assertThat(code(post(carla, "/groups/invitations/" + invitationId + "/accept", ""), 404))
                .isEqualTo("NOTIFICATIONS_CHAT_INVITATION_NOT_FOUND");
        assertThat(body(get(carla, "/groups/invitations"), 200)).isEmpty();
    }

    private void list(final UUID id, final String first, final String last) {
        final DirectoryPerson person = new DirectoryPerson(id);
        person.apply(first, last, "STUDENT", DirectoryPerson.ACTIVE, Instant.now());
        directory.saveAndFlush(person);
    }

    private JsonNode create(final UUID creator, final String title, final UUID invitee)
            throws IOException, InterruptedException {
        final JsonNode group = body(post(creator, "/groups",
                json.writeValueAsString(Map.of("title", title, "member_ids", List.of(invitee.toString())))), 201);
        groups.add(UUID.fromString(group.path("id").asText()));
        return group;
    }

    private String firstInvitation(final UUID invitee) throws IOException, InterruptedException {
        return body(get(invitee, "/groups/invitations"), 200).get(0).path("invitation_id").asText();
    }

    private static List<String> memberIds(final JsonNode room) {
        final List<String> ids = new ArrayList<>();
        room.path("member_ids").forEach(id -> ids.add(id.asText()));
        return ids;
    }

    private HttpResponse<String> get(final UUID caller, final String path) throws IOException, InterruptedException {
        return client.send(request(caller, path).GET().build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(final UUID caller, final String path, final String content)
            throws IOException, InterruptedException {
        return client.send(request(caller, path)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(content)).build(),
                HttpResponse.BodyHandlers.ofString());
    }

    private HttpRequest.Builder request(final UUID caller, final String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + BASE + path))
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, caller.toString())
                .header(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString())
                .header(IdentityHeaders.USER_ROLES, "STUDENT");
    }

    private JsonNode body(final HttpResponse<String> response, final int expected) throws IOException {
        assertThat(response.statusCode()).as(response.body()).isEqualTo(expected);
        return response.body().isBlank() ? json.createObjectNode() : json.readTree(response.body());
    }

    private String code(final HttpResponse<String> response, final int expected) throws IOException {
        return body(response, expected).path("code").asText();
    }
}
