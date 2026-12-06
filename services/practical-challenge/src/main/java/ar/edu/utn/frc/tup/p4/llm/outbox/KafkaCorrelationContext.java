package ar.edu.utn.frc.tup.p4.llm.outbox;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.UUID;
import java.util.regex.Pattern;

/** Captures mandatory correlation headers when an outbox row is created. */
@Component
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class KafkaCorrelationContext {

    /** Bytes in a W3C trace identifier. */
    private static final int TRACE_ID_BYTES = 16;
    /** Bytes in a W3C span identifier. */
    private static final int SPAN_ID_BYTES = 8;
    /** Accepted W3C traceparent syntax with non-zero trace-id and span-id. */
    private static final Pattern TRACEPARENT = Pattern.compile(
            "00-(?!0{32})[0-9a-f]{32}-(?!0{16})[0-9a-f]{16}-[0-9a-f]{2}");
    /** Accepted platform request identifier syntax. */
    private static final Pattern REQUEST_ID = Pattern.compile("[A-Za-z0-9._-]{1,200}");
    /** Cryptographically strong trace identifier source. */
    private final SecureRandom random = new SecureRandom();

    /**
     * Resolves incoming correlation or creates valid values for non-HTTP flows.
     * @return immutable correlation values
     */
    public Correlation current() {
        HttpServletRequest request = currentRequest();
        String incomingTrace = request == null ? null : request.getHeader("traceparent");
        String incomingRequestId = request == null ? null : request.getHeader(IdentityHeaders.REQUEST_ID);
        String trace = valid(TRACEPARENT, incomingTrace) ? incomingTrace : newTraceparent();
        String requestId = valid(REQUEST_ID, incomingRequestId) ? incomingRequestId : UUID.randomUUID().toString();
        return new Correlation(trace, requestId);
    }

    private HttpServletRequest currentRequest() {
        var attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet ? servlet.getRequest() : null;
    }

    private boolean valid(Pattern pattern, String value) {
        return value != null && pattern.matcher(value).matches();
    }

    private String newTraceparent() {
        byte[] traceId = new byte[TRACE_ID_BYTES];
        byte[] spanId = new byte[SPAN_ID_BYTES];
        random.nextBytes(traceId);
        random.nextBytes(spanId);
        traceId[0] |= 1;
        spanId[0] |= 1;
        return "00-" + HexFormat.of().formatHex(traceId) + '-' + HexFormat.of().formatHex(spanId) + "-01";
    }

    /**
     * Correlation values stored with the outbox row.
     * @param traceparent W3C trace context
     * @param requestId platform request id
     */
    public record Correlation(String traceparent, String requestId) {
    }
}
