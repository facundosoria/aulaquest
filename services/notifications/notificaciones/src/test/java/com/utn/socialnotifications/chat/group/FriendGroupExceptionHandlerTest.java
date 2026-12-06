package com.utn.socialnotifications.chat.group;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class FriendGroupExceptionHandlerTest {

    private final FriendGroupExceptionHandler handler = new FriendGroupExceptionHandler();

    @Test
    @DisplayName("GroupInvitationNotFoundException maps to 404 NOT_FOUND problem")
    void notFoundMapsTo404() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        GroupInvitationNotFoundException exception = new GroupInvitationNotFoundException();

        ResponseEntity<ProblemDetail> response = handler.refused(exception, request);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals(NotificationsErrorCode.NOTIFICATIONS_CHAT_INVITATION_NOT_FOUND.name(),
                body.getProperties().get("code"));
        assertEquals("No such group invitation.", body.getDetail());
    }

    @Test
    @DisplayName("GroupInvitationDecidedException maps to 409 CONFLICT problem")
    void alreadyDecidedMapsTo409() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        GroupInvitationDecidedException exception = new GroupInvitationDecidedException();

        ResponseEntity<ProblemDetail> response = handler.refused(exception, request);

        assertEquals(HttpStatus.CONFLICT, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals(NotificationsErrorCode.NOTIFICATIONS_CHAT_INVITATION_ALREADY_DECIDED.name(),
                body.getProperties().get("code"));
        assertEquals("The group invitation was already answered.", body.getDetail());
    }
}
