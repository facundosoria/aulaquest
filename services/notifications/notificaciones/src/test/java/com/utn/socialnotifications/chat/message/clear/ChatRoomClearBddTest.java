package com.utn.socialnotifications.chat.message.clear;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.message.SendMessageRequest;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.chat.roster.CourseRosterRepository;
import com.utn.socialnotifications.chat.support.MockPersonAuthenticationFilter;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/**
 * HU-10 T04: a clear only hides messages from the user who cleared; the other member's view is intact.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class ChatRoomClearBddTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CourseRosterProjector roster;

    @Autowired
    private ChatChannelRepository channels;

    @Autowired
    private ChatChannelMemberRepository members;

    @Autowired
    private ChatMessageRepository messages;

    @Autowired
    private CourseRosterRepository rosterRows;

    @Autowired
    private ChatRoomClearMarkRepository clearMarks;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(new MockPersonAuthenticationFilter())
                .defaultRequest(get("/")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID,
                                Organizations.ORG_A.toString()))
                .build();
    }

    @AfterEach
    void cleanup() {
        messages.deleteAll();
        clearMarks.deleteAll();
        members.deleteAll();
        channels.deleteAll();
        rosterRows.deleteAll();
    }

    @Test
    void afterClearHistoryIsEmptyForClearerAndFullForOther() throws Exception {
        UUID ada = UUID.randomUUID();
        UUID bea = UUID.randomUUID();
        String roomId = openPair(UUID.randomUUID(), ada, bea);

        send(ada, roomId, "hola bea");

        // ada clears
        mockMvc.perform(post("/api/notifications/chat/rooms/" + roomId + "/clear")
                        .header("X-User-Id", ada))
                .andExpect(status().isNoContent());

        // ada's history is empty
        mockMvc.perform(get("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ada))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages").isArray())
                .andExpect(jsonPath("$.messages.length()").value(0));

        // bea's history still has the message
        mockMvc.perform(get("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", bea))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(1));
    }

    @Test
    void newMessageAfterClearIsVisibleToBoth() throws Exception {
        UUID ada = UUID.randomUUID();
        UUID bea = UUID.randomUUID();
        String roomId = openPair(UUID.randomUUID(), ada, bea);

        send(ada, roomId, "antes del vaciado");

        // ada clears
        mockMvc.perform(post("/api/notifications/chat/rooms/" + roomId + "/clear")
                        .header("X-User-Id", ada))
                .andExpect(status().isNoContent());

        // bea sends a new message after the clear
        send(bea, roomId, "mensaje nuevo");

        // both see the new message
        mockMvc.perform(get("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ada))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(1))
                .andExpect(jsonPath("$.messages[0].content").value("mensaje nuevo"));

        mockMvc.perform(get("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", bea))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(2));
    }

    @Test
    void secondClearIsIdempotentAndHidesEarlierMessages() throws Exception {
        UUID ada = UUID.randomUUID();
        UUID bea = UUID.randomUUID();
        String roomId = openPair(UUID.randomUUID(), ada, bea);

        send(ada, roomId, "primer mensaje");

        // first clear
        mockMvc.perform(post("/api/notifications/chat/rooms/" + roomId + "/clear")
                        .header("X-User-Id", ada))
                .andExpect(status().isNoContent());

        send(bea, roomId, "segundo mensaje");

        // second clear (ada clears again, hiding also the second message)
        mockMvc.perform(post("/api/notifications/chat/rooms/" + roomId + "/clear")
                        .header("X-User-Id", ada))
                .andExpect(status().isNoContent());

        // ada's history is empty again
        mockMvc.perform(get("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ada))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(0));
    }

    @Test
    void clearByNonMemberReturnsForbidden() throws Exception {
        UUID ada = UUID.randomUUID();
        UUID bea = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        String roomId = openPair(UUID.randomUUID(), ada, bea);

        mockMvc.perform(post("/api/notifications/chat/rooms/" + roomId + "/clear")
                        .header("X-User-Id", stranger))
                .andExpect(status().isForbidden());
    }

    private String openPair(final UUID courseId, final UUID first, final UUID second) throws Exception {
        roster.enrollActive(courseId, first);
        roster.enrollActive(courseId, second);
        MvcResult result = mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-User-Id", first.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new OpenConversationRequest(
                                new PersonBody(first, ParticipantRole.STUDENT),
                                new PersonBody(second, ParticipantRole.STUDENT),
                                new CourseBody(courseId, CoursePhase.ACTIVE, List.of(first, second), List.of())))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private void send(final UUID userId, final String roomId, final String content) throws Exception {
        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new SendMessageRequest(content))))
                .andExpect(status().isCreated());
    }

    private String json(final Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}
