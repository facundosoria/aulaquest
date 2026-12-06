package com.utn.socialnotifications.chat.message;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.utn.socialnotifications.common.web.Problems;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

class SendRefusalProblemsRequestTest {

    private static final String INSTANCE = "/api/notifications/chat/channels/x/messages";

    @Test
    void aDeclinedRequestIsA403WithItsOwnCode() {
        final ProblemDetail problem = problem(DenialReason.REQUEST_DECLINED);

        assertEquals(HttpStatus.FORBIDDEN.value(), problem.getStatus());
        final Map<String, Object> body = Problems.toMap(problem);
        assertEquals("NOTIFICATIONS_CHAT_REQUEST_DECLINED", body.get("code"));
        assertEquals("REQUEST_DECLINED", body.get("reason"));
    }

    @Test
    void aPendingRequestKeepsItsCode() {
        final ProblemDetail problem = problem(DenialReason.REQUEST_PENDING);

        assertEquals(HttpStatus.FORBIDDEN.value(), problem.getStatus());
        final Map<String, Object> body = Problems.toMap(problem);
        assertEquals("NOTIFICATIONS_CHAT_REQUEST_PENDING", body.get("code"));
        assertEquals("REQUEST_PENDING", body.get("reason"));
    }

    private static ProblemDetail problem(final DenialReason reason) {
        return SendRefusalProblems.denied(new SendDeniedException(reason)).build(INSTANCE, "req-1");
    }
}
