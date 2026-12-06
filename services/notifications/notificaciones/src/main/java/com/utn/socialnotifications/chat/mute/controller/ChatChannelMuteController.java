package com.utn.socialnotifications.chat.mute.controller;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.mute.service.ChatChannelMuteService;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Silencing and reactivating a channel (HU3/17, HU-16).
 *
 * <p>The caller is the gateway header, so nobody can change somebody else's preference, and the
 * call is idempotent: asking for a state the channel already has answers the same as the first
 * time.</p>
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR", "TEACHER"})
@SuppressWarnings("PMD.CommentSize")
public class ChatChannelMuteController {

    /** Mute preferences. */
    private final ChatChannelMuteService muteService;

    /**
     * Creates the controller.
     *
     * @param service mute preferences.
     */
    public ChatChannelMuteController(final ChatChannelMuteService service) {
        this.muteService = service;
    }

    /**
     * Silences or reactivates a channel for the caller.
     *
     * @param channelId channel identifier.
     * @param userId caller, from the gateway header.
     * @param request the wanted state.
     * @return the state the channel ended in.
     */
    @PutMapping(path = {"/channels/{channelId}/mute", "/mutes/{channelId}"})
    public MuteResponse mute(@PathVariable("channelId") final UUID channelId,
                             @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                             @Valid @RequestBody final MuteRequest request) {
        final boolean muted = muteService.change(channelId, userId, request.muted());
        return new MuteResponse(channelId, muted);
    }

    /**
     * Reactivates (unmutes) a channel for the caller (HU-16).
     *
     * @param channelId channel identifier.
     * @param userId caller, from the gateway header.
     */
    @DeleteMapping(path = {"/channels/{channelId}/mute", "/mutes/{channelId}"})
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unmute(@PathVariable("channelId") final UUID channelId,
                       @RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        muteService.change(channelId, userId, false);
    }

    /**
     * Lists the identifiers of channels the caller has silenced (HU-16).
     *
     * @param userId caller, from the gateway header.
     * @return list of muted channel identifiers.
     */
    @GetMapping(path = {"/mutes", "/channels/mutes"})
    public List<UUID> listMuted(@RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        return muteService.listMuted(userId);
    }
}
