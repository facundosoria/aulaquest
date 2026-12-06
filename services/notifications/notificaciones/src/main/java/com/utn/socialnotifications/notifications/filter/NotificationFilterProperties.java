package com.utn.socialnotifications.notifications.filter;

import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings of the bell filter.
 *
 * @param timeZone zone used to turn a calendar day ({@code from}, {@code to}, a date typed in the
 *                 search) into an instant range. Defaults to Buenos Aires, where every user is.
 */
@ConfigurationProperties(prefix = "app.notifications.filter")
@SuppressWarnings("PMD.CommentSize")
public record NotificationFilterProperties(@DefaultValue("America/Argentina/Buenos_Aires") ZoneId timeZone) {
}
