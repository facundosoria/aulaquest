package ar.edu.utn.frc.tup.p4.configs.security;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.configs.GatewayAuthenticationFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Decides who may read parameters through the shared route. People need
 * {@code backoffice.parameter.read}; services use the
 * {@code backoffice.parameters.read} scope, which the host validates.
 * Used from {@code @PreAuthorize("@parameterReadAuthorization.allowed()")}.
 */
@Component("parameterReadAuthorization")
@RequiredArgsConstructor
public class ParameterReadAuthorization {

    /** Principal type value used by a client credential. */
    private static final String SERVICE_PRINCIPAL_TYPE = "service";

    /** Legacy decision kept while the mode is off or shadow. */
    private static final String[] LEGACY_ROLES = {"ADMIN", "PROFESSOR"};

    /** Authority that marks a service credential. */
    private static final String SERVICE_ROLE = "ROLE_MS";

    /** Scope of the platform for reading parameters. */
    private static final String READ_SCOPE = "backoffice.parameters.read";

    /** Scope kept while callers migrate. */
    private static final String LEGACY_READ_SCOPE = "SCOPE_READ_PARAMS";

    /** Evaluates the permission of the person behind the request. */
    private final PermissionEvaluator permissionEvaluator;

    /** Header names the starter reads the identity from. */
    private final AuthzProperties authzProperties;

    /**
     * Tells whether the current caller may read parameters.
     *
     * @return true when the caller holds the permission that matches its account type
     *         or is a service with the read scope
     */
    public boolean allowed() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (isServicePrincipal(authentication)) {
            return authentication != null
                    && hasAuthority(authentication, SERVICE_ROLE)
                    && (hasAuthority(authentication, READ_SCOPE) || hasAuthority(authentication, LEGACY_READ_SCOPE));
        }
        AuthzIdentity identity = AuthzIdentity.current(authzProperties.getHeaders());
        try {
            permissionEvaluator.require(identity, BackofficePermissions.PARAMETERS_READ, LEGACY_ROLES);
            return true;
        } catch (PermissionDeniedException denied) {
            return false;
        }
    }

    private boolean isServicePrincipal(Authentication authentication) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            String principalType = servletAttributes.getRequest()
                    .getHeader(GatewayAuthenticationFilter.HEADER_PRINCIPAL_TYPE);
            if (SERVICE_PRINCIPAL_TYPE.equalsIgnoreCase(principalType)) {
                return true;
            }
        }
        return authentication != null
                && (hasAuthority(authentication, SERVICE_ROLE)
                || hasAuthority(authentication, READ_SCOPE)
                || hasAuthority(authentication, LEGACY_READ_SCOPE));
    }

    private static boolean hasAuthority(Authentication authentication, String authority) {
        return authentication.getAuthorities().stream()
                .anyMatch(granted -> authority.equals(granted.getAuthority()));
    }
}
