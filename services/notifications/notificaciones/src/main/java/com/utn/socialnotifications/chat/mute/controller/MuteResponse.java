package com.utn.socialnotifications.chat.mute.controller;

import java.util.UUID;

/**
 * State a channel ended in after a mute change.
 *
 * @param channelId channel the preference belongs to.
 * @param muted true while the caller does not want to be notified about it.
 */
public record MuteResponse(UUID channelId, boolean muted) {
}
