package ar.edu.utn.frc.tup.p4.administration.services.audit;

import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Resolves correlation from the trusted Gateway logging context only. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor") // stateless: the default constructor is enough
public class AuditCorrelationResolver {

    /** Gateway contract v3 request identifier shape. */
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9._-]{1,64}");

    /** Complete W3C trace context with a non-reserved version. */
    private static final Pattern TRACEPARENT =
            Pattern.compile("^(?!ff)[0-9a-f]{2}-([0-9a-f]{32})-([0-9a-f]{16})-[0-9a-f]{2}$");

    /** W3C reserves the all-zero trace identifier. */
    private static final String ZERO_TRACE = "00000000000000000000000000000000";

    /** W3C reserves the all-zero parent identifier. */
    private static final String ZERO_PARENT = "0000000000000000";

    /** Capture group containing the parent identifier. */
    private static final int PARENT_GROUP = 2;

    /** Returns requestId, then the trace identifier, never malformed context.
     * @return correlation identifier, or null when none is valid
     */
    public String current() {
        String requestId = MDC.get(GatewayAuthenticationFilter.MDC_REQUEST_ID);
        if (requestId != null && REQUEST_ID.matcher(requestId).matches()) {
            return requestId;
        }
        String traceparent = MDC.get(GatewayAuthenticationFilter.MDC_TRACEPARENT);
        if (traceparent == null) {
            return null;
        }
        Matcher matcher = TRACEPARENT.matcher(traceparent);
        if (!matcher.matches() || ZERO_TRACE.equals(matcher.group(1)) || ZERO_PARENT.equals(matcher.group(PARENT_GROUP))) {
            return null;
        }
        return matcher.group(1);
    }
}
