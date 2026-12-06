package ar.edu.utn.frc.tup.p4.configs.security;

/**
 * Shared authorization expressions for {@code @PreAuthorize}. Roles follow
 * the API Gateway contract of Identity (ADMIN, GESTOR, PROFESSOR, STUDENT
 * and MS for service tokens only); only the roles this service needs appear.
 */
public final class SecurityExpressions {

    /** Only platform administrators. */
    public static final String ADMIN = "hasRole('ADMIN')";

    /**
     * Any person (the Gateway gives people one of these roles): service
     * credentials are left out.
     */
    public static final String PERSONS_ONLY = "hasAnyRole('ADMIN','GESTOR','PROFESSOR','STUDENT')";

    /** Administrators and teachers (read-only use cases). */
    public static final String ADMIN_OR_PROFESSOR = "hasAnyRole('ADMIN','PROFESSOR')";

    /**
     * Readers of the global parameters: panel users, or another microservice
     * (role MS) holding the parameters read scope, either the platform bare
     * authority or the legacy SCOPE_READ_PARAMS kept while callers migrate.
     */
    public static final String PARAMETER_READERS = "hasAnyRole('ADMIN','PROFESSOR')"
            + " or (hasRole('MS') and hasAnyAuthority('backoffice.parameters.read','SCOPE_READ_PARAMS'))";

    /**
     * Practicos resolving an organization Git integration: a service (role MS)
     * holding the bare organization scope. The audience is validated by the
     * Gateway; the tenant is the mandatory organization_id query parameter.
     */
    public static final String GIT_ORGANIZATION_REPOSITORY_READER =
            "hasRole('MS') and hasAuthority('backoffice.git.organization-repository.read')";

    /** Constants holder: it must not be instantiated. */
    private SecurityExpressions() {
    }
}
