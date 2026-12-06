package com.utn.socialnotifications.chat.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.controller.ConversationController;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.Person;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.directory.DirectoryLookup;
import com.utn.socialnotifications.chat.directory.UserDirectoryPort;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * HTTP behaviour of the admin support chat (HU3/5, T02 and T07): the motive is required and stored,
 * and a room is only readable by its members.
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/5 / T02 — Admin support HTTP")
class AdminSupportHttpTest {

    private static final UUID ADMIN = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");
    private static final UUID ADA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");
    private static final UUID BEA = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");
    private static final UUID COURSE = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Autowired
    private ConversationController conversationController;

    @Autowired
    private ConversationExceptionHandler conversationExceptionHandler;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private CourseRosterProjector roster;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private UserDirectoryPort directoryPort;

    @Autowired
    private ConversationService conversationService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        when(directoryPort.lookup(any(), any())).thenReturn(
                new DirectoryLookup(ADA, "STUDENT", "ACTIVE", "Ada", "Lovelace", "Ada Lovelace"));
        mockMvc = WireMockMvc.standalone(conversationController)
                .setControllerAdvice(conversationExceptionHandler)
                .build();
    }

    @Test
    @DisplayName("Admins have no chat: a support room cannot be opened and nothing is stored")
    void anAdminCannotOpenASupportRoom() {
        final long before = channelRepository.count();

        assertThatThrownBy(() -> mockMvc.perform(openSupport("soporte")))
                .hasRootCauseInstanceOf(PermissionDeniedException.class);

        assertThat(channelRepository.count()).isEqualTo(before);
        assertThat(channelRepository.findAll()).noneMatch(channel -> channel.getRoomKind() == RoomKind.ADMIN_DIRECT);
    }

    @Test
    @DisplayName("An ADMIN cannot read a room")
    void anAdminCannotReadAStrangerRoom() throws Exception {
        String roomId = openStudentPair();

        assertThatThrownBy(() -> mockMvc.perform(get("/api/notifications/chat/conversations/" + roomId + "/access")
                        .header("X-User-Id", ADMIN).header(IdentityHeaders.USER_ROLES, "ADMIN").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())))
                .hasRootCauseInstanceOf(PermissionDeniedException.class);
        assertThatThrownBy(() -> mockMvc.perform(get("/api/notifications/chat/conversations/" + roomId + "/members")
                        .header("X-User-Id", ADMIN).header(IdentityHeaders.USER_ROLES, "ADMIN").header("X-Principal-Type", "user").header("X-Organization-Id", Organizations.ORG_A.toString())))
                .hasRootCauseInstanceOf(PermissionDeniedException.class);
    }

    @Test
    @DisplayName("The support service still asks for a motive; only its route is closed to admins")
    void theSupportServiceNeedsAReason() {
        assertThatThrownBy(() -> asAdmin(() -> supportRoom(null))).isInstanceOf(InvalidChatRequestException.class);
        assertThatThrownBy(() -> asAdmin(() -> supportRoom("   "))).isInstanceOf(InvalidChatRequestException.class);
        assertThatThrownBy(() -> asAdmin(() -> supportRoom("a".repeat(101))))
                .isInstanceOf(InvalidChatRequestException.class);
    }

    @Test
    @DisplayName("The support service stores the motive and the room is part of the academic record")
    void theSupportServiceStoresTheReason() {
        final ConversationResponse room = asAdmin(() -> supportRoom("soporte"));

        final ChatChannel channel = channelRepository.findById(room.id()).orElseThrow();
        assertThat(channel.getRoomKind()).isEqualTo(RoomKind.ADMIN_DIRECT);
        assertThat(channel.getReason()).isEqualTo("soporte");
        assertThat(channel.isAcademicRecord()).isTrue();
        assertThat(asAdmin(() -> supportRoom("soporte")).id()).isEqualTo(room.id());
    }

    private ConversationResponse supportRoom(final String reason) {
        return conversationService.openSupport(new Person(ADMIN, ParticipantRole.ADMIN),
                new Person(ADA, ParticipantRole.STUDENT), reason, Organizations.ORG_A);
    }

    /** Runs the call inside a request that carries the gateway headers of an admin. */
    private static <T> T asAdmin(final Supplier<T> call) {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, ADMIN.toString());
        request.addHeader(IdentityHeaders.USER_ROLES, "ADMIN");
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString());
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            return call.get();
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder openSupport(final String reason)
            throws Exception {
        return post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header("X-User-Id", ADMIN.toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(new OpenConversationRequest(new PersonBody(ADMIN, ParticipantRole.ADMIN),
                        student(ADA), null, reason)));
    }

    private String openStudentPair() throws Exception {
        roster.enrollActive(COURSE, ADA);
        roster.enrollActive(COURSE, BEA);
        MvcResult result = mockMvc.perform(post("/api/notifications/chat/conversations")
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .header("X-User-Id", ADA.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new OpenConversationRequest(student(ADA), student(BEA),
                                new CourseBody(COURSE, CoursePhase.ACTIVE, List.of(ADA, BEA), List.of())))))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("id").asText();
    }

    private PersonBody student(final UUID id) {
        return new PersonBody(id, ParticipantRole.STUDENT);
    }

    private String json(final Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}
