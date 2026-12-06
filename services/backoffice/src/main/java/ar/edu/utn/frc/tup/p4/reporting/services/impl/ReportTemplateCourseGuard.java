package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Checks whether the caller may use a template course. */
@Component
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReportTemplateCourseGuard {

    /** Decides and applies the scope of the caller. */
    private final ReportScopeResolver reportScopeResolver;

    /** Applies organization scope to template list and ownership reads. */
    private final TenantContext tenantContext;

    /**
     * Checks whether the caller may use this course.
     *
     * @param courseId course, or null for all organization courses
     */
    public void authorize(String courseId) {
        reportScopeResolver.resolve(courseId);
    }

    /**
     * Checks a list candidate without opening a transaction or applying scope.
     *
     * @param courseId course, or null for all organization courses
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void authorizeUnapplied(String courseId) {
        reportScopeResolver.resolveUnapplied(courseId);
    }

    /**
     * Applies the organization scope before listing templates.
     */
    public void applyOrganizationScope() {
        tenantContext.apply(ReportScope.forOrganization(OrganizationContext.requireOrganizationId()));
    }
}
