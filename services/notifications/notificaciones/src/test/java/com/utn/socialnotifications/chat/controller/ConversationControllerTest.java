package com.utn.socialnotifications.chat.controller;

import static org.hamcrest.Matchers.hasItem;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.conversation.ConversationOffer;
import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.CourseSnapshot;
import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.dto.CourseBody;
import com.utn.socialnotifications.chat.dto.DirectoryRequest;
import com.utn.socialnotifications.chat.dto.OpenConversationRequest;
import com.utn.socialnotifications.chat.dto.PersonBody;
import com.utn.socialnotifications.chat.eligibility.EligibilityService;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.support.WireMockMvc;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Unit and web-slice tests for {@link ConversationController}, validating
 * Bean Validation [SEC-04] and caller identity against the actor [SEC-03].
 */
@SuppressWarnings("PMD.CommentSize")
class ConversationControllerTest {

    private static final String DIRECTORY_PATH = "/api/notifications/chat/directory";

    private final ConversationService conversationService = mock(ConversationService.class);
    private final EligibilityService eligibilityService = mock(EligibilityService.class);
    private final MockMvc mvc = WireMockMvc.standalone(new ConversationController(conversationService, eligibilityService))
            .addPlaceholderValue("app.chat.api-path", "/api/notifications/chat")
            .setControllerAdvice(new ConversationExceptionHandler(), new GlobalExceptionHandler())
            .build();

    private final UUID actorId = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private final UUID attackerId = UUID.fromString("99999999-9999-9999-9999-999999999999");
    private final UUID peerId = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private final UUID courseId = UUID.randomUUID();
    private final UUID orgId = UUID.randomUUID();
    private final UUID roomId = UUID.randomUUID();

    @Test
    @DisplayName("POST /conversations with valid payload returns 200 OK")
    void openWithValidPayloadReturns200() throws Exception {
        ConversationResponse response = new ConversationResponse(
                roomId, RoomKind.STUDENT_PAIR, courseId, RoomAccess.OPEN, true, null, List.of(actorId, peerId));
        when(eligibilityService.requireShared(actorId, peerId))
                .thenReturn(new CourseSnapshot(courseId, CoursePhase.ACTIVE, Set.of(), Set.of()));
        when(conversationService.open(any(), any(), any(), eq(orgId))).thenReturn(response);

        mvc.perform(post("/api/notifications/chat/conversations")
                        .header(IdentityHeaders.USER_ID, actorId.toString())
                        .header(IdentityHeaders.ORGANIZATION_ID, orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "STUDENT" },
                                  "peer": { "id": "%s", "role": "STUDENT" }
                                }
                                """.formatted(actorId, peerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(roomId.toString()));

        verify(conversationService).open(any(), any(), any(), eq(orgId));
    }

    @Test
    @DisplayName("POST /conversations without actor returns 400 VALIDATION_ERROR")
    void openWithoutActorReturns400() throws Exception {
        mvc.perform(post("/api/notifications/chat/conversations")
                        .header(IdentityHeaders.USER_ID, actorId.toString())
                        .header(IdentityHeaders.ORGANIZATION_ID, orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "peer": { "id": "%s", "role": "STUDENT" }
                                }
                                """.formatted(peerId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'actor')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(conversationService);
    }

    @Test
    @DisplayName("POST /conversations with nested actor missing id returns 400 VALIDATION_ERROR")
    void openWithActorMissingIdReturns400() throws Exception {
        mvc.perform(post("/api/notifications/chat/conversations")
                        .header(IdentityHeaders.USER_ID, actorId.toString())
                        .header(IdentityHeaders.ORGANIZATION_ID, orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "role": "STUDENT" },
                                  "peer": { "id": "%s", "role": "STUDENT" }
                                }
                                """.formatted(peerId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'actor.id')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(conversationService);
    }

    @Test
    @DisplayName("POST /conversations without peer returns 400 VALIDATION_ERROR")
    void openWithoutPeerReturns400() throws Exception {
        mvc.perform(post("/api/notifications/chat/conversations")
                        .header(IdentityHeaders.USER_ID, actorId.toString())
                        .header(IdentityHeaders.ORGANIZATION_ID, orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "STUDENT" }
                                }
                                """.formatted(actorId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'peer')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(conversationService);
    }

    @Test
    @DisplayName("POST /conversations with reason exceeding 255 chars returns 400 VALIDATION_ERROR")
    void openWithReasonExceeding255CharsReturns400() throws Exception {
        String longReason = "A".repeat(256);
        mvc.perform(post("/api/notifications/chat/conversations")
                        .header(IdentityHeaders.USER_ID, actorId.toString())
                        .header(IdentityHeaders.ORGANIZATION_ID, orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "ADMIN" },
                                  "peer": { "id": "%s", "role": "STUDENT" },
                                  "reason": "%s"
                                }
                                """.formatted(actorId, peerId, longReason)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'reason')].code").value(hasItem("VALIDATION_TOO_LONG")));

        verifyNoInteractions(conversationService);
    }

    @Test
    @DisplayName("conversations: caller differs from actor (IDOR attempt) returns 403 Forbidden")
    void openWhenCallerDiffersFromActorReturnsForbidden() throws Exception {
        mvc.perform(post("/api/notifications/chat/conversations")
                        .header(IdentityHeaders.USER_ID, attackerId.toString())
                        .header(IdentityHeaders.ORGANIZATION_ID, orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "STUDENT" },
                                  "peer": { "id": "%s", "role": "STUDENT" }
                                }
                                """.formatted(actorId, peerId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("ACTOR_MISMATCH"));

        verifyNoInteractions(conversationService, eligibilityService);
    }

