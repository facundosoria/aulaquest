package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Test organization lookup for REST client contract tests. */
final class SandboxOrganizationResolverTestSupport {

    static final UUID ORGANIZATION_ID = UUID.fromString("e1111111-1111-4111-8111-111111111111");

    private SandboxOrganizationResolverTestSupport() { }

    static SandboxOrganizationResolver resolved() {
        SandboxOrganizationResolver resolver = mock(SandboxOrganizationResolver.class);
        when(resolver.requireOrganization(anyString())).thenReturn(ORGANIZATION_ID);
        when(resolver.requireExecutionOrganization(anyString())).thenReturn(ORGANIZATION_ID);
        return resolver;
    }

    static ServiceTokenClient serviceTokens() {
        return new ServiceTokenClient((audience, scopes, actor, organizationId) -> "tok-1");
    }
}
