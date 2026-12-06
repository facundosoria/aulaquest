package ar.edu.utn.frc.tup.p4.reporting.services.access.impl;

import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportAccessProperties;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

// set_config(..., true) is the function form of SET LOCAL: both values end
// with the transaction, so a pooled connection never keeps another caller's
// scope. The role switch makes the V20 policies apply even when the
// application connects as a superuser, which would otherwise bypass them.
// Requirement: the application user must be granted the role (V20 grants it
// to the user that runs the migrations); otherwise every report fails with
// "permission denied to set role". Without it, run with an empty
// reporting.access.rls-role: FORCE still covers a non-superuser owner.
// Checked with pg_has_role(current_user, 'backoffice_rls', 'MEMBER');
// details in DEVELOPMENT.md, "Seguridad por fila de los reportes".
// The role only reads, so it is switched only in read-only transactions (the
// reports). A transaction that also writes (e.g. the HU09 export request,
// which saves its job) keeps the application user and only sets the course.
// For those, FORCE still applies the policies to a non-superuser owner.
/**
 * Applies a report scope to the PostgreSQL transaction (#311, V20).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PostgresTenantContext implements TenantContext {

    /** Parameter position of the restricted read role in the scoped SQL statement. */
    private static final int ROLE_PARAMETER_INDEX = 3;

    /** Sets the organization and course of the scope for this transaction only. */
    static final String COURSE_SQL = "select set_config('app.current_organization', ?1, true), "
            + "set_config('app.current_course', ?2, true)";

    /** Sets the course and switches to the RLS role, for this transaction only. */
    static final String COURSE_AND_ROLE_SQL =
            "select set_config('app.current_organization', ?1, true), "
                    + "set_config('app.current_course', ?2, true), set_config('role', ?3, true)";

    /** Sets the internal batch scope for this transaction only. */
    static final String SYSTEM_SQL = "select set_config('app.current_organization', 'SYSTEM', true), "
            + "set_config('app.current_course', 'ALL', true)";

    /** Sets the internal batch scope and read role for a read-only transaction. */
    static final String SYSTEM_AND_ROLE_SQL = "select set_config('app.current_organization', 'SYSTEM', true), "
            + "set_config('app.current_course', 'ALL', true), set_config('role', ?1, true)";

    /** Persistence context bound to the current transaction. */
    private final EntityManager entityManager;

    /** Whether the context is applied and with which role. */
    private final ReportAccessProperties properties;

    /**
     * {@inheritDoc}
     */
    @Override
    public void apply(ReportScope scope) {
        if (!properties.isRlsEnabled()) {
            return;
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("The report scope needs an active transaction to apply");
        }
        if (!scope.isAllCourses() && ALL_COURSES.equalsIgnoreCase(scope.getCourseId())) {
            throw new IllegalArgumentException("A course cannot be named like the platform scope marker");
        }
        String organization = scope.getOrganizationId() == null ? "" : scope.getOrganizationId().toString();
        String course = scope.isAllCourses() ? ALL_COURSES : scope.getCourseId();
        String role = properties.getRlsRole();
        boolean readOnly = TransactionSynchronizationManager.isCurrentTransactionReadOnly();
        Query query;
        if (readOnly && StringUtils.hasText(role)) {
            query = entityManager.createNativeQuery(COURSE_AND_ROLE_SQL)
                    .setParameter(1, organization)
                    .setParameter(2, course)
                    .setParameter(ROLE_PARAMETER_INDEX, role.trim());
        } else {
            query = entityManager.createNativeQuery(COURSE_SQL)
                    .setParameter(1, organization)
                    .setParameter(2, course);
        }
        query.getSingleResult();
        log.debug("Report scope applied to the transaction (organization present: {}, read-only role: {})",
                scope.getOrganizationId() != null, readOnly);
    }

    /**
     * Applies system-wide access for trusted projection and maintenance jobs only.
     *
     * @throws IllegalStateException when no transaction is active
     */
    @Override
    public void applySystemScope() {
        if (!properties.isRlsEnabled()) {
            return;
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("The report scope needs an active transaction to apply");
        }
        String role = properties.getRlsRole();
        boolean readOnly = TransactionSynchronizationManager.isCurrentTransactionReadOnly();
        Query query;
        if (readOnly && StringUtils.hasText(role)) {
            query = entityManager.createNativeQuery(SYSTEM_AND_ROLE_SQL).setParameter(1, role.trim());
        } else {
            query = entityManager.createNativeQuery(SYSTEM_SQL);
        }
        query.getSingleResult();
        log.debug("Internal reporting batch scope applied (read-only role: {})", readOnly);
    }
}