    @Test
    @DisplayName("conversations: missing organization header returns 404 Not Found")
    void openWhenOrganizationHeaderIsMissingReturnsNotFound() throws Exception {
        mvc.perform(post("/api/notifications/chat/conversations")
                        .header(IdentityHeaders.USER_ID, actorId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "STUDENT" },
                                  "peer": { "id": "%s", "role": "STUDENT" }
                                }
                                """.formatted(actorId, peerId)))
                .andExpect(status().isNotFound());

        verifyNoInteractions(conversationService, eligibilityService);
    }

    @Test
    @DisplayName("conversations: missing identity header returns 400 Bad Request")
    void openWhenIdentityHeaderIsMissingReturnsBadRequest() throws Exception {
        mvc.perform(post("/api/notifications/chat/conversations")
                        .header(IdentityHeaders.ORGANIZATION_ID, orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "STUDENT" },
                                  "peer": { "id": "%s", "role": "STUDENT" }
                                }
                                """.formatted(actorId, peerId)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(conversationService, eligibilityService);
    }

    @Test
    @DisplayName("conversations: malformed identity header returns 400 Bad Request")
    void openWhenIdentityHeaderIsMalformedReturnsBadRequest() throws Exception {
        mvc.perform(post("/api/notifications/chat/conversations")
                        .header(IdentityHeaders.USER_ID, "not-a-valid-uuid")
                        .header(IdentityHeaders.ORGANIZATION_ID, orgId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "STUDENT" },
                                  "peer": { "id": "%s", "role": "STUDENT" }
                                }
                                """.formatted(actorId, peerId)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(conversationService, eligibilityService);
    }

    @Test
    @DisplayName("POST /directory with valid payload and matching caller returns 200 OK")
    void directoryWhenCallerMatchesActorReturnsOk() throws Exception {
        final ConversationOffer offer = new ConversationOffer(RoomKind.STUDENT_PAIR, null, peerId, RoomAccess.OPEN);
        when(conversationService.directory(any(), any(), any())).thenReturn(List.of(offer));
        when(eligibilityService.filterClassmates(any(), any(), any())).thenReturn(List.of(offer));

        mvc.perform(post(DIRECTORY_PATH)
                        .header(IdentityHeaders.USER_ID, actorId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "STUDENT" },
                                  "people": [ { "id": "%s", "role": "STUDENT" } ],
                                  "courses": []
                                }
                                """.formatted(actorId, peerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].kind").value("STUDENT_PAIR"))
                .andExpect(jsonPath("$[0].peer_id").value(peerId.toString()))
                .andExpect(jsonPath("$[0].access").value("OPEN"));

        verify(conversationService).directory(any(), any(), any());
        verify(eligibilityService).filterClassmates(any(), any(), any());
    }

    @Test
    @DisplayName("directory: caller differs from actor (IDOR attempt) returns 403 Forbidden")
    void directoryWhenCallerDiffersFromActorReturnsForbidden() throws Exception {
        mvc.perform(post(DIRECTORY_PATH)
                        .header(IdentityHeaders.USER_ID, attackerId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "STUDENT" },
                                  "people": [],
                                  "courses": []
                                }
                                """.formatted(actorId)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.reason").value("ACTOR_MISMATCH"));

        verifyNoInteractions(conversationService, eligibilityService);
    }

    @Test
    @DisplayName("directory: missing identity header returns 400 Bad Request")
    void directoryWhenIdentityHeaderIsMissingReturnsBadRequest() throws Exception {
        mvc.perform(post(DIRECTORY_PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "STUDENT" },
                                  "people": [],
                                  "courses": []
                                }
                                """.formatted(actorId)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(conversationService, eligibilityService);
    }

    @Test
    @DisplayName("directory: malformed identity header returns 400 Bad Request")
    void directoryWhenIdentityHeaderIsMalformedReturnsBadRequest() throws Exception {
        mvc.perform(post(DIRECTORY_PATH)
                        .header(IdentityHeaders.USER_ID, "not-a-valid-uuid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "STUDENT" },
                                  "people": [],
                                  "courses": []
                                }
                                """.formatted(actorId)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(conversationService, eligibilityService);
    }

    @Test
    @DisplayName("POST /directory without actor returns 400 VALIDATION_ERROR")
    void directoryWithoutActorReturns400() throws Exception {
        mvc.perform(post(DIRECTORY_PATH)
                        .header(IdentityHeaders.USER_ID, actorId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "people": [],
                                  "courses": []
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'actor')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(conversationService);
    }

    @Test
    @DisplayName("POST /directory with invalid person in people list returns 400 VALIDATION_ERROR")
    void directoryWithInvalidPersonInPeopleReturns400() throws Exception {
        mvc.perform(post(DIRECTORY_PATH)
                        .header(IdentityHeaders.USER_ID, actorId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "STUDENT" },
                                  "people": [ { "id": "%s" } ]
                                }
                                """.formatted(actorId, peerId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'people[0].role')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(conversationService);
    }

    @Test
    @DisplayName("POST /directory with omitted people and courses returns 200 OK")
    void directoryWithOmittedOptionalListsReturns200() throws Exception {
        when(conversationService.directory(any(), any(), any())).thenReturn(List.of());
        when(eligibilityService.filterClassmates(any(), any(), any())).thenReturn(List.of());

        mvc.perform(post(DIRECTORY_PATH)
                        .header(IdentityHeaders.USER_ID, actorId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "actor": { "id": "%s", "role": "STUDENT" }
                                }
                                """.formatted(actorId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        verify(conversationService).directory(any(), any(), any());
    }
}
