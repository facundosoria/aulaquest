package com.utn.socialnotifications.notifications.externalgroup;

/**
 * One text or announcement channel the faculty bot can see.
 *
 * @param id Discord channel snowflake.
 * @param name channel name without the leading #.
 * @param type Discord channel type (0 text, 5 announcement).
 */
public record DiscordGuildChannelView(String id, String name, int type) {
}
