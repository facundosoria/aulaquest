package com.utn.socialnotifications.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class GlobalOrganizationScopeGuardTest {

    private static final UUID ADMIN = UUID.fromString("0c000000-0000-4000-8000-00000000000c");

    private static MockHttpServletRequest user(final UUID id) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "user");
        request.addHeader(IdentityHeaders.USER_ID, id.toString());
        return request;
    }

    @Test
    void aRequestCarryingAnOrganizationIsNeverPlatform() {
        MockHttpServletRequest request = user(ADMIN);
        request.addHeader(IdentityHeaders.ORGANIZATION_ID, Organizations.ORG_A.toString());

        assertThat(new GlobalOrganizationScopeGuard(List.of(ADMIN)).allows(request)).isFalse();
    }

    @Test
    void withoutOrganizationOnlyConfiguredAdminsAndServicesAreAllowed() {
        assertThat(new GlobalOrganizationScopeGuard(List.of()).allows(user(UUID.randomUUID()))).isFalse();
    }

    @Test
    void onlyListedAdminsAndServicesAreAllowed() {
        GlobalOrganizationScopeGuard guard = new GlobalOrganizationScopeGuard(List.of(ADMIN));
        MockHttpServletRequest service = new MockHttpServletRequest();
        service.addHeader(IdentityHeaders.PRINCIPAL_TYPE, "service");

        assertThat(guard.allows(user(ADMIN))).isTrue();
        assertThat(guard.allows(user(UUID.randomUUID()))).isFalse();
        assertThat(guard.allows(service)).isTrue();
    }
}
