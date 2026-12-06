package com.utn.socialnotifications.notifications.externalgroup;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.common.security.GatewayPrincipal;
import com.utn.socialnotifications.common.security.OrganizationResourceGuard;
import com.utn.socialnotifications.common.web.ApiException;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Course group configuration. Members of the course see invites. Its professors edit them.
 */
@RestController
@RequestMapping("${app.api.private-path}/courses/{courseId}/external-groups")
@PreAuthorize("isAuthenticated() and principal.isUser()")
public class CourseExternalGroupController {

    /** Permission that gates the configuration endpoints. The course check comes after. */
    private static final String CONFIGURE_PERMISSION = "notifications.broadcast.write";

    /** Professor role, as the gateway sends it. */
    private static final String PROFESSOR = "PROFESSOR";

    /** Administrator role, as the gateway sends it. */
    private static final String ADMIN = "ADMIN";

    /** Gestor role: develop let gestores configure course groups too. */
    private static final String GESTOR = "GESTOR";

    /** Course group use cases. */
    private final CourseExternalGroupService service;

    /** Course membership checks. */
    private final CourseGroupAccess access;

    /** Guards course-owned data against cross-organization access. */
    private final OrganizationResourceGuard organizationGuard;

    /**
     * Creates the controller.
     *
     * @param groupService course group use cases.
     * @param courseAccess course membership checks.
     */
    public CourseExternalGroupController(final CourseExternalGroupService groupService,
                                         final CourseGroupAccess courseAccess) {
        this(groupService, courseAccess, new OrganizationResourceGuard());
    }

    /**
     * Creates the controller with organization-aware resource checks.
     *
     * @param groupService course group use cases.
     * @param courseAccess course membership checks.
     * @param resourceGuard organization resource guard.
     */
    @Autowired
    public CourseExternalGroupController(final CourseExternalGroupService groupService,
                                         final CourseGroupAccess courseAccess,
                                         final OrganizationResourceGuard resourceGuard) {
        this.service = groupService;
        this.access = courseAccess;
        this.organizationGuard = resourceGuard;
    }

    /**
     * Returns the invites for a course.
     *
     * @param courseId course identifier.
     * @param principal caller. The course id is not taken from the body.
     * @param authentication caller authorities.
     * @return invites and ready flags.
     */
    @GetMapping
    public ExternalGroupView view(@PathVariable final UUID courseId,
                                  @AuthenticationPrincipal final GatewayPrincipal principal,
                                  final Authentication authentication) {
        organizationGuard.requireCourse(courseId);
        access.requireMember(courseId, resolveUserId(principal), authentication);
        return service.view(courseId);
    }

