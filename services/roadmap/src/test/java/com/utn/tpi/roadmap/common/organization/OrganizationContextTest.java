package com.utn.tpi.roadmap.common.organization;

import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Verifies the organization context policy used by Hibernate and background workers. */
class OrganizationContextTest {

    @Test
    void requireCurrentWithoutContextFailsClosed() {
        assertThatThrownBy(OrganizationContext::requireCurrent)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Organization context is required");
    }

    @Test
    void resolverRejectsAnUnboundSessionOnceBootstrapIsComplete() {
        RoadmapTenantIdentifierResolver resolver = new RoadmapTenantIdentifierResolver();
        resolver.completeBootstrap();

        assertThatThrownBy(resolver::resolveCurrentTenantIdentifier)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Organization context is required");
    }

    @Test
    void resolverNeverReturnsATenantPlaceholderAfterBootstrap() {
        RoadmapTenantIdentifierResolver resolver = new RoadmapTenantIdentifierResolver();

        assertThat(resolver.resolveCurrentTenantIdentifier()).isNotEqualTo(TestOrganization.ID);
        resolver.completeBootstrap();

        assertThatThrownBy(resolver::resolveCurrentTenantIdentifier)
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void explicitContextIsReturned() {
        OrganizationContext.withOrganization(TestOrganization.ID, () -> {
            assertThat(OrganizationContext.requireCurrent()).isEqualTo(TestOrganization.ID);
        });
    }

    @Test
    void resolverUsesTheBoundOrganization() {
        UUID organizationId = UUID.fromString("22222222-2222-4222-8222-222222222222");

        OrganizationContext.withOrganization(organizationId, () -> {
            assertThat(new RoadmapTenantIdentifierResolver().resolveCurrentTenantIdentifier())
                    .isEqualTo(organizationId);
        });
    }
}
