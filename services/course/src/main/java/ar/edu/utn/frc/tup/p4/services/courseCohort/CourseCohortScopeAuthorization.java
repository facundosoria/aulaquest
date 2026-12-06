package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.security.CurrentUserProvider;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/** Checks whether a person may apply an authorized operation across cohorts. */
@Component
public final class CourseCohortScopeAuthorization {

    /** Permission scope for reading any cohort in the organization. */
    public static final String ANY_COHORT_READ = "course.cohort-scope.read";
    /** Permission scope for managing rosters and groups across cohorts. */
    public static final String ANY_COHORT_MANAGE = "course.cohort-management.write";
    /** Permission scope for authoring content across cohorts. */
    public static final String ANY_COHORT_CONTENT_WRITE = "course.cohort-content.write";
    /** Permission scope for activating and deactivating any cohort. */
    public static final String ANY_COHORT_LIFECYCLE_WRITE = "course.cohort-lifecycle.write";
    /** Permission scope for archiving a cohort without an assignment. */
    public static final String ANY_COHORT_ARCHIVE_WRITE = "course.cohort-archive.write";
    /** Permission for replaying membership projections across the organization. */
    public static final String ANY_COHORT_MEMBERSHIP_REPLAY = "course.memberships.replay";
    /** Permission for replaying availability across the organization. */
    public static final String ANY_COHORT_AVAILABILITY_REPLAY = "course.section-availabilities.replay";

    /** Legacy role for platform-wide administration. */
    private static final String ADMIN_ROLE = "ADMIN";

    /** Legacy role for course managers. */
    private static final String GESTOR_ROLE = "GESTOR";

    /** Authenticated person role fallback when Authz is not available. */
    private final CurrentUserProvider currentUserProvider;
    /** Optional permissions evaluator used when Authz is enabled. */
    private final ObjectProvider<PermissionEvaluator> evaluator;
    /** Optional Authz configuration and trusted request headers. */
    private final ObjectProvider<AuthzProperties> properties;

    /**
     * Creates the permission scope evaluator.
     * @param userProvider authenticated user role fallback
     * @param permissionEvaluatorProvider optional central permission evaluator
     * @param authzPropertiesProvider optional Authz configuration
     */
    public CourseCohortScopeAuthorization(CurrentUserProvider userProvider,
            ObjectProvider<PermissionEvaluator> permissionEvaluatorProvider,
            ObjectProvider<AuthzProperties> authzPropertiesProvider) {
        this.currentUserProvider = userProvider;
        this.evaluator = permissionEvaluatorProvider;
        this.properties = authzPropertiesProvider;
    }

    /** @return whether the caller may read cohorts across the organization */
    public boolean canReadAnyCohort() {
        return allows(ANY_COHORT_READ, ADMIN_ROLE);
    }

    /** @return whether the caller may manage rosters and groups across cohorts */
    public boolean canManageAnyCohort() {
        return allows(ANY_COHORT_MANAGE, GESTOR_ROLE);
    }

    /** @return whether the caller may author content across cohorts */
    public boolean canWriteAnyCohortContent() {
        return allows(ANY_COHORT_CONTENT_WRITE, ADMIN_ROLE);
    }

    /** @return whether the caller may activate or deactivate any cohort */
    public boolean canChangeAnyCohortLifecycle() {
        return allows(ANY_COHORT_LIFECYCLE_WRITE, GESTOR_ROLE);
    }

    /** @return whether the caller may archive a cohort without an assignment */
    public boolean canArchiveAnyCohort() {
        return allows(ANY_COHORT_ARCHIVE_WRITE, ADMIN_ROLE);
    }

    /** @return whether the caller may replay membership projections across cohorts */
    public boolean canReplayAnyCohortMemberships() {
        return allows(ANY_COHORT_MEMBERSHIP_REPLAY, GESTOR_ROLE);
    }

    /** @return whether the caller may replay section availability across cohorts */
    public boolean canReplayAnyCohortAvailability() {
        return allows(ANY_COHORT_AVAILABILITY_REPLAY, ADMIN_ROLE, GESTOR_ROLE);
    }

    private boolean allows(String code, String... legacyRoles) {
        PermissionEvaluator permissions = evaluator == null ? null : evaluator.getIfAvailable();
        AuthzProperties authz = properties == null ? null : properties.getIfAvailable();
        boolean enforcing = authz != null && authz.getMode() == AuthzProperties.Mode.ON;
        if (enforcing && permissions == null) {
            return false;
        }
        if (enforcing) {
            try {
                permissions.require(AuthzIdentity.current(authz.getHeaders()), code, legacyRoles);
                return true;
            } catch (RuntimeException deniedOrUnavailable) {
                return false;
            }
        }
        // OFF and SHADOW must retain the role behavior while AuthZ is not enforcing.
        for (String role : legacyRoles) {
            if (currentUserProvider.hasRole(role)) {
                return true;
            }
        }
        return false;
    }
}