    /**
     * Replaces the invites and the Discord webhook.
     *
     * @param courseId course identifier.
     * @param principal professor identity.
     * @param authentication caller authorities.
     * @param request fields to change. Null keeps the current value.
     * @return the public view.
     */
    @PutMapping
    @RequirePermission(value = CONFIGURE_PERMISSION, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    public ExternalGroupView update(@PathVariable final UUID courseId,
                                    @AuthenticationPrincipal final GatewayPrincipal principal,
                                    final Authentication authentication,
                                    @RequestBody final UpdateExternalGroupRequest request) {
        UUID userId = professorOf(courseId, principal, authentication);
        UpdateExternalGroupRequest body = request == null
                ? new UpdateExternalGroupRequest(null, null) : request;
        return service.update(courseId, userId, body);
    }

    /**
     * Issues a one-time link that adds the bot to a Telegram group.
     *
     * @param courseId course the group will be attached to.
     * @param principal professor identity.
     * @param authentication caller authorities.
     * @return the startgroup link and its expiry.
     */
    @PostMapping("/telegram/bind-code")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = CONFIGURE_PERMISSION, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    public TelegramBindCodeResponse bindCode(@PathVariable final UUID courseId,
                                             @AuthenticationPrincipal final GatewayPrincipal principal,
                                             final Authentication authentication) {
        return service.issueBindCode(courseId, professorOf(courseId, principal, authentication));
    }

    /**
     * Issues a one-time link that adds the faculty Discord bot to a server.
     *
     * @param courseId course the guild will be attached to.
     * @param principal professor identity.
     * @param authentication caller authorities.
     * @return the authorize URL and its expiry.
     */
    @PostMapping("/discord/invite")
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(value = CONFIGURE_PERMISSION, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    public DiscordBotInviteResponse discordInvite(@PathVariable final UUID courseId,
                                                  @AuthenticationPrincipal final GatewayPrincipal principal,
                                                  final Authentication authentication) {
        return service.issueDiscordInvite(courseId, professorOf(courseId, principal, authentication));
    }

    /**
     * Stores the guild Discord returned after the professor invited the bot.
     *
     * @param courseId course identifier.
     * @param principal professor identity.
     * @param authentication caller authorities.
     * @param request state and guild id.
     * @return the public view.
     */
    @PutMapping("/discord/callback")
    @RequirePermission(value = CONFIGURE_PERMISSION, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    public ExternalGroupView discordCallback(@PathVariable final UUID courseId,
                                             @AuthenticationPrincipal final GatewayPrincipal principal,
                                             final Authentication authentication,
                                             @RequestBody final DiscordBotCallbackRequest request) {
        return service.confirmDiscordInvite(courseId, professorOf(courseId, principal, authentication), request);
    }

    /**
     * Lists text channels in the guild the faculty bot already joined.
     *
     * @param courseId course identifier.
     * @param principal professor identity.
     * @param authentication caller authorities.
     * @return text and announcement channels.
     */
    @GetMapping("/discord/channels")
    @RequirePermission(value = CONFIGURE_PERMISSION, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    public DiscordGuildChannelsResponse discordChannels(@PathVariable final UUID courseId,
                                                        @AuthenticationPrincipal final GatewayPrincipal principal,
                                                        final Authentication authentication) {
        professorOf(courseId, principal, authentication);
        return service.listDiscordChannels(courseId);
    }

    /**
     * Pauses the course groups. Nothing is deleted.
     *
     * @param courseId course identifier.
     * @param principal professor identity.
     * @param authentication caller authorities.
     * @return the updated external group view.
     */
    @PostMapping("/close")
    @RequirePermission(value = CONFIGURE_PERMISSION, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    public ExternalGroupView closeCampaign(@PathVariable final UUID courseId,
                                           @AuthenticationPrincipal final GatewayPrincipal principal,
                                           final Authentication authentication) {
        return service.closeCampaign(courseId, professorOf(courseId, principal, authentication));
    }

    /**
     * Undoes a pause with the same group and webhook.
     *
     * @param courseId course identifier.
     * @param principal professor identity.
     * @param authentication caller authorities.
     * @return the updated external group view.
     */
    @PostMapping("/reopen")
    @RequirePermission(value = CONFIGURE_PERMISSION, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    public ExternalGroupView reopenCampaign(@PathVariable final UUID courseId,
                                            @AuthenticationPrincipal final GatewayPrincipal principal,
                                            final Authentication authentication) {
        return service.reopenCampaign(courseId, professorOf(courseId, principal, authentication));
    }

    /**
     * Says goodbye in the groups and deletes the course configuration.
     *
     * @param courseId course identifier.
     * @param principal professor identity.
     * @param authentication caller authorities.
     * @return the empty view.
     */
    @DeleteMapping
    @RequirePermission(value = CONFIGURE_PERMISSION, legacyRoles = {PROFESSOR, ADMIN, GESTOR})
    public ExternalGroupView purge(@PathVariable final UUID courseId,
                                   @AuthenticationPrincipal final GatewayPrincipal principal,
                                   final Authentication authentication) {
        return service.purge(courseId, professorOf(courseId, principal, authentication));
    }

    private UUID professorOf(final UUID courseId, final GatewayPrincipal principal,
                             final Authentication authentication) {
        organizationGuard.requireCourse(courseId);
        UUID userId = resolveUserId(principal);
        access.requireProfessor(courseId, userId, authentication);
        return userId;
    }

    private UUID resolveUserId(final GatewayPrincipal principal) {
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
