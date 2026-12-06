package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.controller.ConversationController;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.course.model.CourseMembershipProjection;
import com.utn.socialnotifications.chat.course.model.CourseProjection;
import com.utn.socialnotifications.chat.course.model.CourseStatus;
import com.utn.socialnotifications.chat.course.repository.CourseMembershipProjectionRepository;
import com.utn.socialnotifications.chat.course.repository.CourseProjectionRepository;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.conversation.ConversationBodies;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.support.Organizations;

@SpringBootTest
@Transactional
class MessageHttpTest {

    private static final UUID ADA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID BEA = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID CAL = UUID.fromString("ffffffff-ffff-ffff-ffff-ffffffffffff");
    private static final UUID TEO = UUID.fromString("cccccccc-cccc-cccc-cccc-cccccccccccc");
    private static final UUID COURSE = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Autowired
    private ConversationController conversationController;

    @Autowired
    private ConversationExceptionHandler conversationExceptionHandler;

    @Autowired
    private MessageController messageController;

    @Autowired
    private MessageExceptionHandler messageExceptionHandler;

    @Autowired
    private ChatMessageRepository messages;

    @Autowired
    private ChatChannelRepository channels;

    @Autowired
    private ConversationService conversations;

    @Autowired
    private CourseRosterProjector roster;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private CourseProjectionRepository courseProjectionRepository;

