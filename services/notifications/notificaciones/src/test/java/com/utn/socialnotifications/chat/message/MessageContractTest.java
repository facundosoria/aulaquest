package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.support.Organizations;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

/**
 * Contract of the send endpoint as the real application serves it: full context and the real filter.
 */
@SpringBootTest
@Transactional
class MessageContractTest {

    private static final UUID ADA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID BEA = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID CAL = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
    private static final UUID COURSE = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private BodySizeLimitFilter bodySizeLimitFilter;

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
        mockMvc = MockMvcBuilders.webAppContextSetup(context).addFilters(bodySizeLimitFilter).build();
    }

    @Test
    void aPathParameterDoesNotEscapeTheBodyLimit() throws Exception {
        String roomId = open();
        String oversized = objectMapper.writeValueAsString(new SendMessageRequest("a b ".repeat(5000)));

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages;x=1")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oversized))
                .andExpect(status().isPayloadTooLarge());

        assertEquals(0, messages.count());
    }

    @Test
    void aLargeMultipartUploadIsUnsupportedMediaTypeNotPayloadTooLarge() throws Exception {
        String roomId = open();
        byte[] file = new byte[10_000];

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType("multipart/form-data; boundary=xyz")
                        .content(file))
                .andExpect(status().isUnsupportedMediaType());

        assertEquals(0, messages.count());
    }

    @Test
    void aBodyWithoutContentTypeIsUnsupportedMediaType() throws Exception {
        String roomId = open();

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages").header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString()).content("{}"))
                .andExpect(status().isUnsupportedMediaType());

        assertEquals(0, messages.count());
    }

    @Test
    void aNumericContentIsABadRequestAndNothingIsStored() throws Exception {
        String roomId = open();

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":12345}"))
                .andExpect(status().isBadRequest());

        assertEquals(0, messages.count());
    }

    @Test
    void aClientIdThatIsNotAJsonStringIsABadRequestAndNothingIsStored() throws Exception {
        String roomId = open();

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"hello\",\"client_message_id\":12345}"))
                .andExpect(status().isBadRequest());

        assertEquals(0, messages.count());
    }

    @Test
    void aReplyTypeThatIsNotAJsonStringIsABadRequestAndNothingIsStored() throws Exception {
        String roomId = open();

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"hello\",\"reply_type\":1}"))
                .andExpect(status().isBadRequest());

        assertEquals(0, messages.count());
    }

    @Test
    void mentionsThatAreNotAnArrayOfIdsAreABadRequestAndNothingIsStored() throws Exception {
        String roomId = open();

        for (String mentions : List.of("\"" + BEA + "\"", "[12345]", "[\"not-an-id\"]")) {
            mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                            .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"content\":\"hello\",\"mentions\":" + mentions + "}"))
                    .andExpect(status().isBadRequest());
        }

        assertEquals(0, messages.count());
    }

    @Test
    void moreThanTenMentionsAreABadRequestOnTheMentionsField() throws Exception {
        String roomId = open();
        String eleven = java.util.stream.IntStream.range(0, 11)
                .mapToObj(index -> "\"" + UUID.randomUUID() + "\"")
                .collect(java.util.stream.Collectors.joining(",", "[", "]"));

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"hello\",\"mentions\":" + eleven + "}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("TOO_MANY_MENTIONS"));

        assertEquals(0, messages.count());
    }

    @Test
    void aBooleanContentIsABadRequestAndNothingIsStored() throws Exception {
        String roomId = open();

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":true}"))
                .andExpect(status().isBadRequest());

        assertEquals(0, messages.count());
    }

    @Test
    void anOutsiderLearnsNothingAboutAClosedRoom() throws Exception {
        String roomId = open();
        close(roomId, RoomAccess.CLOSED);

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", CAL).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new SendMessageRequest("hello"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("NOT_A_MEMBER"));

        assertEquals(0, messages.count());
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
