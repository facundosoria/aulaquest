package ar.edu.utn.frc.tup.p4.reporting.services.access.impl;

import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.configs.security.BackofficePermissions;
import ar.edu.utn.frc.tup.p4.reporting.entities.CourseOrganization;
import ar.edu.utn.frc.tup.p4.reporting.services.access.CourseOrganizationRegistrar;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScope;
import ar.edu.utn.frc.tup.p4.reporting.services.access.ReportScopeResolver;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TeacherMembershipPort;
import ar.edu.utn.frc.tup.p4.reporting.services.access.TenantContext;
import ar.edu.utn.frc.tup.p4.reporting.repositories.CourseOrganizationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;
import java.util.UUID;

/**
 * Resolves report access from the effective permissions and the organization
 * scope.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ReportScopeResolverImpl implements ReportScopeResolver {

    /**
     * Legacy roles accepted while report permissions are being adopted. A
     * GESTOR passes this door but, like a PROFESSOR, only reads the courses
     * T02 says it manages.
     */
    private static final String[] LEGACY_REPORT_ROLES = {"ADMIN", "PROFESSOR", "GESTOR"};

    /**
     * Legacy roles that read the reports of the whole organization (develop:
     * ADMIN only).
     */
    private static final String[] ROLE_FALLBACK_ORGANIZATION_REPORTS = {"ADMIN"};

    /** Message of every denial; it never says whether the course exists. */
    static final String DENIED_MESSAGE = "The report is not available for this course";

    /** Membership of professors in courses, owned by T02. */
    private final TeacherMembershipPort teacherMembershipPort;

    /** Applies the resolved scope to the database transaction. */
    private final TenantContext tenantContext;

    /** Ownership associations learned from trusted Courses events. */
    private final CourseOrganizationRepository courseOrganizationRepository;

    /** Registers a course the Courses events have not announced yet. */
    private final CourseOrganizationRegistrar courseOrganizationRegistrar;

    /** Checks the current person's effective report permission. */
    private final PermissionEvaluator permissionEvaluator;

    /** Trusted Gateway header names used to construct the authorization identity. */
    private final AuthzProperties authzProperties;

    /**
     * {@inheritDoc}
     */
    @Override
    public ReportScope resolve(String requestedCourseId) {
        ReportScope scope = resolveUnapplied(requestedCourseId);
        tenantContext.apply(scope);
        return scope;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public ReportScope resolveUnapplied(String requestedCourseId) {
        Authentication caller = SecurityContextHolder.getContext().getAuthentication();
        if (caller == null || !caller.isAuthenticated()) {
            throw new AccessDeniedException(DENIED_MESSAGE);
        }
        requireReportPermission();
        String courseId = requestedCourseId == null ? "" : requestedCourseId.trim();
        if (TenantContext.ALL_COURSES.equalsIgnoreCase(courseId)) {
            log.warn("Caller {} asked for a course named like the platform scope marker", caller.getName());
            throw new AccessDeniedException(DENIED_MESSAGE);
        }
        Optional<UUID> organizationId = OrganizationContext.currentOrganizationId();
        return scopeFor(caller, courseId, organizationId);
    }

    /** Scope by permission; a GESTOR without ADMIN/PROFESSOR needs assignment.
     * @param caller the authenticated caller
     * @param courseId requested course, empty for the platform
     * @param organizationId trusted organization scope
     * @return the scope the caller may read
     */
    private ReportScope scopeFor(Authentication caller, String courseId, Optional<UUID> organizationId) {
        if (requiresManagerAssignment(caller)) {
            if (courseId.isEmpty() || organizationId.isEmpty()) {
                return denied(caller, courseId);
            }
            return scopeOfTeacher(caller, courseId, organizationId.get());
        }
        if (holdsOrganizationReports()) {
            if (organizationId.isEmpty()) {
                throw courseNotFound();
            }
            UUID orgId = organizationId.get();
            if (courseId.isEmpty()) {
                return ReportScope.forOrganization(orgId);
            }
            requireCourseOrganization(courseId, orgId);
            return ReportScope.forCourse(courseId, orgId);
        }
        if (!courseId.isEmpty() && organizationId.isPresent()) {
            return scopeOfTeacher(caller, courseId, organizationId.get());
        }
        return denied(caller, courseId);
    }

    /**
     * Scope of course staff; T02 must confirm a GESTOR assignment if required.
     * @param caller the authenticated caller
     * @param courseId requested course
     * @param orgId trusted organization scope
     * @return the scope of that course
     */
    private ReportScope scopeOfTeacher(Authentication caller, String courseId, UUID orgId) {
        Optional<CourseOrganization> known = courseOrganizationRepository.findById(courseId);
        if (known.isEmpty()) {
            return registerFromMembership(caller, courseId, orgId);
        }
        if (!orgId.equals(known.get().getOrganizationId())) {
            throw courseNotFound();
        }
        if (hasCourseAssignment(caller, courseId, orgId)) {
            return ReportScope.forCourse(courseId, orgId);
        }
        return denied(caller, courseId);
    }

    private ReportScope registerFromMembership(Authentication caller, String courseId, UUID orgId) {
        if (hasCourseAssignment(caller, courseId, orgId) && courseOrganizationRegistrar.register(courseId, orgId)) {
            log.info("Course {} registered for organization {} from the teaching membership of {}",
                    courseId, orgId, caller.getName());
            return ReportScope.forCourse(courseId, orgId);
        }
        throw courseNotFound();
    }

    private boolean hasCourseAssignment(Authentication caller, String courseId, UUID orgId) {
        if (requiresManagerAssignment(caller)) {
            return teacherMembershipPort.isManager(courseId, caller.getName(), orgId.toString());
        }
        return teacherMembershipPort.isMember(courseId, caller.getName(), orgId.toString());
    }

    /**
     * Keeps existing ADMIN and PROFESSOR behavior when a caller holds multiple roles.
     *
     * @param caller authenticated caller of the report
     * @return true when the caller is a GESTOR without the ADMIN or PROFESSOR role
     */
    private boolean requiresManagerAssignment(Authentication caller) {
        boolean gestor = caller.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_GESTOR".equals(authority.getAuthority()));
        boolean existingReportRole = caller.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority())
                        || "ROLE_PROFESSOR".equals(authority.getAuthority()));
        return gestor && !existingReportRole;
    }

    private boolean holdsOrganizationReports() {
        AuthzIdentity identity = AuthzIdentity.current(authzProperties.getHeaders());
        try {
            permissionEvaluator.require(identity, BackofficePermissions.ORGANIZATION_REPORTS_READ,
                    ROLE_FALLBACK_ORGANIZATION_REPORTS);
            return true;
        } catch (PermissionDeniedException denied) {
            return false;
        }
    }

    private void requireReportPermission() {
        AuthzIdentity identity = AuthzIdentity.current(authzProperties.getHeaders());
        try {
            permissionEvaluator.require(identity, BackofficePermissions.REPORTS_READ, LEGACY_REPORT_ROLES);
        } catch (PermissionDeniedException denied) {
            throw new AccessDeniedException(DENIED_MESSAGE, denied);
        }
    }

    private void requireCourseOrganization(String courseId, UUID organizationId) {
        boolean belongsToOrganization = courseOrganizationRepository.findById(courseId)
                .map(course -> organizationId.equals(course.getOrganizationId()))
                .orElse(false);
        if (!belongsToOrganization) {
            throw courseNotFound();
        }
    }

    private static ResponseStatusException courseNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Resource not found");
    }

    private ReportScope denied(Authentication caller, String courseId) {
        log.info("Report access denied to {} for course '{}'", caller.getName(), courseId);
        throw new AccessDeniedException(DENIED_MESSAGE);
    }
}
