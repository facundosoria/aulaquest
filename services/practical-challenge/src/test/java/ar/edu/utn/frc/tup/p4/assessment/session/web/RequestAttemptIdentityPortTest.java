package ar.edu.utn.frc.tup.p4.assessment.session.web;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class RequestAttemptIdentityPortTest {

    private static final String TEST_ATTEMPT_ATTRIBUTE = "test.assessment.attempt-id";

    @Test
    void test_adapter_reads_the_attempt_from_a_test_only_request_attribute() {
        RequestAttemptIdentityPort port = new TestRequestAttemptIdentityAdapter();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setAttribute(TEST_ATTEMPT_ATTRIBUTE, "attempt-23");

        assertThat(port.attemptId(request)).contains("attempt-23");
    }

    @Test
    void test_adapter_returns_empty_when_no_test_identity_is_present() {
        RequestAttemptIdentityPort port = new TestRequestAttemptIdentityAdapter();

        assertThat(port.attemptId(new MockHttpServletRequest())).isEmpty();
    }

    @Test
    void gateway_adapter_requires_assessment_type_and_attempt_header() {
        GatewayRequestAttemptIdentityAdapter adapter = new GatewayRequestAttemptIdentityAdapter();
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.PRINCIPAL_TYPE, "assessment");
        request.addHeader(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.ATTEMPT_ID, "attempt-24");

        assertThat(adapter.attemptId(request)).contains("attempt-24");
        request.removeHeader(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.ATTEMPT_ID);
        assertThat(adapter.attemptId(request)).isEmpty();
        request.addHeader(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.ATTEMPT_ID, "attempt-24");
        request.removeHeader(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.PRINCIPAL_TYPE);
        request.addHeader(ar.edu.utn.frc.tup.p4.config.IdentityHeaders.PRINCIPAL_TYPE, "user");
        assertThat(adapter.attemptId(request)).isEmpty();
    }

    /** Test-only implementation: the attribute name is not a production header contract. */
    private static final class TestRequestAttemptIdentityAdapter implements RequestAttemptIdentityPort {

        @Override
        public Optional<String> attemptId(HttpServletRequest request) {
            Object attemptId = request.getAttribute(TEST_ATTEMPT_ATTRIBUTE);
            return attemptId instanceof String value && !value.isBlank() ? Optional.of(value) : Optional.empty();
        }
    }
}
