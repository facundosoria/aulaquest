package com.utn.socialnotifications.chat.conversation;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.controller.ConversationController;
import com.utn.socialnotifications.chat.controller.ConversationExceptionHandler;
import com.utn.socialnotifications.chat.directory.DirectoryLookup;
import com.utn.socialnotifications.chat.directory.UserDirectoryPort;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.roster.CourseRosterProjector;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.common.security.IdentityHeaders;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

/**
 * The open endpoint takes the actor from the authenticated caller, never from the body alone.
 */
@SpringBootTest
@Transactional
@SuppressWarnings("PMD.CommentSize")
class ConversationActorIdentityTest {

    /** Open path. */
    private static final String PATH = "/api/notifications/chat/conversations";

    /** Identity header the gateway injects. */
    private static final String USER_ID = "X-User-Id";

    /** First student of the pair. */
    private static final UUID ANA = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    /** Second student of the pair. */
    private static final UUID BRUNO = UUID.fromString("bbbbbbbb-bbbb-bbbb-bbbb-bbbbbbbbbbbb");

    /** Authenticated user who is not in the course. */
    private static final UUID EDUARDO = UUID.fromString("eeeeeeee-eeee-eeee-eeee-eeeeeeeeeeee");

    /** Support admin. */
    private static final UUID ADMIN = UUID.fromString("dddddddd-dddd-dddd-dddd-dddddddddddd");

    /** Course shared by the pair. */
    private static final UUID COURSE = UUID.fromString("11111111-1111-1111-1111-111111111111");

    /** Controller under test. */
    @Autowired
    private ConversationController conversationController;

    /** Advice that maps refusals. */
    @Autowired
    private ConversationExceptionHandler conversationExceptionHandler;

    /** JSON mapper. */
    @Autowired
    private ObjectMapper objectMapper;

    /** Rooms stored. */
    @Autowired
    private ChatChannelRepository channels;

    /** Local roster, which makes the pair eligible. */
    @Autowired
    private CourseRosterProjector roster;

    /** Users directory. A support room validates its recipient against it, so it is replaced here. */
    @MockitoBean
    private UserDirectoryPort directoryPort;

    /** Standalone MockMvc. */
    private MockMvc mockMvc;

    /**
     * Wires MockMvc and enrols the student pair.
     */
    @BeforeEach
    void setUp() {
        when(directoryPort.lookup(any(), any())).thenReturn(
                new DirectoryLookup(ANA, "STUDENT", "ACTIVE", "Ana", "Alumno", "Ana Alumno"));
        mockMvc = WireMockMvc.standalone(conversationController)
                .setControllerAdvice(conversationExceptionHandler)
                .build();
        roster.enrollActive(COURSE, ANA);
        roster.enrollActive(COURSE, BRUNO);
    }

    /**
     * A caller that is not the declared actor is refused and nothing is created.
     *
     * @throws Exception on request failure.
     */
    @Test
    void aCallerWhoIsNotTheActorIsRefusedAndNoRoomIsCreated() throws Exception {
        long before = channels.count();

        mockMvc.perform(post(PATH)
                        .header("X-Organization-Id", Organizations.ORG_A.toString()).header(USER_ID, BRUNO.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(student(ANA), student(BRUNO), null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("ACTOR_MISMATCH"));

        assertEquals(before, channels.count());
    }

    /**
     * A third party cannot fetch the room of a student pair by declaring one of them as actor.
     *
     * @throws Exception on request failure.
     */
    @Test
    void aThirdPartyCannotImpersonateAStudentOfAnExistingPair() throws Exception {
        mockMvc.perform(post(PATH)
                        .header("X-Organization-Id", Organizations.ORG_A.toString()).header(USER_ID, ANA.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(student(ANA), student(BRUNO), null)))
                .andExpect(status().isOk());
        long before = channels.count();

        mockMvc.perform(post(PATH)
                        .header("X-Organization-Id", Organizations.ORG_A.toString()).header(USER_ID, EDUARDO.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(student(ANA), student(BRUNO), null)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("ACTOR_MISMATCH"))
                .andExpect(jsonPath("$.member_ids").doesNotExist());

        assertEquals(before, channels.count());
    }

    /**
     * The actor opening its own room still works for a student pair.
     *
     * @throws Exception on request failure.
     */
    @Test
    void theActorCanOpenItsOwnStudentPair() throws Exception {
        mockMvc.perform(post(PATH)
                        .header("X-Organization-Id", Organizations.ORG_A.toString()).header(USER_ID, ANA.toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT").header("X-Principal-Type", "user")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(student(ANA), student(BRUNO), null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member_ids.length()").value(2));
    }

    /**
     * Admins have no chat: opening a support room as itself is refused and nothing is created.
     */
    @Test
    void anAdminCannotOpenASupportRoom() {
        long before = channels.count();

        assertThatThrownBy(() -> mockMvc.perform(post(PATH)
                        .header("X-Organization-Id", Organizations.ORG_A.toString()).header(USER_ID, ADMIN.toString())
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(new PersonBody(ADMIN, ParticipantRole.ADMIN), student(ANA), "soporte"))))
                .hasRootCauseInstanceOf(PermissionDeniedException.class);

        assertEquals(before, channels.count());
    }

    /**
     * Without the identity header the request is malformed.
     *
     * @throws Exception on request failure.
     */
    @Test
    void aMissingIdentityHeaderIsABadRequest() throws Exception {
        mockMvc.perform(post(PATH)
                        .header("X-Organization-Id", Organizations.ORG_A.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(student(ANA), student(BRUNO), null)))
                .andExpect(status().isBadRequest());
    }

    private PersonBody student(final UUID id) {
        return new PersonBody(id, ParticipantRole.STUDENT);
    }

    private String body(final PersonBody actor, final PersonBody peer, final String reason) throws Exception {
        CourseBody course = reason == null
                ? new CourseBody(COURSE, CoursePhase.ACTIVE, List.of(ANA, BRUNO), List.of())
                : null;
        return objectMapper.writeValueAsString(new OpenConversationRequest(actor, peer, course, reason));
    }
}
