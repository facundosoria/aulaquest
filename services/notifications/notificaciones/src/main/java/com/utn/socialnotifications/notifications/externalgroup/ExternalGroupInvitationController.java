package com.utn.socialnotifications.notifications.externalgroup;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.web.ApiException;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Invitation centre: the student answers the invites of their course groups, and the professor
 * sees the courses whose groups they manage. Editing a group stays in
 * {@link CourseExternalGroupController}, and saving a new invite announces it to the students.
 */
@RestController
@RequestMapping("${app.api.private-path}/external-invitations")
@PreAuthorize("isAuthenticated() and principal.isUser()")
@SuppressWarnings("PMD.CommentSize")
public class ExternalGroupInvitationController {

    /** Invitation use cases. */
    private final ExternalGroupInvitationService invitations;

    /**
     * Creates the controller.
     *
     * @param invitationService invitation use cases.
     */
    public ExternalGroupInvitationController(final ExternalGroupInvitationService invitationService) {
        this.invitations = invitationService;
    }

    /**
     * Invites the caller has not answered, one per course group, newest first.
     *
     * @param principal caller.
     * @return pending invitations.
     */
    @GetMapping
    public List<ExternalInvitationResponse> pending(@AuthenticationPrincipal final GatewayPrincipal principal) {
        return invitations.pending(userId(principal));
    }

    /**
     * Accepts the invite of a course group and returns the link to open.
     *
     * @param principal caller, a student of the course.
     * @param courseId course of the group.
     * @param channel {@code telegram} or {@code discord}.
     * @return the invite to open.
     */
    @PostMapping("/{courseId}/{channel}/accept")
    public ExternalInvitationAcceptedResponse accept(@AuthenticationPrincipal final GatewayPrincipal principal,
                                                     @PathVariable final UUID courseId,
                                                     @PathVariable final String channel) {
        return invitations.accept(userId(principal), courseId, channelOf(channel));
    }

    /**
     * Declines the invite of a course group.
     *
     * @param principal caller, a student of the course.
     * @param courseId course of the group.
     * @param channel {@code telegram} or {@code discord}.
     */
    @PostMapping("/{courseId}/{channel}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decline(@AuthenticationPrincipal final GatewayPrincipal principal,
                        @PathVariable final UUID courseId,
                        @PathVariable final String channel) {
        invitations.decline(userId(principal), courseId, channelOf(channel));
    }

    /**
     * Courses the caller teaches, with the state of their groups.
     *
     * @param principal caller, a professor.
     * @return the active courses, by name.
     */
    @GetMapping("/courses")
    @RequirePermission(value = "notifications.external-group.manage", legacyRoles = {"PROFESSOR", "ADMIN"})
    public List<ManagedCourseResponse> managedCourses(@AuthenticationPrincipal final GatewayPrincipal principal) {
        return invitations.managedCourses(userId(principal));
    }

    private static ExternalGroupChannel channelOf(final String raw) {
        return ExternalGroupChannel.fromPath(raw).orElseThrow(ApiException::externalInvitationNotFound);
    }

    private static UUID userId(final GatewayPrincipal principal) {
        if (principal == null || principal.subjectId() == null) {
            throw ApiException.notAuthenticated();
        }
        try {
            return UUID.fromString(principal.subjectId());
        } catch (IllegalArgumentException exception) {
            throw ApiException.notAuthenticated(exception);
        }
    }
}
