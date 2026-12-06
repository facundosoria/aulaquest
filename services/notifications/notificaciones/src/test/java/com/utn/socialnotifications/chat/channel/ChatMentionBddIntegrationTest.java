package com.utn.socialnotifications.chat.channel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.support.Organizations;
import com.utn.socialnotifications.chat.conversation.ArchiveEffect;
import com.utn.socialnotifications.chat.conversation.ConversationKeys;
import com.utn.socialnotifications.chat.conversation.DirectPlan;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.directory.DirectoryLookup;
import com.utn.socialnotifications.chat.directory.UserDirectoryPort;
import com.utn.socialnotifications.chat.message.BodySizeLimitFilter;
import com.utn.socialnotifications.chat.message.SendMessageRequest;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageMentionRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.repository.ChatOutboxEventRepository;
import com.utn.socialnotifications.chat.service.ChatMessageEventPublisher;
import com.utn.socialnotifications.chat.service.ChatBellNotifier;
import com.utn.socialnotifications.chat.support.MockPersonAuthenticationFilter;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * BDD acceptance of mentions in the course group chat (HU3/16), through the real send path, the
 * fan-out after the commit and the bell.
 *
 * <p>Not transactional on purpose: the mention is told after the send commits. Every test uses fresh
 * identifiers, so committed data does not leak between them.</p>
 */
@SpringBootTest
@DisplayName("HU3/16 — Mentions in the course group chat")
class ChatMentionBddIntegrationTest {

    private final UUID ana = UUID.randomUUID();
    private final UUID bruno = UUID.randomUUID();
    private final UUID carla = UUID.randomUUID();
    private final UUID outsider = UUID.randomUUID();

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private BodySizeLimitFilter bodySizeLimitFilter;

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
    private UserNotificationRepository notifications;

    @Autowired
    private ObjectMapper objectMapper;

    private MockMvc mockMvc;

    @Autowired
    private ChatMessageMentionRepository mentionRepository;

    @Autowired
    private ChatOutboxEventRepository outboxRepository;

    @Autowired
    private ChatChannelMemberRepository memberRepository;

    /** Users, the other service the names come from. */
    @MockitoBean
    private UserDirectoryPort directoryPort;

