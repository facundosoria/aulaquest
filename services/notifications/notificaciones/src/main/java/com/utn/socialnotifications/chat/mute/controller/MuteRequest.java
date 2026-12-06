package com.utn.socialnotifications.chat.mute.controller;

import jakarta.validation.constraints.NotNull;

/**
 * Body of a mute change: the wanted state and nothing else.
 *
 * @param muted true to stop being notified about the channel. Boxed
 *     so an omitted field is a 400, not a silent reactivation.
 */
public record MuteRequest(@NotNull Boolean muted) {
}
