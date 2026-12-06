package com.utn.socialnotifications.common.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.support.Organizations;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.authz.ResourceOrgGuard;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class OrganizationContextTest {

    @Test
    void resolvesOnlyTheOrganizationProvidedByTheTrustedGateway() {
        OrganizationContext context = new OrganizationContext();

        assertThrows(ResourceNotFoundException.class, () -> context.resolve((UUID) null));
        assertThrows(ResourceNotFoundException.class, () -> context.resolve((String) null));
        assertThrows(ResourceNotFoundException.class, () -> context.resolve(" "));
        assertThrows(ResourceNotFoundException.class, () -> context.resolve("not-a-uuid"));
        assertThrows(ResourceNotFoundException.class, context::currentOrganizationId);
        assertEquals(Organizations.ORG_A, context.resolve(Organizations.ORG_A));
        assertEquals(Organizations.ORG_B, context.resolve(Organizations.ORG_B.toString()));
    }

    @Test
    void alwaysAppliesTheResourceOrganizationGuard() {
        ResourceOrgGuard guard = mock(ResourceOrgGuard.class);
        UUID organizationId = UUID.randomUUID();

        new OrganizationContext().require(guard, organizationId);
        verify(guard).require(organizationId);
    }
}
