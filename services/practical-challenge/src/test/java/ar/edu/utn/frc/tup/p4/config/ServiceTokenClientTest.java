package ar.edu.utn.frc.tup.p4.config;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ServiceTokenClientTest {

    private static final UUID ACTOR = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID ORGANIZATION = UUID.fromString("22222222-2222-4222-8222-222222222222");

    @Test
    void delegatesParsedScopeSetAlongWithActorAndOrganization() {
        ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
        when(provider.token("users-service", List.of("users.profile.read", "users.git-author.read"), ACTOR,
                ORGANIZATION)).thenReturn("issued-token");
        ServiceTokenClient client = new ServiceTokenClient(provider);

        assertThat(client.token("users-service", "users.profile.read users.git-author.read", ACTOR, ORGANIZATION))
                .isEqualTo("issued-token");

        verify(provider).token("users-service", List.of("users.profile.read", "users.git-author.read"), ACTOR,
                ORGANIZATION);
    }

    @Test
    void commaSeparatedScopesAreAdaptedForTheSharedProvider() {
        ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
        when(provider.token("course-service", List.of("course.cohorts.read", "course.teaching-membership.read"),
                null, ORGANIZATION)).thenReturn("course-token");
        ServiceTokenClient client = new ServiceTokenClient(provider);

        assertThat(client.tokenForGatewayPeer("course-service",
                "course.cohorts.read, course.teaching-membership.read", ORGANIZATION)).isEqualTo("course-token");
    }

    @Test
    void tenantCallsFailClosedWithoutAnOrganization() {
        ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
        ServiceTokenClient client = new ServiceTokenClient(provider);

        assertThatThrownBy(() -> client.token("llm-service", "llm.tutor.interact", (UUID) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("organizationId is required for service-token calls");
    }

    @Test
    void documentedServiceOrglessCallsUseNullOrganization() {
        ServiceTokenProvider provider = mock(ServiceTokenProvider.class);
        when(provider.token("sandbox-service", List.of("sandbox.executions.use"), null, null))
                .thenReturn("capability-token");
        ServiceTokenClient client = new ServiceTokenClient(provider);

        assertThat(client.tokenForServiceOrgless("sandbox-service", "sandbox.executions.use"))
                .isEqualTo("capability-token");
    }

    @Test
    void invalidateDelegatesTheExactParsedIdentityToAnEvictableProvider() {
        RefreshingServiceTokenProvider provider = mock(RefreshingServiceTokenProvider.class);
        ServiceTokenClient client = new ServiceTokenClient(provider);

        client.invalidate("llm-service", "llm.generator.manage llm.generator.read", ACTOR, ORGANIZATION);

        verify(provider).invalidate("llm-service",
                List.of("llm.generator.manage", "llm.generator.read"), ACTOR, ORGANIZATION);
    }

    @Test
    void actorlessInvalidateNeverTouchesADelegatedIdentity() {
        RefreshingServiceTokenProvider provider = mock(RefreshingServiceTokenProvider.class);
        ServiceTokenClient client = new ServiceTokenClient(provider);

        client.invalidate("sandbox-service", "sandbox.executions.use", ORGANIZATION);

        verify(provider).invalidate("sandbox-service", List.of("sandbox.executions.use"), null, ORGANIZATION);
    }

    @Test
    void invalidateIsHarmlessForProvidersWithoutEviction() {
        ServiceTokenClient client = new ServiceTokenClient((audience, scopes, actor, organizationId) -> "token");

        client.invalidate("sandbox-service", "sandbox.executions.use", ORGANIZATION);
    }
}
