package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.entities.CourseCatalogOfferEntity;
import ar.edu.utn.frc.tup.p4.entities.OrderEntity;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderOfferGuardTest {

    @Test
    @DisplayName("an order and its offer of the same organization pass")
    void sameOrganizationPasses() {
        OrderEntity order = OrderEntity.builder().id(1L).organizationId(TestOrganizations.ORG_A).build();
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().id(2L)
                .organizationId(TestOrganizations.ORG_A).build();

        assertThatCode(() -> OrderOfferGuard.requireSameOrganization(order, offer)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("an order and an offer of different organizations are rejected before any effect")
    void differentOrganizationIsRejected() {
        OrderEntity order = OrderEntity.builder().id(1L).organizationId(TestOrganizations.ORG_A).build();
        CourseCatalogOfferEntity offer = CourseCatalogOfferEntity.builder().id(2L)
                .organizationId(TestOrganizations.ORG_B).build();

        assertThatThrownBy(() -> OrderOfferGuard.requireSameOrganization(order, offer))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("different organizations");
    }
}
