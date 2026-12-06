package com.utn.socialnotifications.chat.block;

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
import com.utn.socialnotifications.support.Organizations;
import java.time.Clock;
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
 * HU-13 T03: the send path rejects a message when the recipient has blocked the sender.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class PeerBlockBddTest {

    private static final String PRINCIPAL_TYPE = "X-Principal-Type";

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
    private ChatUserBlockRepository blockRepository;

    @Autowired
    private Clock clock;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterEach
    void cleanup() {
        messages.deleteAll();
        blockRepository.deleteAll();
        members.deleteAll();
        channels.deleteAll();
        rosterRows.deleteAll();
    }

    @Test
    void blockedSenderIsRejectedWithPeerBlocked() throws Exception {
        UUID ada = UUID.randomUUID();
        UUID bea = UUID.randomUUID();
        String roomId = openPair(UUID.randomUUID(), ada, bea);

        // bea blocks ada
        blockRepository.save(new ChatUserBlock(UUID.randomUUID(), bea, ada, clock.instant()));

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ada).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new SendMessageRequest("hola"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_CHAT_PEER_BLOCKED"));
    }

    @Test
    void blockerCannotSendToBlockedUser() throws Exception {
        UUID ada = UUID.randomUUID();
        UUID bea = UUID.randomUUID();
        String roomId = openPair(UUID.randomUUID(), ada, bea);

        // bea blocks ada — the block cuts the chat both ways, so bea cannot write either
        blockRepository.save(new ChatUserBlock(UUID.randomUUID(), bea, ada, clock.instant()));

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", bea).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new SendMessageRequest("sigo escribiendo"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOTIFICATIONS_CHAT_PEER_BLOCKED"));
    }

    @Test
    void unblockingAllowsBlockedSenderAgain() throws Exception {
        UUID ada = UUID.randomUUID();
        UUID bea = UUID.randomUUID();
        String roomId = openPair(UUID.randomUUID(), ada, bea);

        ChatUserBlock block = blockRepository.save(new ChatUserBlock(UUID.randomUUID(), bea, ada, clock.instant()));

        // ada is blocked — send is rejected
        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ada).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new SendMessageRequest("hola"))))
                .andExpect(status().isForbidden());

        // bea unblocks ada
        block.deactivate();
        blockRepository.save(block);

        // ada can now send
        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ada).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new SendMessageRequest("hola de nuevo"))))
                .andExpect(status().isCreated());
    }

    private String openPair(final UUID courseId, final UUID first, final UUID second) throws Exception {
        roster.enrollActive(courseId, first);
        roster.enrollActive(courseId, second);
        MvcResult result = mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-User-Id", first.toString()).header("X-User-Roles", "STUDENT")
                        .header(PRINCIPAL_TYPE, "user")
                        .header("X-Organization-Id", "0a000000-0000-4000-8000-00000000000a")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new OpenConversationRequest(
                                new PersonBody(first, ParticipantRole.STUDENT),
                                new PersonBody(second, ParticipantRole.STUDENT),
                                new CourseBody(courseId, CoursePhase.ACTIVE, List.of(first, second), List.of())))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private String json(final Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}
