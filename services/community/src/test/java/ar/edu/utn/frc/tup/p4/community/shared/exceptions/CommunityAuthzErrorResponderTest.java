package ar.edu.utn.frc.tup.p4.community.shared.exceptions;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class CommunityAuthzErrorResponderTest {

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    @DisplayName("Authorization starter not-found uses the community problem document")
    void notFoundMatchesCommunityErrorResponse() {
        final MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/community/posts/42");
        request.addHeader("X-Request-Id", "request-123");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        final GlobalExceptionHandler handler = new GlobalExceptionHandler();
        final CommunityAuthzErrorResponder responder = new CommunityAuthzErrorResponder(handler);

        final ResponseEntity<?> starterResponse = responder.notFound();
        final ResponseEntity<Object> communityResponse = handler.handleCommunity(
                CommunityException.notFound("Resource not found"), request);
        final ProblemDetail starterProblem = (ProblemDetail) starterResponse.getBody();
        final ProblemDetail communityProblem = (ProblemDetail) communityResponse.getBody();

        assertThat(starterResponse.getStatusCode()).isEqualTo(communityResponse.getStatusCode());
        assertThat(starterResponse.getHeaders().getContentType()).isEqualTo(communityResponse.getHeaders().getContentType());
        assertThat(starterProblem.getType()).isEqualTo(communityProblem.getType());
        assertThat(starterProblem.getTitle()).isEqualTo(communityProblem.getTitle());
        assertThat(starterProblem.getStatus()).isEqualTo(communityProblem.getStatus());
        assertThat(starterProblem.getDetail()).isEqualTo(communityProblem.getDetail());
        assertThat(starterProblem.getInstance()).isEqualTo(communityProblem.getInstance());
        // Both bodies are built a few nanoseconds apart: the timestamp is compared by presence only.
        assertThat(starterProblem.getProperties()).containsOnlyKeys(communityProblem.getProperties().keySet());
        assertThat(starterProblem.getProperties()).containsKey("timestamp");
        assertThat(starterProblem.getProperties())
                .usingRecursiveComparison()
                .ignoringFields("timestamp")
                .isEqualTo(communityProblem.getProperties());
    }
}
