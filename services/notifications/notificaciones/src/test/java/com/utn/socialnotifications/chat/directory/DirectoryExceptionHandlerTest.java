package com.utn.socialnotifications.chat.directory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

class DirectoryExceptionHandlerTest {

    private final DirectoryExceptionHandler handler = new DirectoryExceptionHandler();

    @Test
    @DisplayName("UserNotFoundException maps to 404 NOT_FOUND with user not found code")
    void userNotFoundMapsTo404() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        ResponseEntity<ProblemDetail> response = handler.missing(request);

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals(NotificationsErrorCode.NOTIFICATIONS_CHAT_USER_NOT_FOUND.name(),
                body.getProperties().get("code"));
        assertEquals("NOT_FOUND", body.getProperties().get("reason"));
    }

    @Test
    @DisplayName("UserDirectoryException with 403 maps to 403 FORBIDDEN")
    void userDirectory403MapsToForbidden() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        UserDirectoryException exception = new UserDirectoryException(403, "FORBIDDEN_SCOPE");

        ResponseEntity<ProblemDetail> response = handler.upstream(exception, request);

        assertEquals(HttpStatus.FORBIDDEN, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals(NotificationsErrorCode.FORBIDDEN.name(), body.getProperties().get("code"));
        assertEquals("The Users service refused the lookup.", body.getDetail());
    }

    @Test
    @DisplayName("UserDirectoryException with 429 maps to 429 TOO_MANY_REQUESTS")
    void userDirectory429MapsToRateLimited() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        UserDirectoryException exception = new UserDirectoryException(429, "RATE_LIMIT_EXCEEDED");

        ResponseEntity<ProblemDetail> response = handler.upstream(exception, request);

        assertEquals(HttpStatus.TOO_MANY_REQUESTS, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals(NotificationsErrorCode.NOTIFICATIONS_DIRECTORY_RATE_LIMITED.name(),
                body.getProperties().get("code"));
        assertEquals("The Users service is rate-limiting lookups.", body.getDetail());
    }

    @Test
    @DisplayName("UserDirectoryException with 400 maps to 400 BAD_REQUEST")
    void userDirectory400MapsToBadRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        UserDirectoryException exception = new UserDirectoryException(400, "INVALID_QUERY");

        ResponseEntity<ProblemDetail> response = handler.upstream(exception, request);

        assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals(NotificationsErrorCode.BAD_REQUEST.name(), body.getProperties().get("code"));
        assertEquals("The Users service rejected the lookup.", body.getDetail());
    }

    @Test
    @DisplayName("UserDirectoryException with 500/503 maps to 500/503 UNAVAILABLE")
    void userDirectory503MapsToUnavailable() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        UserDirectoryException exception = new UserDirectoryException(503, "SERVICE_UNAVAILABLE");

        ResponseEntity<ProblemDetail> response = handler.upstream(exception, request);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        ProblemDetail body = response.getBody();
        assertNotNull(body);
        assertEquals(NotificationsErrorCode.NOTIFICATIONS_DIRECTORY_UNAVAILABLE.name(),
                body.getProperties().get("code"));
        assertEquals("The Users service is not available.", body.getDetail());
    }
}
