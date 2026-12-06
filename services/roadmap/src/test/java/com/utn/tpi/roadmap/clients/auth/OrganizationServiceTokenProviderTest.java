package com.utn.tpi.roadmap.clients.auth;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.authz.ServiceTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Verifies the adapter passes the trusted organization to the shared provider. */
class OrganizationServiceTokenProviderTest {

    /** Organization asserted by the request, event or owning row. */
    private static final UUID ORGANIZATION_ID = UUID.fromString("00000000-0000-4000-8000-0000000000a1");

    /** Opaque test token. */
    private static final String TOKEN = "service-token";

    @Test
    void requestsTheSharedTokenWithTheBoundOrganization() {
        ServiceTokenProvider shared = mock(ServiceTokenProvider.class);
        when(shared.token("course-service", List.of("course.enrollment.read", "course.sections.read"),
                null, ORGANIZATION_ID)).thenReturn(TOKEN);
        OrganizationServiceTokenProvider adapter = new OrganizationServiceTokenProvider(shared);
        TechnicalTokenTarget target = new TechnicalTokenTarget("course-service",
                "course.enrollment.read course.sections.read");

        String token = OrganizationContext.withOrganization(ORGANIZATION_ID, () -> adapter.accessToken(target));

        assertThat(token).isEqualTo(TOKEN);
        verify(shared).token("course-service", List.of("course.enrollment.read", "course.sections.read"),
                null, ORGANIZATION_ID);
    }

    @Test
    void refusesToRequestATokenWithoutAnOrganization() {
        ServiceTokenProvider shared = mock(ServiceTokenProvider.class);
        OrganizationServiceTokenProvider adapter = new OrganizationServiceTokenProvider(shared);

        assertThatThrownBy(() -> adapter.accessToken(new TechnicalTokenTarget("course-service", "course.read")))
                .isInstanceOf(TechnicalTokenUnavailableException.class);
    }

    @Test
    void degradesWhenTheSharedProviderIsUnavailable() {
        ServiceTokenProvider shared = mock(ServiceTokenProvider.class);
        when(shared.token(any(), any(), any(), any())).thenThrow(new ServiceTokenUnavailableException());
        OrganizationServiceTokenProvider adapter = new OrganizationServiceTokenProvider(shared);

        assertThatThrownBy(() -> OrganizationContext.withOrganization(ORGANIZATION_ID,
                () -> adapter.accessToken(new TechnicalTokenTarget("course-service", "course.read"))))
                .isInstanceOf(TechnicalTokenUnavailableException.class);
    }
}
