package com.utn.socialnotifications.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.utn.socialnotifications.support.Organizations;
import org.junit.jupiter.api.Test;

class EventOrganizationTest {

    @Test
    void anEventWithoutOrganizationIsRejected() {
        assertThatThrownBy(() -> EventOrganization.require(null))
                .isInstanceOf(MissingEventOrganizationException.class);
    }

    @Test
    void anEventOrganizationIsReturnedAsIs() {
        assertThat(EventOrganization.require(Organizations.ORG_A)).isEqualTo(Organizations.ORG_A);
    }
}
