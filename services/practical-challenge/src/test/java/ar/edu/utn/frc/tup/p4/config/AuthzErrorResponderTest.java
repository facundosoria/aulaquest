package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.exceptions.PracticalErrorCode;
import ar.edu.utn.frc.tup.p4.exceptions.ProblemResponses;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import static org.assertj.core.api.Assertions.assertThat;

class AuthzErrorResponderTest {

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void returnsTheHostProblemBodyForMissingAndForeignResources() {
        bindRequest("/api/practical-challenge/attempts/attempt-1");
        var responder = new AuthzConfiguration().authzErrorResponder();

        var response = responder.notFound();
        var expected = ProblemResponses.coded(HttpStatus.NOT_FOUND, PracticalErrorCode.ROUTE_NOT_FOUND,
                "route-not-found", "The requested resource does not exist.");

        assertThat(response.getStatusCode()).isEqualTo(expected.getStatusCode());
        assertThat(response.getHeaders().getContentType()).isEqualTo(expected.getHeaders().getContentType());
        assertThat(response.getBody()).usingRecursiveComparison().ignoringFields("timestamp")
                .isEqualTo(expected.getBody());
    }

    private void bindRequest(String path) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI(path);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }
}
