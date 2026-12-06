package com.utn.socialnotifications.notifications.externalgroup;

import java.util.List;

/**
 * Text channels the faculty bot can see in the course guild.
 *
 * @param channels text and announcement channels.
 */
public record DiscordGuildChannelsResponse(List<DiscordGuildChannelView> channels) {
}
