package com.utn.socialnotifications.chat.mute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.channel.CourseChannelProvisioningService;
import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.message.SendMessageRequest;
import com.utn.socialnotifications.chat.model.ChatOutboxEvent;
import com.utn.socialnotifications.chat.model.ChatUnreadWindow;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import com.utn.socialnotifications.chat.repository.ChatUnreadWindowRepository;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.chat.service.ChatMessageEventPublisher;
import com.utn.socialnotifications.chat.support.MockPersonAuthenticationFilter;
import com.utn.socialnotifications.support.Organizations;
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
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * Acceptance of silencing a chat (HU3/17, T05), driven over HTTP through the real send path.
 *
 * <p>Not transactional on purpose: the publisher registers its fan-out on {@code afterCommit}, so a
 * rolled back test would prove nothing about who was notified. Every scenario provisions its own
 * course and channel, so committed rows never leak between them.</p>
 *
 * <p>"Notified" here means a {@code CHAT_MESSAGE_SENT} row in the chat outbox addressed to that
 * person: that row is what the notifications side turns into the bell entry and the live toast, so
 * its absence is the suppression the story asks for. The unread badge is deliberately not asserted:
 * it lives in Redis, written by MessageWriter, and Redis autoconfiguration is excluded from the
 * test context. What these scenarios pin instead is that the message itself is never lost, which is
 * the half of "the messages keep arriving" this context can observe.</p>
 */
@SpringBootTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@DisplayName("HU3/17 — Silenciar un chat")
@SuppressWarnings({"PMD.CommentSize", "PMD.TooManyMethods"})
class ChatMuteBddTest {

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();
    private final UUID sofia = UUID.randomUUID();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CourseChannelProvisioningService provisioning;

    @Autowired
    private CourseProjectionRepository courseRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipRepository;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatMessageRepository messageRepository;

    @Autowired
    private ChatOutboxEventRepository outboxRepository;

    @Autowired
    private ChatUnreadWindowRepository windowRepository;

    @Autowired
    private ChatChannelMuteRepository muteRepository;

    @Autowired
    private ChatChannelMemberRepository channelMemberRepository;

    private MockMvc mockMvc;

    /** Courses this scenario created, so they can be taken back out. */
    private final List<UUID> createdCourses = new ArrayList<>();

