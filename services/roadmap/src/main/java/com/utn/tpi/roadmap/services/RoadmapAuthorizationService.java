package com.utn.tpi.roadmap.services;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.tpi.roadmap.common.security.Roles;
import org.springframework.stereotype.Service;
import lombok.NoArgsConstructor;

/** Authorization checks for mixed staff and self-service reads. */
@Service
@NoArgsConstructor
public class RoadmapAuthorizationService {

    /** Requires access to the roadmap graph. */
    @RequirePermission(value = "roadmap.graph.read",
            legacyRoles = {Roles.STUDENT, Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireGraphRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires editing the roadmap graph. */
    @RequirePermission(value = "roadmap.graph.write",
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireGraphWrite() {
        // The starter aspect enforces the permission.
    }

    /** Requires staff read access to editor tools. */
    @RequirePermission(value = "roadmap.graph-tools.read",
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireGraphToolsRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires listing the roadmaps of a course. */
    @RequirePermission(value = "roadmap.course-roadmaps.read",
            legacyRoles = {Roles.STUDENT, Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireCourseRoadmapsRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires managing the roadmaps of a course. */
    @RequirePermission(value = "roadmap.course-roadmaps.write",
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireCourseRoadmapsWrite() {
        // The starter aspect enforces the permission.
    }

    /** Requires reading the caller's own progress. */
    @RequirePermission(value = "roadmap.student-progress.read", legacyRoles = {Roles.STUDENT})
    public void requireStudentProgressRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires recording the caller's own progress. */
    @RequirePermission(value = "roadmap.student-progress.write",
            legacyRoles = {Roles.STUDENT, Roles.ADMIN})
    public void requireStudentProgressWrite() {
        // The starter aspect enforces the permission.
    }

    /** Requires staff access to another student's progress. */
    @RequirePermission(value = "roadmap.students-progress.read",
            legacyRoles = {Roles.ADMIN, Roles.COURSE_PROFESSOR})
    public void requireStudentsProgressRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires reading the progress of a cohort. */
    @RequirePermission(value = "roadmap.cohort-progress.read",
            legacyRoles = {Roles.STUDENT, Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireCohortProgressRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires staff access to the cohort dashboard. */
    @RequirePermission(value = "roadmap.dashboard.read",
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireDashboardRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires staff access to another student's badges. */
    @RequirePermission(value = "roadmap.badges.read",
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireBadgeRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires managing the badge catalog of a course. */
    @RequirePermission(value = "roadmap.badges.write",
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireBadgeWrite() {
        // The starter aspect enforces the permission.
    }

    /** Requires reading the challenge pool. */
    @RequirePermission(value = "roadmap.challenge-pool.read",
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireChallengePoolRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires reading a challenge window. */
    @RequirePermission(value = "roadmap.challenge-window.read",
            legacyRoles = {Roles.ADMIN, Roles.COURSE_PROFESSOR})
    public void requireChallengeWindowRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires reading the course mentor. */
    @RequirePermission(value = "roadmap.mentor.read",
            legacyRoles = {Roles.STUDENT, Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireMentorRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires editing the course mentor. */
    @RequirePermission(value = "roadmap.mentor.write",
            legacyRoles = {Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireMentorWrite() {
        // The starter aspect enforces the permission.
    }

    /** Requires reading the caller's own avatar. */
    @RequirePermission(value = "roadmap.avatar.read", legacyRoles = {Roles.STUDENT})
    public void requireAvatarRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires saving the caller's own avatar. */
    @RequirePermission(value = "roadmap.avatar.write", legacyRoles = {Roles.STUDENT})
    public void requireAvatarWrite() {
        // The starter aspect enforces the permission.
    }

    /** Requires reading the ranking. */
    @RequirePermission(value = "roadmap.ranking.read",
            legacyRoles = {Roles.STUDENT, Roles.ADMIN, Roles.GESTOR, Roles.COURSE_PROFESSOR})
    public void requireRankingRead() {
        // The starter aspect enforces the permission.
    }

    /** Requires platform staff access to any cohort without owning it. */
    @RequirePermission(value = "roadmap.cohort.read", legacyRoles = {Roles.ADMIN, Roles.GESTOR})
    public void requireCohortReader() {
        // The starter aspect enforces the permission.
    }

    /** Requires platform staff write access to any cohort without owning it. */
    @RequirePermission(value = "roadmap.cohort.write", legacyRoles = {Roles.ADMIN, Roles.GESTOR})
    public void requireCohortManager() {
        // The starter aspect enforces the permission.
    }

    /** Requires administrator access to any cohort without owning it. */
    @RequirePermission(value = "roadmap.cohort-admin.read", legacyRoles = {Roles.ADMIN})
    public void requireCohortAdmin() {
        // The starter aspect enforces the permission.
    }

    /** Requires platform maintenance operations. */
    @RequirePermission(value = "roadmap.maintenance.write", legacyRoles = {Roles.ADMIN})
    public void requireMaintenanceWrite() {
        // The starter aspect enforces the permission.
    }
}
