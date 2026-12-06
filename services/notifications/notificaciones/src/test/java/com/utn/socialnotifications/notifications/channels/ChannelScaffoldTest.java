package com.utn.socialnotifications.notifications.channels;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import com.utn.socialnotifications.notifications.NotificationFixtures;
import com.utn.socialnotifications.notifications.channels.discord.DiscordChannel;
import com.utn.socialnotifications.notifications.channels.inapp.InAppChannel;
import com.utn.socialnotifications.notifications.channels.telegram.TelegramChannel;
import com.utn.socialnotifications.notifications.model.Notification;
import com.utn.socialnotifications.notifications.model.NotificationContent;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChannelScaffoldTest {

    @Test
    void scaffoldChannelsAcceptCallsWithoutThrowing() {
        InAppChannel inAppChannel = new InAppChannel();
        DiscordChannel discord = new DiscordChannel();
        TelegramChannel telegram = new TelegramChannel();
        Notification notification = NotificationFixtures.notification(UUID.randomUUID(), UUID.randomUUID(),
                "CHALLENGE_RESOLVED", UUID.randomUUID(),
                new NotificationContent("CHALLENGE_RESOLVED", "{}", "{}"), false, Instant.now());

        assertDoesNotThrow(() -> inAppChannel.send(notification));
        assertDoesNotThrow(() -> discord.sendToChannel("222222222222222222", "body"));
        assertDoesNotThrow(() -> telegram.send("telegram-destination", "body"));
    }
}