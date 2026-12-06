package com.utn.tpi.roadmap.security;

import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.UsersUnavailableException;
import com.utn.tpi.roadmap.common.web.ApiException;
import com.utn.tpi.roadmap.services.RoadmapAuthorizationService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * Permission-based answer to "may this person reach any cohort without owning
 * it". It replaces the former role checks (ADMIN/GESTOR and ADMIN) so that the
 * decision comes from the catalogue permissions and not from the role names.
 */
@Component
@RequiredArgsConstructor
public class PlatformAccess {

    /** Holder of the permission markers enforced by the starter aspect. */
    private final RoadmapAuthorizationService authorization;

    /**
     * Whether the caller may read any cohort (platform staff).
     * @return true when the caller holds {@code roadmap.cohort.read}
     */
    public boolean isPlatformStaff() {
        return granted(authorization::requireCohortReader);
    }

    /**
     * Whether the caller may write any cohort (platform staff).
     * @return true when the caller holds {@code roadmap.cohort.write}
     */
    public boolean isCohortManager() {
        return granted(authorization::requireCohortManager);
    }

    /**
     * Whether the caller holds the administrator read bypass.
     * @return true when the caller holds {@code roadmap.cohort-admin.read}
     */
    public boolean isCohortAdmin() {
        return granted(authorization::requireCohortAdmin);
    }

    /**
     * Whether the caller may read another student's progress.
     * @return true when the caller holds {@code roadmap.students-progress.read}
     */
    public boolean isStudentsProgressReader() {
        return granted(authorization::requireStudentsProgressRead);
    }

    /**
     * Whether the caller may edit the roadmap graph.
     * @return true when the caller holds {@code roadmap.graph.write}
     */
    public boolean isGraphEditor() {
        return granted(authorization::requireGraphWrite);
    }

    /**
     * Whether the caller is a student acting on their own progress.
     * @return true when the caller holds {@code roadmap.student-progress.read}
     */
    public boolean isStudentSelf() {
        return granted(authorization::requireStudentProgressRead);
    }

    /**
     * Whether the caller may read their own progress or badges.
     * @return true for a student or for staff roles that can read any progress
     */
    public boolean canReadSelfProgress() {
        return isStudentSelf() || isStudentsProgressReader() || isPlatformStaff();
    }

    private static boolean granted(Runnable check) {
        try {
            check.run();
            return true;
        } catch (PermissionDeniedException denied) {
            return false;
        } catch (UsersUnavailableException unavailable) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, unavailable, "authz.unavailable");
        }
    }
}
