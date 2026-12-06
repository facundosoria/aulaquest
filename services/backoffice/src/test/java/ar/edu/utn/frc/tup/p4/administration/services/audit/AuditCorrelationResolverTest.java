package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Tests correlation using the trusted Gateway MDC only. */
@Tag("unit")
@DisplayName("Audit correlation resolution")
class AuditCorrelationResolverTest {

    /** Valid trace identifier. */
    private static final String TRACE_ID = "0123456789abcdef0123456789abcdef";

    /** Valid W3C trace context. */
    private static final String TRACEPARENT = "00-" + TRACE_ID + "-0123456789abcdef-01";

    /** Component under test. */
    private final AuditCorrelationResolver resolver = new AuditCorrelationResolver();

    /** Clears the thread's logging context. */
    @AfterEach
    void clearContext() {
        MDC.clear();
    }

    /** Verifies current requestAndTrace returnsRequestId. */
    @Test
    @DisplayName("The Gateway request identifier takes precedence over trace context")
    void current_requestAndTrace_returnsRequestId() {
        // GIVEN
        MDC.put(GatewayAuthenticationFilter.MDC_REQUEST_ID, "req-9");
        MDC.put(GatewayAuthenticationFilter.MDC_TRACEPARENT, TRACEPARENT);
        // WHEN
        String actual = resolver.current();
        // THEN
        assertEquals("req-9", actual);
    }

    /** Verifies current onlyTrace returnsTraceId. */
    @Test
    @DisplayName("A trace context supplies only its trace identifier")
    void current_onlyTrace_returnsTraceId() {
        // GIVEN
        MDC.put(GatewayAuthenticationFilter.MDC_TRACEPARENT, TRACEPARENT);
        // WHEN
        String actual = resolver.current();
        // THEN
        assertEquals(TRACE_ID, actual);
    }

    /** Verifies current invalidRequestId returnsTraceId.
     * @param requestId scenario input
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "req\n9", "bad/id",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"})
    @DisplayName("An invalid request identifier falls back to trace context")
    void current_invalidRequestId_returnsTraceId(String requestId) {
        // GIVEN
        if (requestId != null) {
            MDC.put(GatewayAuthenticationFilter.MDC_REQUEST_ID, requestId);
        }
        MDC.put(GatewayAuthenticationFilter.MDC_TRACEPARENT, TRACEPARENT);
        // WHEN
        String actual = resolver.current();
        // THEN
        assertEquals(TRACE_ID, actual);
    }

    /** Verifies current missingOrMalformed returnsNull.
     * @param traceparent scenario input
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "bad", "00-0123456789abcdef0123456789abcdef-",
            "00-00000000000000000000000000000000-0123456789abcdef-01",
            "00-0123456789abcdef0123456789abcdef-0000000000000000-01",
            "ff-0123456789abcdef0123456789abcdef-0123456789abcdef-01",
            "00-0123456789ABCDEF0123456789abcdef-0123456789abcdef-01",
            "00-0123456789abcdef0123456789abcdef-0123456789abcdef-01-extra"})
    @DisplayName("Missing or malformed context produces no correlation")
    void current_missingOrMalformed_returnsNull(String traceparent) {
        // GIVEN
        if (traceparent != null) {
            MDC.put(GatewayAuthenticationFilter.MDC_TRACEPARENT, traceparent);
        }
        // WHEN
        String actual = resolver.current();
        // THEN
        assertNull(actual);
    }
}
