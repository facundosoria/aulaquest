package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.security.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.security.OrganizationGuard;
import ar.edu.utn.frc.tup.p4.security.ServiceScopes;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

/** Test organization identifiers used by the isolation tests. */
public final class TestOrganizations {

    /** Wire parameter used by service-to-service test requests. */
    public static final String ORGANIZATION_PARAM = OrganizationGuard.ORGANIZATION_PARAM;

    /** Primary test organization. */
    public static final UUID PRIMARY = UUID.fromString("11111111-1111-4111-8111-111111111111");

    /** Second organization used by isolation tests. */
    public static final UUID OTHER = UUID.fromString("22222222-2222-4222-8222-222222222222");

    /** Primary test organization as a gateway header value. */
    public static final String PRIMARY_HEADER = PRIMARY.toString();

    /** Second organization as a gateway header value. */
    public static final String OTHER_HEADER = OTHER.toString();

    /** Adds the primary test organization as gateway context and as an optional query assertion. */
    public static MockHttpServletRequestBuilder withPrimaryScope(final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.ORGANIZATION_ID, PRIMARY_HEADER)
                .param(OrganizationGuard.ORGANIZATION_PARAM, PRIMARY.toString());
    }

    /** Adds Engine's existing correction scope to a service test request. */
    public static MockHttpServletRequestBuilder withCorrectionRequestScope(
            final MockHttpServletRequestBuilder request) {
        return request.header(IdentityHeaders.SERVICE_SCOPES, ServiceScopes.CORRECTION_REQUEST);
    }

    private TestOrganizations() {
    }
}
