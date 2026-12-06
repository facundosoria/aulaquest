package ar.edu.utn.frc.tup.p4.web;

import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.regex.Pattern;

/**
 * Publishes the gateway {@code X-Request-Id} in the MDC for the whole request.
 * Micrometer already correlates the W3C {@code traceparent} trace id and span
 * id, but it does not know this platform header, so this filter owns it: it
 * reads the header, puts it in the MDC before the request continues and always
 * removes it afterwards. An absent or malformed header leaves the MDC untouched
 * and never fails the request.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@SuppressWarnings("PMD.AtLeastOneConstructor")
public class RequestIdMdcFilter extends OncePerRequestFilter {

    /**
     * Name of the MDC key that carries the gateway request id.
     */
    public static final String MDC_KEY = "requestId";

    /**
     * Pattern of accepted ids, aligned with the gateway.
     */
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._:-]{1,128}");

    /**
     * {@inheritDoc}
     */
    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request, @NonNull HttpServletResponse response,
            @NonNull FilterChain chain) throws ServletException, IOException {
        String requestId = request.getHeader(IdentityHeaders.REQUEST_ID);
        if (requestId != null && VALID_ID.matcher(requestId).matches()) {
            MDC.put(MDC_KEY, requestId);
        }
        try {
            chain.doFilter(request, response);
        } finally {
            MDC.remove(MDC_KEY);
        }
    }
}
