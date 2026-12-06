package ar.edu.utn.frc.tup.p4.configs;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.handler.MappedInterceptor;
import org.springframework.web.util.ServletRequestPathUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/** Verifies path scoping across private/legacy administrative paths and ordering after organization attestation. */
@Tag("unit")
@DisplayName("Audit actor interceptor registration")
@ExtendWith(MockitoExtension.class)
class AuditActorNameWebConfigTest {
    /** Actor interceptor. */
    @Mock
    private AuditActorNameInterceptor interceptor;
    /** Organization interceptor, registered at default order zero. */
    @Mock
    private OrganizationAttestationInterceptor organizationInterceptor;
    /** API prefix settings. */
    @Mock
    private Environment environment;
    /** Configuration under test. */
    @InjectMocks
    private AuditActorNameWebConfig configuration;

    /** Verifies explicit ordering, private/legacy parameter & settings coverage, and exclusion of validate/public paths. */
    @Test
    @DisplayName("Cleanup interceptor covers private and legacy parameter/settings routes excluding validate")
    void addInterceptors_reverseRegistration_ordersAfterOrganizationAndScopesPaths() {
        // GIVEN
        when(environment.getRequiredProperty("app.api.private-path")).thenReturn("/private");
        ExposedRegistry registry = new ExposedRegistry();
        // WHEN
        configuration.addInterceptors(registry);
        new OrganizationAttestationWebConfig(organizationInterceptor, environment).addInterceptors(registry);
        // THEN
        List<Object> registrations = registry.registered();
        assertSame(organizationInterceptor, registrations.getFirst());
        MappedInterceptor mapped = (MappedInterceptor) registrations.getLast();
        assertSame(interceptor, mapped.getInterceptor());

        assertTrue(matches(mapped, "PUT", "/private/parameters/PAR-01"));
        assertTrue(matches(mapped, "POST", "/private/parameters"));
        assertTrue(matches(mapped, "PUT", "/private/system-settings/SYS-01"));
        assertTrue(matches(mapped, "PUT", "/api/administration/parameters/PAR-01"));
        assertTrue(matches(mapped, "POST", "/api/administration/parameters"));

        assertFalse(matches(mapped, "POST", "/private/parameters/PAR-01/validate"));
        assertFalse(matches(mapped, "POST", "/api/administration/parameters/PAR-01/validate"));
        assertFalse(matches(mapped, "POST", "/private/unrelated"));
        assertFalse(matches(mapped, "POST", "/public/x"));
    }

    private static boolean matches(MappedInterceptor mapped, String method, String path) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        ServletRequestPathUtils.parseAndCache(request);
        return mapped.matches(request);
    }

    /** Exposes the actual MVC-sorted registrations. */
    private static final class ExposedRegistry extends InterceptorRegistry {
        /** Returns registrations after MVC sorting.
         * @return ordered interceptors
         */
        private List<Object> registered() {
            return getInterceptors();
        }
    }
}