    /** Channels this test wrote to, emptied afterwards so committed lines do not reach other suites. */
    private final List<UUID> channels = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(bodySizeLimitFilter, new MockPersonAuthenticationFilter())
                .defaultRequest(get("/")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString()))
                .build();
        when(directoryPort.lookup(any(), any())).thenAnswer(call -> new DirectoryLookup(call.getArgument(0), "STUDENT",
                DirectoryLookup.ACTIVE, "Ana", "Alumno", "Ana Alumno"));
    }

    @AfterEach
    void removeWhatThisTestCommitted() {
        for (UUID channelId : channels) {
            List<ChatMessage> lines = messageRepository.findByChannelId(channelId);
            mentionRepository.deleteAll(mentionRepository.findByMessageIdIn(
                    lines.stream().map(ChatMessage::getId).toList()));
            messageRepository.deleteAll(lines);
            outboxRepository.deleteAll(outboxRepository.findAll().stream()
                    .filter(event -> channelId.equals(event.getAggregateId())).toList());
        }
        for (UUID userId : List.of(ana, bruno, carla, outsider)) {
            notifications.deleteAll(notifications.findAll().stream()
                    .filter(row -> userId.equals(row.getUserId())).toList());
        }
    }

    @Test
    @DisplayName("Scenario 1: Ana writes \"@Bruno mirá esto\"; it is published and Bruno is told where, not what")
    void scenario1BrunoIsToldHeWasMentioned() throws Exception {
        UUID courseId = activeCourseWith(ana, bruno);
        UUID channelId = channelIdOf(courseId);

        MvcResult sent = mockMvc.perform(send(channelId, ana, "@Bruno mirá esto", List.of(bruno)))
                .andExpect(status().isCreated())
                .andReturn();
        String messageId = objectMapper.readTree(sent.getResponse().getContentAsString()).get("id").asText();

        List<UserNotification> mentions = mentionsOf(bruno);
        assertThat(mentions).hasSize(1);
        UserNotification bell = mentions.get(0);
        assertThat(bell.getTitle()).isEqualTo("Ana Alumno te mencionó en el chat grupal");
        assertThat(bell.getBody()).isEmpty();
        assertThat(bell.getTargetUrl()).isEqualTo("/chat/courses/" + courseId + "?message=" + messageId);
        assertThat(mentionsOf(ana)).isEmpty();
    }

    @Test
    @DisplayName("Extra: Bruno, mentioned, gets only the mention bell; Carla, not mentioned, the group one")
    void theMentionedMemberIsNotToldTwice() throws Exception {
        UUID courseId = activeCourseWith(ana, bruno, carla);
        UUID channelId = channelIdOf(courseId);

        mockMvc.perform(send(channelId, ana, "@Bruno mirá esto", List.of(bruno)))
                .andExpect(status().isCreated());

        assertThat(groupBellRecipients(channelId)).containsExactly(carla.toString());
        assertThat(mentionsOf(bruno)).hasSize(1);
        assertThat(mentionsOf(carla)).isEmpty();
    }

    @Test
    @DisplayName("Extra: mentioning oneself, or somebody outside the room, tells nobody and still publishes")
    void selfAndOutsiderMentionsAreIgnored() throws Exception {
        UUID courseId = activeCourseWith(ana, bruno);
        UUID channelId = channelIdOf(courseId);

        mockMvc.perform(send(channelId, ana, "@Ana y @Nadie", List.of(ana, outsider)))
                .andExpect(status().isCreated());

        assertThat(messageRepository.findByChannelId(channelId)).hasSize(1);
        assertThat(mentionsOf(ana)).isEmpty();
        assertThat(mentionsOf(outsider)).isEmpty();
    }

    @Test
    @DisplayName("Scenario 2: Bruno opens a mention three days old, with 200 later lines, on that message")
    void scenario2TheNotificationOpensOnTheMessage() throws Exception {
        UUID courseId = activeCourseWith(ana, bruno);
        UUID channelId = channelIdOf(courseId);
        Instant threeDaysAgo = Instant.now().minus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MILLIS);
        UUID mentioned = line(channelId, "@Bruno mirá esto", threeDaysAgo);
        for (int index = 1; index <= 200; index++) {
            line(channelId, "después " + index, threeDaysAgo.plusSeconds(index));
        }

        MvcResult page = mockMvc.perform(get("/api/notifications/chat/channels/{channelId}/messages", channelId)
                        .header("X-User-Id", bruno)
                        .param("around", mentioned.toString())
                        .param("size", "31"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(16))
                .andReturn();

        JsonNode lines = objectMapper.readTree(page.getResponse().getContentAsString()).get("messages");
        assertThat(lines.get(15).get("id").asText()).isEqualTo(mentioned.toString());
        assertThat(lines.get(0).get("content").asText()).isEqualTo("después 15");
        mockMvc.perform(get("/api/notifications/chat/channels/{channelId}/messages", channelId)
                        .header("X-User-Id", outsider)
                        .param("around", mentioned.toString()))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Scenario 3: in a 1:1 chat \"@Bruno hola\" is plain text; it is published and nobody is told")
    void scenario3InADirectChatTheAtIsPlainText() throws Exception {
        UUID channelId = directRoomOf(ana, bruno);

        mockMvc.perform(send(channelId, ana, "@Bruno hola", List.of(bruno)))
                .andExpect(status().isCreated());

        List<ChatMessage> lines = messageRepository.findByChannelId(channelId);
        assertThat(lines).hasSize(1);
        assertThat(mentionRepository.findByMessageIdIn(lines.stream().map(ChatMessage::getId).toList())).isEmpty();
        assertThat(mentionsOf(bruno)).isEmpty();
    }

    @Test
    @DisplayName("Scenario 3: the room of an archived course takes no message, so nobody is told")
    void scenario3AnArchivedCourseTellsNobody() throws Exception {
        UUID courseId = activeCourseWith(ana, bruno);
        UUID channelId = channelIdOf(courseId);
        archive(courseId, channelId);

        // An archived course leaves its room read-only (HU3/3): the send is refused instead of published.
        mockMvc.perform(send(channelId, ana, "@Bruno hola", List.of(bruno)))
                .andExpect(status().is4xxClientError());

        assertThat(messageRepository.findByChannelId(channelId)).isEmpty();
        assertThat(mentionsOf(bruno)).isEmpty();
    }

    @Test
    @DisplayName("Extra: Bruno silenced the room, so the message is published but he is not told")
    void aMemberWhoSilencedTheRoomIsNotTold() throws Exception {
        UUID courseId = activeCourseWith(ana, bruno);
        UUID channelId = channelIdOf(courseId);
        mockMvc.perform(put("/api/notifications/chat/channels/{channelId}/mute", channelId)
                        .header("X-User-Id", bruno)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"muted\":true}"))
                .andExpect(status().isOk());

        mockMvc.perform(send(channelId, ana, "@Bruno mirá esto", List.of(bruno)))
                .andExpect(status().isCreated());

        assertThat(messageRepository.findByChannelId(channelId)).hasSize(1);
        assertThat(mentionsOf(bruno)).isEmpty();
    }

    @Test
    @DisplayName("Scenario 4: Ana mentions 11 different people; it is refused with a field error and nobody is told")
    void scenario4MoreThanTenMentionsAreRefused() throws Exception {
        UUID courseId = activeCourseWith(ana, bruno);
        UUID channelId = channelIdOf(courseId);
        List<UUID> eleven = new ArrayList<>(List.of(bruno));
        while (eleven.size() < 11) {
            eleven.add(UUID.randomUUID());
        }

        mockMvc.perform(send(channelId, ana, "@todos mirá esto", eleven))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("mentions"))
                .andExpect(jsonPath("$.errors[0].code").value("VALIDATION_TOO_LONG"))
                .andExpect(jsonPath("$.errors[0].params.max").value(10));

        assertThat(messageRepository.findByChannelId(channelId)).isEmpty();
        assertThat(mentionsOf(bruno)).isEmpty();
        assertThat(groupBellRecipients(channelId)).isEmpty();
    }

    @Test
    @DisplayName("Extra: ten distinct mentions are the limit; repeating one of them does not count twice")
    void tenDistinctMentionsAreAccepted() throws Exception {
        UUID courseId = activeCourseWith(ana, bruno);
        UUID channelId = channelIdOf(courseId);
        List<UUID> ten = new ArrayList<>(List.of(bruno, bruno));
        while (ten.size() < 11) {
            ten.add(UUID.randomUUID());
        }

        mockMvc.perform(send(channelId, ana, "@todos mirá esto", ten))
                .andExpect(status().isCreated());

        assertThat(mentionsOf(bruno)).hasSize(1);
    }

    @Test
    @DisplayName("Scenario 5: around a message the page holds 15 older lines, the message and 15 newer ones")
    void scenario5AroundReturnsAPageCentredOnTheMessage() throws Exception {
        UUID courseId = activeCourseWith(ana, bruno);
        UUID channelId = channelIdOf(courseId);
        Instant start = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MILLIS);
        List<UUID> ids = new ArrayList<>();
        for (int index = 1; index <= 40; index++) {
            ids.add(line(channelId, "línea " + index, start.plusSeconds(index)));
        }

        // Asking for more than the cap still gives 31 lines: 15 + the message + 15, newest first.
        MvcResult page = mockMvc.perform(aroundRequest(channelId, bruno, ids.get(19)).param("size", "100"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(31))
                .andReturn();

        JsonNode lines = objectMapper.readTree(page.getResponse().getContentAsString()).get("messages");
        assertThat(lines.get(0).get("content").asText()).isEqualTo("línea 35");
        assertThat(lines.get(15).get("id").asText()).isEqualTo(ids.get(19).toString());
        assertThat(lines.get(30).get("content").asText()).isEqualTo("línea 5");
    }

    @Test
    @DisplayName("Scenario 5: around a message that does not exist, or lives in another room, answers 404")
    void scenario5AroundAnUnknownOrForeignMessageIsNotFound() throws Exception {
        UUID channelId = channelIdOf(activeCourseWith(ana, bruno));
        UUID otherChannelId = channelIdOf(activeCourseWith(ana, bruno));
        UUID elsewhere = line(otherChannelId, "en otra sala", Instant.now().truncatedTo(ChronoUnit.MILLIS));

        mockMvc.perform(aroundRequest(channelId, bruno, UUID.randomUUID()))
                .andExpect(status().isNotFound());
        mockMvc.perform(aroundRequest(channelId, bruno, elsewhere))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Scenario 6: the id in the link of Bruno's bell is the one around opens the page on")
    void scenario6TheBellLinkOpensOnTheMentionedMessage() throws Exception {
        UUID courseId = activeCourseWith(ana, bruno);
        UUID channelId = channelIdOf(courseId);
        Instant start = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MILLIS);
        for (int index = 1; index <= 20; index++) {
            line(channelId, "antes " + index, start.plusSeconds(index));
        }
        mockMvc.perform(send(channelId, ana, "@Bruno mirá esto", List.of(bruno)))
                .andExpect(status().isCreated());
        for (int index = 1; index <= 20; index++) {
            line(channelId, "después " + index, Instant.now().plusSeconds(index).truncatedTo(ChronoUnit.MILLIS));
        }

        String link = mentionsOf(bruno).get(0).getTargetUrl();
        assertThat(link).startsWith("/chat/courses/" + courseId + "?message=");
        UUID linked = UUID.fromString(link.substring(link.indexOf("?message=") + "?message=".length()));
        MvcResult page = mockMvc.perform(aroundRequest(channelId, bruno, linked))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode lines = objectMapper.readTree(page.getResponse().getContentAsString()).get("messages");
        assertThat(lines.get(15).get("id").asText()).isEqualTo(linked.toString());
        assertThat(lines.get(15).get("content").asText()).isEqualTo("@Bruno mirá esto");
        assertThat(lines.get(15).get("mentions").get(0).asText()).isEqualTo(bruno.toString());
    }

    private MockHttpServletRequestBuilder aroundRequest(final UUID channelId, final UUID userId,
                                                        final UUID messageId) {
        return get("/api/notifications/chat/channels/{channelId}/messages", channelId)
                .header("X-User-Id", userId)
                .param("around", messageId.toString());
    }

    /** A 1:1 room of two students of the same course, with both of them in it. */
    private UUID directRoomOf(final UUID first, final UUID second) {
        UUID courseId = activeCourseWith(first, second);
        DirectPlan plan = new DirectPlan(RoomKind.STUDENT_PAIR, courseId, RoomAccess.OPEN,
                ArchiveEffect.UNTOUCHED, false, false, false);
        ChatChannel room = channelRepository.saveAndFlush(ChatChannel.fromPlan(UUID.randomUUID(), "STUDENT_PAIR",
                plan, ConversationKeys.direct(RoomKind.STUDENT_PAIR, courseId, first, second), Instant.now(), Organizations.ORG_A));
        for (UUID student : List.of(first, second)) {
            memberRepository.saveAndFlush(new ChatChannelMember(UUID.randomUUID(), room.getId(), student,
                    ParticipantRole.STUDENT, Instant.now()));
        }
        channels.add(room.getId());
        return room.getId();
    }

    /** Archives the course and closes its room, what the course lifecycle does on archive. */
    private void archive(final UUID courseId, final UUID channelId) {
        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ARCHIVED, Instant.now()));
        ChatChannel room = channelRepository.findById(channelId).orElseThrow();
        room.applyAccess(RoomAccess.CLOSED, Instant.now());
        channelRepository.saveAndFlush(room);
    }

    private UUID activeCourseWith(final UUID... students) {
        UUID courseId = UUID.randomUUID();
        courseRepository.saveAndFlush(new CourseProjection(courseId, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        for (UUID student : students) {
            membershipRepository.saveAndFlush(new CourseMembershipProjection(courseId, student,
                    ParticipantRole.STUDENT, Instant.now()));
        }
        provisioning.provision(courseId);
        return courseId;
    }

    private UUID channelIdOf(final UUID courseId) {
        UUID channelId = channelRepository.findByPairKey(ConversationKeys.group(courseId)).orElseThrow().getId();
        channels.add(channelId);
        return channelId;
    }

    private UUID line(final UUID channelId, final String content, final Instant createdAt) {
        UUID id = UUID.randomUUID();
        messageRepository.saveAndFlush(ChatMessage.builder()
                .id(id)
                .channelId(channelId)
                .author(ana, AuthorRole.STUDENT)
                .content(content)
                .moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(createdAt)
                .build());
        return id;
    }

    /** Mention rows stored for the person. The bell list leaves them out; the chat button counts them. */
    private List<UserNotification> mentionsOf(final UUID userId) {
        return notifications.findAll().stream()
                .filter(row -> userId.equals(row.getUserId()))
                .filter(row -> ChatBellNotifier.MENTION_TYPE.equals(row.getNotificationType()))
                .toList();
    }

    /** Who the outbox will give the generic group bell ({@code CHAT_MESSAGE_SENT}) for the channel. */
    private List<String> groupBellRecipients(final UUID channelId) throws Exception {
        List<String> recipients = new ArrayList<>();
        for (var event : outboxRepository.findAll()) {
            if (channelId.equals(event.getAggregateId())
                    && ChatMessageEventPublisher.EVENT_TYPE.equals(event.getEventType())) {
                recipients.add(objectMapper.readTree(event.getPayload()).path("payload").path("recipient_id").asText());
            }
        }
        return recipients;
    }

    private MockHttpServletRequestBuilder send(final UUID channelId, final UUID senderId, final String content,
                                               final List<UUID> mentions) throws Exception {
        return post("/api/notifications/chat/channels/" + channelId + "/messages")
                .header("X-User-Id", senderId)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        new SendMessageRequest(content, null, null, null, mentions)));
    }
}
