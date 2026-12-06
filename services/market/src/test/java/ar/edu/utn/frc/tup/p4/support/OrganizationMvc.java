package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.configs.CallerOrganizationResolver;
import ar.edu.utn.frc.tup.p4.configs.IdentityHeaders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;

import java.util.UUID;

/**
 * Wiring of the caller organization for standalone MockMvc controller tests:
 * the resolver the application registers in {@code WebConfig}, and a default
 * request that carries the gateway header, so each test states only what it
 * checks.
 */
public final class OrganizationMvc {

    private OrganizationMvc() {
    }

    /**
     * The resolver of the {@code @CallerOrganization} parameter.
     *
     * @return a new resolver, for {@code setCustomArgumentResolvers(...)}
     */
    public static HandlerMethodArgumentResolver resolver() {
        return new CallerOrganizationResolver();
    }

    /**
     * Default request carrying the header of {@link TestOrganizations#ORG_A}.
     *
     * @return a builder for {@code defaultRequest(...)}
     */
    public static MockHttpServletRequestBuilder callerRequest() {
        return callerRequest(TestOrganizations.ORG_A);
    }

    /**
     * Default request carrying the header of the given organization.
     *
     * @param organizationId organization of the simulated caller
     * @return a builder for {@code defaultRequest(...)}
     */
    public static MockHttpServletRequestBuilder callerRequest(UUID organizationId) {
        return MockMvcRequestBuilders.get("/").header(IdentityHeaders.ORGANIZATION_ID, organizationId.toString());
    }
}
