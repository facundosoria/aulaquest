package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.controller.ChatController;
import com.utn.socialnotifications.chat.controller.ConversationController;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.dto.ChatMessageDto;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import java.util.List;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.support.Organizations;

/**
 * The old {@code POST /api/notifications/chat/messages} still answers, but it goes through the single send path:
 * it can no longer skip the room rules or the text rules.
 */
@SpringBootTest
@Transactional
class LegacySendEndpointTest {

    private static final UUID ADA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID BEA = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID CAL = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
    private static final UUID COURSE = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Autowired
    private ConversationController conversationController;

    @Autowired
    private ConversationExceptionHandler conversationExceptionHandler;

    @Autowired
    private ChatController chatController;

    @Autowired
    private MessageExceptionHandler messageExceptionHandler;

    @Autowired
    private ChatMessageRepository messages;

    @Autowired
    private ChatChannelRepository channels;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CourseRosterProjector roster;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = WireMockMvc.standalone(conversationController, chatController)
                .setControllerAdvice(messageExceptionHandler, conversationExceptionHandler)
                .addPlaceholderValue("app.chat.api-path", "/api/notifications/chat")
                .build();
    }

    @Test
    void anAllowedMessageIsStoredAndAnsweredAsNotBlocked() throws Exception {
        String channelId = open();

        mockMvc.perform(send(channelId, ADA, "hello"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.blocked").value(false))
                .andExpect(jsonPath("$.body").value("hello"))
                .andExpect(jsonPath("$.author_id").value(ADA.toString()));

        assertEquals(1, messages.count());
    }

    @Test
    void aClosedRoomIsRefusedWhicheverEndpointIsCalled() throws Exception {
        String channelId = open();
        close(channelId, RoomAccess.CLOSED);

        mockMvc.perform(send(channelId, ADA, "still there?"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("ROOM_CLOSED"));

        assertEquals(0, messages.count());
    }

    @Test
    void anEncodedImageIsRefusedOnTheOldEndpointToo() throws Exception {
        String channelId = open();

        mockMvc.perform(send(channelId, ADA, "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAE"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("UNSUPPORTED_CONTENT"));

        assertEquals(0, messages.count());
    }

    @Test
    void someoneOutsideTheChannelIsRefused() throws Exception {
        String channelId = open();

        mockMvc.perform(send(channelId, CAL, "let me in"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("NOT_A_MEMBER"));

        assertEquals(0, messages.count());
    }

    @Test
    void theAuthorInTheBodyIsIgnored() throws Exception {
        String channelId = open();

        mockMvc.perform(post("/api/notifications/chat/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new ChatMessageDto(UUID.fromString(channelId), BEA, "hello", false))))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.author_id").value(ADA.toString()));

        assertEquals(ADA, messages.findAll().get(0).getAuthorId());
    }

    private MockHttpServletRequestBuilder send(final String channelId, final UUID userId, final String body)
            throws Exception {
        return post("/api/notifications/chat/messages")
                .header("X-User-Id", userId).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        new ChatMessageDto(UUID.fromString(channelId), null, body, false)));
    }

    private String open() throws Exception {
        roster.enrollActive(COURSE, ADA);
        roster.enrollActive(COURSE, BEA);
        CourseBody course = new CourseBody(COURSE, CoursePhase.ACTIVE, List.of(ADA, BEA, CAL), List.of());
        OpenConversationRequest request = new OpenConversationRequest(
                new PersonBody(ADA, ParticipantRole.STUDENT), new PersonBody(BEA, ParticipantRole.STUDENT), course);
        MvcResult result = mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", ADA.toString()).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private void close(final String roomId, final RoomAccess access) {
        ChatChannel channel = channels.findById(UUID.fromString(roomId)).orElseThrow();
        channel.applyAccess(access, Instant.now());
        channels.saveAndFlush(channel);
    }
}
