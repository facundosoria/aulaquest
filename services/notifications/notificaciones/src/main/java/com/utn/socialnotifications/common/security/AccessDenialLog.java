package com.utn.socialnotifications.common.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * One line per real denial. A closed SSE client is debug, without the container stack.
 */
final class AccessDenialLog {

    private static final Logger LOGGER = LoggerFactory.getLogger(AccessDenialLog.class);

    private AccessDenialLog() {
    }

    /**
     * Logs a denial once. Does not write the response.
     *
     * @param request current request.
     * @param response current response.
     * @param status HTTP status that will be returned when the response is still open.
     */
    static void denied(final HttpServletRequest request, final HttpServletResponse response, final int status) {
        String principal = principalType();
        if (response.isCommitted()) {
            LOGGER.debug("Closed client {} {} dispatcher={} principal={}",
                    request.getMethod(), request.getRequestURI(), request.getDispatcherType(), principal);
            return;
        }
        LOGGER.warn("Denied {} {} status={} dispatcher={} principal={} requestId={} traceId={}",
                request.getMethod(), request.getRequestURI(), status, request.getDispatcherType(), principal,
                MDC.get("requestId"), MDC.get("traceId"));
    }

    private static String principalType() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication.getPrincipal() == null) {
            return "anonymous";
        }
        if (authentication.getPrincipal() instanceof GatewayPrincipal principal) {
            return principal.type();
        }
        return authentication.getClass().getSimpleName();
    }
}
