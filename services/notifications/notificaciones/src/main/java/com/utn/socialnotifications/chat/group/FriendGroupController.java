package com.utn.socialnotifications.chat.group;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP API for social groups of friends.
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}/groups")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR", "TEACHER"})
@SuppressWarnings("PMD.CommentSize")
public class FriendGroupController {

    /** Group use cases. */
    private final FriendGroupService service;

    /**
     * Creates the controller.
     *
     * @param groupService group use cases.
     */
    public FriendGroupController(final FriendGroupService groupService) {
        this.service = groupService;
    }

    /**
     * Creates a group with the caller and invites the named people (HU-06 T03).
     *
     * @param userId caller.
     * @param request title and people to invite.
     * @return the new room, with the caller alone until somebody accepts.
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ConversationResponse create(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                       @Valid @RequestBody final CreateFriendGroupRequest request) {
        return service.create(userId, request);
    }

    /**
     * Invites people to a group the caller already belongs to.
     *
     * @param userId caller.
     * @param channelId group.
     * @param request people to invite.
     * @return the room.
     */
    @PostMapping("/{channelId}/members")
    public ConversationResponse addMembers(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                           @PathVariable("channelId") final UUID channelId,
                                           @Valid @RequestBody final AddFriendGroupMembersRequest request) {
        return service.addMembers(userId, channelId, request);
    }

    /**
     * Removes the caller from a group.
     *
     * @param userId caller.
     * @param channelId group.
     */
    @DeleteMapping("/{channelId}/members/me")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leave(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                      @PathVariable("channelId") final UUID channelId) {
        service.leave(userId, channelId);
    }

    /**
     * Lists the invitations waiting for the caller, newest first.
     *
     * @param userId caller.
     * @return the pending invitations.
     */
    @GetMapping("/invitations")
    public List<GroupInvitationResponse> invitations(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        return service.pendingInvitations(userId);
    }

    /**
     * Accepts an invitation: the caller joins the group.
     *
     * @param userId caller.
     * @param invitationId invitation.
     * @return the room the caller joined.
     */
    @PostMapping("/invitations/{invitationId}/accept")
    public ConversationResponse accept(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                       @PathVariable("invitationId") final UUID invitationId) {
        return service.accept(userId, invitationId);
    }

    /**
     * Declines an invitation. Nobody is told.
     *
     * @param userId caller.
     * @param invitationId invitation.
     */
    @PostMapping("/invitations/{invitationId}/decline")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void decline(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                        @PathVariable("invitationId") final UUID invitationId) {
        service.decline(userId, invitationId);
    }
}
