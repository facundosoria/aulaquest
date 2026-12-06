package com.utn.socialnotifications.chat.channel;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Administrative entry point of the course room reconciliation (HU3/29, T05).
 *
 * <p>Run it first with {@code dry_run=true}, which is the default so a call made without thinking writes
 * nothing. The {@code ADMIN} role is enforced by method security: a non-admin caller gets 403 and an
 * anonymous one 401.</p>
 */
@RestController
@RequestMapping({ "${app.chat.api-path:/api/notifications/chat}/admin", "/api/chat/admin" })
@SuppressWarnings("PMD.CommentSize")
public class CourseRoomReconciliationController {

    /** The pass itself. */
    private final CourseRoomReconciler reconciler;

    /** Trusted organization context for the person-triggered pass. */
    private final OrganizationResourceGuard organizationGuard;

    /**
     * Creates the controller.
     *
     * @param courseRoomReconciler the pass.
     * @param resourceGuard organization context.
     */
    public CourseRoomReconciliationController(final CourseRoomReconciler courseRoomReconciler,
                                              final OrganizationResourceGuard resourceGuard) {
        this.reconciler = courseRoomReconciler;
        this.organizationGuard = resourceGuard;
    }

    /**
     * Makes sure every active course has its room and that members follow the roster.
     *
     * @param dryRun when true (the default) nothing is written.
     * @return what the pass did.
    */
    @PostMapping("/course-rooms/reconcile")
    @RequirePermission(value = "notifications.course-room.reconcile", legacyRoles = {"ADMIN"})
    public CourseRoomReconciliationReport reconcile(
            @RequestParam(name = "dry_run", defaultValue = "true") final boolean dryRun) {
        return reconciler.reconcile(dryRun, organizationGuard.currentOrganizationId());
    }
}
