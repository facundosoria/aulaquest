package ar.edu.utn.frc.tup.p4.services.content;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/** Enforces the catalog permission required for interactive HTML content. */
@Component
public final class InteractiveHtmlPermission {

    /** Logger for Authz evaluation failures that must deny publication. */
    private static final Logger LOGGER = LoggerFactory.getLogger(InteractiveHtmlPermission.class);

    /** Supplies the central evaluator when Authz is configured. */
    private final ObjectProvider<PermissionEvaluator> evaluator;

    /** Supplies Authz mode and trusted request-header names when configured. */
    private final ObjectProvider<AuthzProperties> authzProperties;

    /**
     * @param permissionEvaluator central permission evaluator
     * @param properties Authz mode and trusted request-header names
     */
    public InteractiveHtmlPermission(ObjectProvider<PermissionEvaluator> permissionEvaluator,
                                     ObjectProvider<AuthzProperties> properties) {
        this.evaluator = permissionEvaluator;
        this.authzProperties = properties;
    }

    /** Requires the exact catalog permission, with no role-based fallback. */
    public void require() {
        try {
            PermissionEvaluator permissions = evaluator.getIfAvailable();
            AuthzProperties properties = authzProperties.getIfAvailable();
            if (permissions == null || properties == null
                    || properties.getMode() != AuthzProperties.Mode.ON
                    || properties.getUsersBaseUrl() == null || properties.getUsersBaseUrl().isBlank()) {
                throw new IllegalStateException("Remote Authz is unavailable or not enforcing");
            }
            permissions.require(AuthzIdentity.current(properties.getHeaders()),
                    ContentPermissions.INTERACTIVE_HTML_WRITE, new String[0], true);
        } catch (PermissionDeniedException denied) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Publishing interactive HTML requires " + ContentPermissions.INTERACTIVE_HTML_WRITE, denied);
        } catch (RuntimeException unavailable) {
            LOGGER.warn("Unable to evaluate {} with remote Authz; denying interactive HTML publication",
                    ContentPermissions.INTERACTIVE_HTML_WRITE, unavailable);
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Publishing interactive HTML requires " + ContentPermissions.INTERACTIVE_HTML_WRITE, unavailable);
        }
    }
}