    /** Channels this scenario provisioned. */
    private final List<UUID> createdChannels = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(new MockPersonAuthenticationFilter())
                .defaultRequest(get("/")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString()))
                .build();
    }

    @Test
    @DisplayName("Escenario 1: un chat silenciado no avisa, y el mensaje no se pierde")
    void scenario1ASilencedChatDoesNotNotify() throws Exception {
        final UUID channelId = courseChannelWith(ana, bruno);
        silence(channelId, ana, true);

        mockMvc.perform(send(channelId, bruno, "hola Ana")).andExpect(status().isCreated());

        assertThat(notifiedIn(channelId)).doesNotContain(ana);
        assertThat(messageRepository.findByChannelId(channelId)).hasSize(1);
        mockMvc.perform(get("/api/notifications/chat/channels/" + channelId + "/messages")
                        .header("X-User-Id", ana))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages[0].content").value("hola Ana"));
    }

    @Test
    @DisplayName("Escenario 2: al reactivarlo vuelven los avisos")
    void scenario2ReactivatingBringsTheNotificationsBack() throws Exception {
        final UUID channelId = courseChannelWith(ana, bruno);
        silence(channelId, ana, true);
        mockMvc.perform(send(channelId, bruno, "mientras estaba silenciado")).andExpect(status().isCreated());
        assertThat(notifiedIn(channelId)).doesNotContain(ana);

        silence(channelId, ana, false);
        mockMvc.perform(send(channelId, bruno, "ya lo reactivo")).andExpect(status().isCreated());

        assertThat(notifiedIn(channelId)).contains(ana);
    }

    @Test
    @DisplayName("Escenario 3: silenciar no afecta a los demás miembros")
    void scenario3SilencingDoesNotReachTheOtherMembers() throws Exception {
        final UUID channelId = courseChannelWith(ana, bruno, sofia);
        silence(channelId, ana, true);

        mockMvc.perform(send(channelId, sofia, "escribe Sofia")).andExpect(status().isCreated());

        assertThat(notifiedIn(channelId)).contains(bruno).doesNotContain(ana);
    }

    @Test
    @DisplayName("Silenciar un chat no impide escribir en él")
    void silencingDoesNotStopTheOwnerFromWriting() throws Exception {
        final UUID channelId = courseChannelWith(ana, bruno);
        silence(channelId, ana, true);

        mockMvc.perform(send(channelId, ana, "sigo pudiendo escribir")).andExpect(status().isCreated());

        assertThat(messageRepository.findByChannelId(channelId)).hasSize(1);
        // The author never notifies themselves, so Bruno is the one who hears about it.
        assertThat(notifiedIn(channelId)).contains(bruno).doesNotContain(ana);
    }

    @Test
    @DisplayName("El silencio es por canal, no apaga los demás chats de la persona")
    void silencingIsPerChannelAndNotGlobal() throws Exception {
        final UUID silencedChannel = courseChannelWith(ana, bruno);
        final UUID otherChannel = courseChannelWith(ana, bruno);
        silence(silencedChannel, ana, true);

        mockMvc.perform(send(silencedChannel, bruno, "en el silenciado")).andExpect(status().isCreated());
        mockMvc.perform(send(otherChannel, bruno, "en el otro")).andExpect(status().isCreated());

        assertThat(notifiedIn(silencedChannel)).doesNotContain(ana);
        assertThat(notifiedIn(otherChannel)).contains(ana);
    }

    @Test
    @DisplayName("El silencio es privado: los demás no lo ven en su listado")
    void silencingIsPrivateToItsOwner() throws Exception {
        final UUID channelId = courseChannelWith(ana, bruno);
        silence(channelId, ana, true);

        assertThat(listedAsMuted(ana, channelId)).isTrue();
        assertThat(listedAsMuted(bruno, channelId)).isFalse();
    }

    @Test
    @DisplayName("Silenciar dos veces deja una sola preferencia y sigue sin avisar")
    void silencingTwiceIsIdempotentEndToEnd() throws Exception {
        final UUID channelId = courseChannelWith(ana, bruno);
        silence(channelId, ana, true);
        silence(channelId, ana, true);

        mockMvc.perform(send(channelId, bruno, "igual no avisa")).andExpect(status().isCreated());

        assertThat(muteRepository.findByUserId(ana)).hasSize(1);
        assertThat(notifiedIn(channelId)).doesNotContain(ana);
    }

    @Test
    @DisplayName("Un chat silenciado tampoco abre la ventana de mensajes sin leer")
    void aSilencedChatOpensNoUnreadWindow() throws Exception {
        final UUID channelId = courseChannelWith(ana, bruno, sofia);
        silence(channelId, ana, true);

        mockMvc.perform(send(channelId, sofia, "para los dos")).andExpect(status().isCreated());

        // The window is what later becomes the "unread messages" notification, so a silenced
        // channel must not open one; Bruno, who did not silence it, still gets his.
        assertThat(windowOwnersIn(channelId)).contains(bruno).doesNotContain(ana);
    }

    private UUID courseChannelWith(final UUID... members) {
        final UUID courseId = UUID.randomUUID();
        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        for (final UUID member : members) {
            membershipRepository.saveAndFlush(
                    new CourseMembershipProjection(courseId, member, ParticipantRole.STUDENT, Instant.now()));
        }
        provisioning.provision(courseId);
        createdCourses.add(courseId);
        final UUID channelId =
                channelRepository.findByPairKey(ConversationKeys.group(courseId)).orElseThrow().getId();
        createdChannels.add(channelId);
        return channelId;
    }

    /**
     * Takes back out everything these scenarios committed.
     *
     * <p>The class runs with {@link Propagation#NOT_SUPPORTED} so the fan-out of a send really
     * happens, which means nothing is rolled back either. Other suites assert on global counts,
     * {@code MessageContractTest} among them, and would read these rows as their own: before this,
     * the two only passed together while surefire's order happened to put them the right way
     * round.</p>
     */
    @AfterEach
    void cleanUp() {
        for (final UUID channel : createdChannels) {
            messageRepository.deleteAll(messageRepository.findByChannelId(channel));
            channelMemberRepository.deleteAll(
                    channelMemberRepository.findByChannelIdAndLeftAtIsNull(channel));
            outboxRepository.deleteAll(outboxRepository.findAll().stream()
                    .filter(row -> channel.equals(row.getAggregateId()))
                    .toList());
            windowRepository.deleteAll(windowRepository.findAll().stream()
                    .filter(window -> channel.equals(window.get_channel_id()))
                    .toList());
            channelRepository.deleteById(channel);
        }
        for (final UUID person : List.of(ana, bruno, sofia)) {
            muteRepository.deleteAll(muteRepository.findByUserId(person));
        }
        for (final UUID course : createdCourses) {
            membershipRepository.deleteAll(membershipRepository.findByCourseIdAndActiveTrue(course));
            courseRepository.deleteById(course);
        }
    }

    private void silence(final UUID channelId, final UUID userId, final boolean muted) throws Exception {
        mockMvc.perform(put("/api/notifications/chat/channels/" + channelId + "/mute")
                        .header("X-User-Id", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"muted\":" + muted + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.muted").value(muted));
    }

    private MockHttpServletRequestBuilder send(final UUID channelId, final UUID senderId,
                                               final String content) throws Exception {
        return post("/api/notifications/chat/channels/" + channelId + "/messages")
                .header("X-User-Id", senderId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(new SendMessageRequest(content)));
    }

    /**
     * Who the chat outbox holds a new-message event for, in one channel.
     *
     * @param channelId channel to look at.
     * @return recipients the notifications side would reach.
     * @throws Exception when the stored payload cannot be parsed.
     */
    private List<UUID> notifiedIn(final UUID channelId) throws Exception {
        final List<UUID> recipients = new ArrayList<>();
        for (final ChatOutboxEvent row : outboxRepository.findAll()) {
            if (!ChatMessageEventPublisher.EVENT_TYPE.equals(row.getEventType())
                    || !channelId.equals(row.getAggregateId())) {
                continue;
            }
            final JsonNode payload = objectMapper.readTree(row.getPayload()).get("payload");
            recipients.add(UUID.fromString(payload.get("recipient_id").asText()));
        }
        return recipients;
    }

    private List<UUID> windowOwnersIn(final UUID channelId) {
        final List<UUID> owners = new ArrayList<>();
        for (final ChatUnreadWindow window : windowRepository.findAll()) {
            if (channelId.equals(window.get_channel_id())) {
                owners.add(window.get_recipient_id());
            }
        }
        return owners;
    }

    private boolean listedAsMuted(final UUID userId, final UUID channelId) throws Exception {
        final String body = mockMvc.perform(get("/api/notifications/chat/conversations")
                        .header("X-User-Id", userId))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        final JsonNode root = objectMapper.readTree(body);
        final JsonNode content = root.has("content") ? root.get("content") : root;
        for (final JsonNode row : content) {
            if (channelId.toString().equals(row.get("id").asText())) {
                return row.get("muted").asBoolean();
            }
        }
        throw new AssertionError("channel " + channelId + " is not listed for " + userId);
    }
}
