package com.utn.socialnotifications.chat.group;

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

import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.conversation.RoomKind;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import com.utn.socialnotifications.common.web.GlobalExceptionHandler;
import com.utn.socialnotifications.support.WireMockMvc;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

class FriendGroupControllerTest {

    private final FriendGroupService service = mock(FriendGroupService.class);
    private final MockMvc mvc = WireMockMvc.standalone(new FriendGroupController(service))
            .addPlaceholderValue("app.chat.api-path", "/api/notifications/chat")
            .setControllerAdvice(new FriendGroupExceptionHandler(), new GlobalExceptionHandler())
            .build();

    private final UUID userId = UUID.randomUUID();
    private final UUID channelId = UUID.randomUUID();
    private final UUID invitedUserId = UUID.randomUUID();

    @Test
    @DisplayName("POST /groups with valid payload returns 201 Created")
    void createWithValidPayloadReturns201() throws Exception {
        ConversationResponse response = new ConversationResponse(
                channelId, RoomKind.FRIEND_GROUP, null, RoomAccess.OPEN, true, null, List.of(userId, invitedUserId));
        when(service.create(eq(userId), any(CreateFriendGroupRequest.class))).thenReturn(response);

        mvc.perform(post("/api/notifications/chat/groups")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Study Group",
                                  "member_ids": ["%s"]
                                }
                                """.formatted(invitedUserId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(channelId.toString()));

        verify(service).create(eq(userId), any(CreateFriendGroupRequest.class));
    }

    @Test
    @DisplayName("POST /groups without member_ids returns 400 VALIDATION_ERROR")
    void createWithoutMemberIdsReturns400() throws Exception {
        mvc.perform(post("/api/notifications/chat/groups")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Study Group"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'member_ids')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("POST /groups with empty member_ids returns 400 VALIDATION_ERROR")
    void createWithEmptyMemberIdsReturns400() throws Exception {
        mvc.perform(post("/api/notifications/chat/groups")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Study Group",
                                  "member_ids": []
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'member_ids')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("POST /groups with title exceeding 120 chars returns 400 VALIDATION_ERROR")
    void createWithTooLongTitleReturns400() throws Exception {
        String longTitle = "A".repeat(121);
        mvc.perform(post("/api/notifications/chat/groups")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "%s",
                                  "member_ids": ["%s"]
                                }
                                """.formatted(longTitle, invitedUserId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'title')].code").value(hasItem("VALIDATION_TOO_LONG")));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("POST /groups/{channelId}/members with valid payload returns 200 OK")
    void addMembersWithValidPayloadReturns200() throws Exception {
        ConversationResponse response = new ConversationResponse(
                channelId, RoomKind.FRIEND_GROUP, null, RoomAccess.OPEN, true, null, List.of(userId, invitedUserId));
        when(service.addMembers(eq(userId), eq(channelId), any(AddFriendGroupMembersRequest.class))).thenReturn(response);

        mvc.perform(post("/api/notifications/chat/groups/{channelId}/members", channelId)
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "member_ids": ["%s"]
                                }
                                """.formatted(invitedUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(channelId.toString()));

        verify(service).addMembers(eq(userId), eq(channelId), any(AddFriendGroupMembersRequest.class));
    }

    @Test
    @DisplayName("POST /groups/{channelId}/members with empty member_ids returns 400 VALIDATION_ERROR")
    void addMembersWithEmptyMemberIdsReturns400() throws Exception {
        mvc.perform(post("/api/notifications/chat/groups/{channelId}/members", channelId)
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "member_ids": []
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'member_ids')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("POST /groups with more than 50 member_ids returns 400 VALIDATION_ERROR")
    void createWithTooManyMembersReturns400() throws Exception {
        List<String> ids = java.util.stream.IntStream.range(0, 51)
                .mapToObj(i -> "\"" + UUID.randomUUID() + "\"")
                .toList();
        String json = """
                {
                  "title": "Study Group",
                  "member_ids": [%s]
                }
                """.formatted(String.join(",", ids));

        mvc.perform(post("/api/notifications/chat/groups")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'member_ids')].code").value(hasItem("VALIDATION_TOO_LONG")));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("POST /groups with null element in member_ids returns 400 VALIDATION_ERROR")
    void createWithNullElementInMemberIdsReturns400() throws Exception {
        mvc.perform(post("/api/notifications/chat/groups")
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "title": "Study Group",
                                  "member_ids": [null]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.code == 'VALIDATION_REQUIRED')]").exists());

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("POST /groups/{channelId}/members without member_ids returns 400 VALIDATION_ERROR")
    void addMembersWithoutMemberIdsReturns400() throws Exception {
        mvc.perform(post("/api/notifications/chat/groups/{channelId}/members", channelId)
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'member_ids')].code").value(hasItem("VALIDATION_REQUIRED")));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("POST /groups/{channelId}/members with more than 50 member_ids returns 400 VALIDATION_ERROR")
    void addMembersWithTooManyMembersReturns400() throws Exception {
        List<String> ids = java.util.stream.IntStream.range(0, 51)
                .mapToObj(i -> "\"" + UUID.randomUUID() + "\"")
                .toList();
        String json = """
                {
                  "member_ids": [%s]
                }
                """.formatted(String.join(",", ids));

        mvc.perform(post("/api/notifications/chat/groups/{channelId}/members", channelId)
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.field == 'member_ids')].code").value(hasItem("VALIDATION_TOO_LONG")));

        verifyNoInteractions(service);
    }

    @Test
    @DisplayName("POST /groups/{channelId}/members with null element in member_ids returns 400 VALIDATION_ERROR")
    void addMembersWithNullElementInMemberIdsReturns400() throws Exception {
        mvc.perform(post("/api/notifications/chat/groups/{channelId}/members", channelId)
                        .header(IdentityHeaders.USER_ID, userId.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "member_ids": [null]
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[?(@.code == 'VALIDATION_REQUIRED')]").exists());

        verifyNoInteractions(service);
    }
}