    @Autowired
    private CourseMembershipProjectionRepository membershipProjectionRepository;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = WireMockMvc.standalone(conversationController, messageController)
                .setControllerAdvice(messageExceptionHandler, conversationExceptionHandler)
                .build();
        // The teacher-student open and send validate the link against the projection (HU3/4).
        courseProjectionRepository.saveAndFlush(new CourseProjection(COURSE, Organizations.ORG_A, CourseStatus.ACTIVE, Instant.now()));
        membershipProjectionRepository.saveAndFlush(
                new CourseMembershipProjection(COURSE, ADA, ParticipantRole.STUDENT, Instant.now()));
        membershipProjectionRepository.saveAndFlush(
                new CourseMembershipProjection(COURSE, TEO, ParticipantRole.PROFESSOR, Instant.now()));
    }

    @Test
    void aStudentPairExchangesTextAndTheRowIsStored() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(send(roomId, ADA, "hello"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.channel_id").value(roomId))
                .andExpect(jsonPath("$.sender_id").value(ADA.toString()))
                .andExpect(jsonPath("$.content").value("hello"))
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.moderation_status").doesNotExist());

        assertEquals(1, messages.count());
    }

    @Test
    void aStudentAndATeacherCanWriteToEachOther() throws Exception {
        String roomId = open(student(ADA), teacher(TEO), CoursePhase.ACTIVE);

        mockMvc.perform(send(roomId, TEO, "question?")).andExpect(status().isCreated());
        mockMvc.perform(send(roomId, ADA, "answer")).andExpect(status().isCreated());

        assertEquals(2, messages.count());
    }

    @Test
    void theGroupRoomOfACourseAcceptsItsRoster() throws Exception {
        String roomId = conversations.provisionCourseGroup(ConversationBodies.course(course(CoursePhase.ACTIVE)), false,
                Organizations.ORG_A).id().toString();

        mockMvc.perform(send(roomId, CAL, "hi all")).andExpect(status().isCreated());

        assertEquals(1, messages.count());
    }

    @Test
    void aSenderOutsideTheRoomIsRefusedAndNothingIsStored() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(send(roomId, CAL, "let me in"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("NOT_A_MEMBER"));

        assertEquals(0, messages.count());
    }

    @Test
    void aStudentPairClosedByAnInactiveCourseKeepsRefusingWrites() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        close(roomId, RoomAccess.CLOSED);

        mockMvc.perform(send(roomId, ADA, "still there?"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("ROOM_CLOSED"));

        assertEquals(0, messages.count());
    }

    @Test
    void anArchivedRoomRefusesWrites() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        close(roomId, RoomAccess.HIDDEN);

        mockMvc.perform(send(roomId, ADA, "too late"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("ROOM_ARCHIVED"));

        assertEquals(0, messages.count());
    }

    @Test
    void anUnknownRoomIsNotFound() throws Exception {
        mockMvc.perform(send(UUID.randomUUID().toString(), ADA, "hello"))
                .andExpect(status().isNotFound());

        assertEquals(0, messages.count());
    }

    @Test
    void aRequestWithoutTheGatewayIdentityIsABadRequest() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"hello\"}"))
                .andExpect(status().isBadRequest());

        assertEquals(0, messages.count());
    }

    @Test
    void theAuthorComesFromTheGatewayHeaderAndNotFromTheBody() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"content\":\"hello\",\"senderId\":\"" + BEA + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sender_id").value(ADA.toString()));
    }

    @Test
    void theStoredRowCarriesTheAuthorRoleOfTheMember() throws Exception {
        String roomId = open(student(ADA), teacher(TEO), CoursePhase.ACTIVE);

        mockMvc.perform(send(roomId, TEO, "question?")).andExpect(status().isCreated());

        com.utn.socialnotifications.chat.model.ChatMessage stored = messages.findAll().get(0);
        assertEquals(com.utn.socialnotifications.chat.model.AuthorRole.PROFESSOR, stored.getAuthorRole());
        assertEquals(com.utn.socialnotifications.chat.model.ModerationStatus.ALLOWED, stored.getModerationStatus());
    }

    @Test
    void blankContentIsABadRequestWithItsReason() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(send(roomId, ADA, "   "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("BLANK"));

        assertEquals(0, messages.count());
    }

    @Test
    void contentOverTheLimitIsABadRequestWithItsReason() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(send(roomId, ADA, "a b ".repeat(501)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("TOO_LONG"));

        assertEquals(0, messages.count());
    }

    @Test
    void anEncodedImageIsUnprocessableAndNothingIsStored() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(send(roomId, ADA, "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAE"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("UNSUPPORTED_CONTENT"));

        assertEquals(0, messages.count());
    }

    @Test
    void anEmojiOutsideTheAgreedListIsUnprocessableAndNothingIsStored() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(send(roomId, ADA, "hola \uD83E\uDD84"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("UNSUPPORTED_CONTENT"));

        assertEquals(0, messages.count());
    }

    @Test
    void anAgreedEmojiIsStoredAndDelivered() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(send(roomId, ADA, "hola \uD83D\uDE00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.content").value("hola \uD83D\uDE00"));

        assertEquals(1, messages.count());
    }

    @Test
    void aCodeBlockWithALongHashIsDelivered() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        String hash = "a1b2c3d4".repeat(25);

        mockMvc.perform(send(roomId, ADA, "my hash:\n```\n" + hash + "\n```"))
                .andExpect(status().isCreated());

        assertEquals(1, messages.count());
    }

    @Test
    void onlyJsonIsAccepted() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(post("/api/notifications/chat/channels/" + roomId + "/messages")
                        .header("X-User-Id", ADA).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.MULTIPART_FORM_DATA)
                        .content("--x"))
                .andExpect(status().isUnsupportedMediaType());

        assertEquals(0, messages.count());
    }

    @Test
    void aRetriedSendAnswersTheStoredMessageWith200AndStoresNothingNew() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        MvcResult first = mockMvc.perform(sendWithClientId(roomId, ADA, "hello", "c-1"))
                .andExpect(status().isCreated())
                .andReturn();
        String firstId = objectMapper.readTree(first.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(sendWithClientId(roomId, ADA, "hello", "c-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(firstId))
                .andExpect(jsonPath("$.content").value("hello"));

        assertEquals(1, messages.count());
    }

    @Test
    void theSameClientIdFromAnotherAuthorIsANewMessage() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(sendWithClientId(roomId, ADA, "hello", "c-1")).andExpect(status().isCreated());
        mockMvc.perform(sendWithClientId(roomId, BEA, "hello", "c-1")).andExpect(status().isCreated());

        assertEquals(2, messages.count());
    }

    @Test
    void aClientIdThatDoesNotFitIsRefused() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(sendWithClientId(roomId, ADA, "hello", "x".repeat(81)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("INVALID_CLIENT_ID"));

        assertEquals(0, messages.count());
    }

    // ---- threads and quotes ----

    @Test
    void aReplyToARootIsStoredInTheThreadAndCountedOnTheRoot() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        String rootId = sendAndGetId(roomId, ADA, "root");

        mockMvc.perform(reply(roomId, BEA, "answer", rootId, null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.parent_message_id").value(rootId))
                .andExpect(jsonPath("$.reply_type").value("THREAD_REPLY"));

        com.utn.socialnotifications.chat.model.ChatMessage root = messages.findById(UUID.fromString(rootId))
                .orElseThrow();
        assertEquals(1, root.getThreadReplyCount());
        assertEquals(true, root.isThreadRoot());
    }

    @Test
    void aQuoteIsStoredWithItsParentButTheRootIsNotCountedAsAThread() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        String rootId = sendAndGetId(roomId, ADA, "root");

        mockMvc.perform(reply(roomId, BEA, "as you said", rootId, "QUOTE"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reply_type").value("QUOTE"));

        assertEquals(0, messages.findById(UUID.fromString(rootId)).orElseThrow().getThreadReplyCount());
    }

    @Test
    void aThreadReplyToAReplyIsRefusedBecauseThreadsAreOneLevelDeep() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        String rootId = sendAndGetId(roomId, ADA, "root");
        MvcResult answer = mockMvc.perform(reply(roomId, BEA, "answer", rootId, null))
                .andExpect(status().isCreated()).andReturn();
        String answerId = objectMapper.readTree(answer.getResponse().getContentAsString()).get("id").asText();

        mockMvc.perform(reply(roomId, ADA, "answer to the answer", answerId, null))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("NESTED_THREAD"));

        assertEquals(2, messages.count());
    }

    @Test
    void aParentThatDoesNotExistIsRefusedAndNothingIsStored() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);

        mockMvc.perform(reply(roomId, ADA, "answer", UUID.randomUUID().toString(), null))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("PARENT_NOT_FOUND"));

        assertEquals(0, messages.count());
    }

    @Test
    void aParentOfAnotherChannelIsReportedAsNotFound() throws Exception {
        String roomOfBea = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        String roomOfCal = open(student(ADA), student(CAL), CoursePhase.ACTIVE);
        String foreignParent = sendAndGetId(roomOfBea, BEA, "private to the other room");

        mockMvc.perform(reply(roomOfCal, ADA, "answer", foreignParent, null))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.reason").value("PARENT_NOT_FOUND"));
    }

    @Test
    void aDirectMessageThatNamesAParentIsAMalformedRequest() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        String rootId = sendAndGetId(roomId, ADA, "root");

        mockMvc.perform(reply(roomId, BEA, "answer", rootId, "DIRECT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("INVALID_REPLY"));
    }

    @Test
    void aReplyTypeThatDoesNotExistIsAMalformedRequest() throws Exception {
        String roomId = open(student(ADA), student(BEA), CoursePhase.ACTIVE);
        String rootId = sendAndGetId(roomId, ADA, "root");

        mockMvc.perform(reply(roomId, BEA, "answer", rootId, "SHOUT"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.reason").value("INVALID_REPLY"));
    }

    private String sendAndGetId(final String roomId, final UUID senderId, final String content) throws Exception {
        MvcResult result = mockMvc.perform(send(roomId, senderId, content))
                .andExpect(status().isCreated()).andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder reply(
            final String roomId, final UUID senderId, final String content, final String parentId,
            final String replyType) throws Exception {
        return post("/api/notifications/chat/channels/" + roomId + "/messages")
                .header("X-User-Id", senderId).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(new SendMessageRequest(content, null, UUID.fromString(parentId), replyType)));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder sendWithClientId(
            final String roomId, final UUID senderId, final String content, final String clientId)
            throws Exception {
        return post("/api/notifications/chat/channels/" + roomId + "/messages")
                .header("X-User-Id", senderId).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(new SendMessageRequest(content, clientId)));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder send(
            final String roomId, final UUID senderId, final String content) throws Exception {
        return post("/api/notifications/chat/channels/" + roomId + "/messages")
                .header("X-User-Id", senderId).header("X-User-Roles", "STUDENT").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(new SendMessageRequest(content)));
    }

    private void close(final String roomId, final RoomAccess access) {
        ChatChannel channel = channels.findById(UUID.fromString(roomId)).orElseThrow();
        channel.applyAccess(access, Instant.now());
        channels.saveAndFlush(channel);
    }

    private String open(final PersonBody actor, final PersonBody peer, final CoursePhase phase) throws Exception {
        if (actor.role() == ParticipantRole.STUDENT && peer.role() == ParticipantRole.STUDENT
                && phase == CoursePhase.ACTIVE) {
            roster.enrollActive(COURSE, actor.id());
            roster.enrollActive(COURSE, peer.id());
        }
        MvcResult result = mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", actor.id().toString())
                        .header(IdentityHeaders.USER_ROLES, actor.role().name())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new OpenConversationRequest(actor, peer, course(phase)))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private PersonBody student(final UUID id) {
        return new PersonBody(id, ParticipantRole.STUDENT);
    }

    private PersonBody teacher(final UUID id) {
        return new PersonBody(id, ParticipantRole.PROFESSOR);
    }

    private CourseBody course(final CoursePhase phase) {
        return new CourseBody(COURSE, phase, List.of(ADA, BEA, CAL), List.of(TEO));
    }

    private String json(final Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}
