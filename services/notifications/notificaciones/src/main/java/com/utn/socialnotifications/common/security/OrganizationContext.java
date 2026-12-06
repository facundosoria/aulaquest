package com.utn.socialnotifications.common.security;

import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.authz.ResourceOrgGuard;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Resolves the organization from the trusted gateway header. */
@Component
public class OrganizationContext {

    /**
     * Resolves the organization from the trusted request header. A request without a valid header
     * is answered with the hidden-resource 404.
     *
     * @return organization id.
     */
    public UUID currentOrganizationId() {
        String header = currentHeader();
        if (header == null || header.isBlank()) {
            return resolve((UUID) null);
        }
        try {
            return resolve(UUID.fromString(header));
        } catch (IllegalArgumentException exception) {
            throw new ResourceNotFoundException();
        }
    }

    /**
     * Requires the organization the gateway validated for the request.
     *
     * @param organizationId trusted gateway header, or null when absent.
     * @return organization identifier.
     */
    public UUID resolve(final UUID organizationId) {
        if (organizationId != null) {
            return organizationId;
        }
        throw new ResourceNotFoundException();
    }

    /**
     * Resolves an organization header value; malformed values use the same hidden-resource 404.
     *
     * @param organizationHeader trusted gateway header value, or null when absent.
     * @return organization identifier.
     */
    public UUID resolve(final String organizationHeader) {
        if (organizationHeader == null || organizationHeader.isBlank()) {
            return resolve((UUID) null);
        }
        try {
            return resolve(UUID.fromString(organizationHeader));
        } catch (IllegalArgumentException exception) {
            throw new ResourceNotFoundException();
        }
    }

    /**
     * Applies the starter's generic row guard.
     *
     * @param guard starter resource guard.
     * @param resourceOrganizationId organization read from a persisted row.
     */
    public void require(final ResourceOrgGuard guard, final UUID resourceOrganizationId) {
        guard.require(resourceOrganizationId);
    }

    private static String currentHeader() {
        var attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servlet)) {
            return null;
        }
        return servlet.getRequest().getHeader(IdentityHeaders.ORGANIZATION_ID);
    }
}
