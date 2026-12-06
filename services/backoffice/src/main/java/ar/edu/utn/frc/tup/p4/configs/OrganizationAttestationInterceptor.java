package ar.edu.utn.frc.tup.p4.configs;

import ar.edu.utn.frc.tup.p4.reporting.services.OrganizationAttestationService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Hands the organization the Gateway attested for an authenticated request
 * to the attestation service once the request was authorized. It runs after
 * completion so a 401/403 from the authorization rules never registers an
 * organization, and it reads the raw headers on purpose:
 * {@link OrganizationContext} rejects a malformed UUID with a 404 and
 * attesting must never change the outcome of the request.
 */
@Component
@RequiredArgsConstructor
public class OrganizationAttestationInterceptor implements HandlerInterceptor {

    /** Registers the attested organization when the caller qualifies. */
    private final OrganizationAttestationService attestationService;

    @Override
    public final void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
                                      Exception ex) {
        int status = response.getStatus();
        if (ex != null || status == HttpStatus.UNAUTHORIZED.value() || status == HttpStatus.FORBIDDEN.value()) {
            return;
        }
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)) {
            attestationService.attest(request.getHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE),
                    request.getHeader(OrganizationContext.ORGANIZATION_HEADER));
        }
    }
}
