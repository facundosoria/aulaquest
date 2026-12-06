package testsupport;

import ar.edu.utn.frc.tup.p4.configs.security.SecurityExpressions;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Test-only endpoints used to exercise the real security filter chain
 * (US-03 T5). No production controller with role-based {@code @PreAuthorize}
 * exists yet, so this stands in for one.
 *
 * <p>Deliberately placed outside {@code ar.edu.utn.frc.tup.p4} (the package
 * {@code @SpringBootTest} component-scans by default) so it never leaks
 * into other tests' contexts; it is only ever wired in via
 * {@code @Import(SecuredTestController.class)}.</p>
 */
@RestController
public class SecuredTestController {

    /** Path reachable only by {@code ADMIN}. */
    public static final String ADMIN_ONLY_PATH = "/test/admin-only";

    /** Path reachable by {@code ADMIN} or {@code PROFESSOR}. */
    public static final String ADMIN_OR_PROFESSOR_PATH = "/test/admin-or-professor";

    /** Path reachable by a service principal carrying the {@code READ_PARAMS} scope. */
    public static final String SERVICE_SCOPE_PATH = "/test/service-scope";

    /** Path guarded by the shared {@link SecurityExpressions#PARAMETER_READERS} expression. */
    public static final String PARAMETER_READERS_PATH = "/test/parameter-readers";

    /** Path under the anonymous prefix of the API Gateway contract v3 (app.api.public-path). */
    public static final String PUBLIC_PATH = "/api/backoffice/public/test";

    @GetMapping(ADMIN_ONLY_PATH)
    @PreAuthorize("hasRole('ADMIN')")
    public String adminOnly() {
        return "ok-admin";
    }

    @GetMapping(ADMIN_OR_PROFESSOR_PATH)
    @PreAuthorize(SecurityExpressions.ADMIN_OR_PROFESSOR)
    public String adminOrProfessor() {
        return "ok-admin-or-professor";
    }

    @GetMapping(SERVICE_SCOPE_PATH)
    @PreAuthorize("hasAuthority('SCOPE_READ_PARAMS')")
    public String serviceScope() {
        return "ok-service-scope";
    }

    @GetMapping(PARAMETER_READERS_PATH)
    @PreAuthorize(SecurityExpressions.PARAMETER_READERS)
    public String parameterReaders() {
        return "ok-parameter-readers";
    }

    @GetMapping(PUBLIC_PATH)
    public String publicEndpoint() {
        return "ok-public";
    }
}
