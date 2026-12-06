package com.utn.socialnotifications.notifications.externalgroup;

import com.utn.socialnotifications.common.text.TextLimiter;
import com.utn.socialnotifications.notifications.channels.ChannelPost;
import com.utn.socialnotifications.notifications.channels.discord.DiscordChannel;
import com.utn.socialnotifications.notifications.channels.telegram.TelegramChannel;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Publishes one professor message to the course group. One post per channel.
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class ExternalGroupBroadcaster {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ExternalGroupBroadcaster.class);

    /** Discord content limit. Telegram accepts more, so this fits both. */
    private static final int TEXT_LIMIT = 2000;

    /** Posts tried after the first 429, inside this call. */
    private static final int RETRIES = 2;

    /** Longest pause honored inside the listener thread. */
    static final long MAX_WAIT_MILLIS = 5000L;

    /** Course configuration. */
    private final CourseExternalGroupRepository groups;

    /** Drops a Telegram group that returned 403. */
    private final CourseExternalGroupService groupService;

    /** Per-channel accept marks that survive a retry. */
    private final ExternalBroadcastLedger ledger;

    /** Telegram group posts. */
    private final TelegramChannel telegram;

    /** Discord channel posts. */
    private final DiscordChannel discord;

    /** Pause between 429 retries. Tests pass a no-op. */
    private final DeliveryPause pause;

    /**
     * Creates the broadcaster. A 429 waits on this thread, capped at five seconds.
     *
     * @param groupRepository course rows.
     * @param courseGroups course group use cases.
     * @param broadcastLedger accepted channels.
     * @param telegramChannel Telegram sender.
     * @param discordChannel Discord sender.
     */
    @Autowired
    public ExternalGroupBroadcaster(final CourseExternalGroupRepository groupRepository,
                                    final CourseExternalGroupService courseGroups,
                                    final ExternalBroadcastLedger broadcastLedger,
                                    final TelegramChannel telegramChannel,
                                    final DiscordChannel discordChannel) {
        this(groupRepository, courseGroups, broadcastLedger, telegramChannel, discordChannel,
                ExternalGroupBroadcaster::sleep);
    }

    /**
     * Creates the broadcaster with a caller-supplied pause.
     *
     * @param groupRepository course rows.
     * @param courseGroups course group use cases.
     * @param broadcastLedger accepted channels.
     * @param telegramChannel Telegram sender.
     * @param discordChannel Discord sender.
     * @param deliveryPause pause used after HTTP 429.
     */
    ExternalGroupBroadcaster(final CourseExternalGroupRepository groupRepository,
                             final CourseExternalGroupService courseGroups,
                             final ExternalBroadcastLedger broadcastLedger,
                             final TelegramChannel telegramChannel,
                             final DiscordChannel discordChannel,
                             final DeliveryPause deliveryPause) {
        this.groups = groupRepository;
        this.groupService = courseGroups;
        this.ledger = broadcastLedger;
        this.telegram = telegramChannel;
        this.discord = discordChannel;
        this.pause = deliveryPause;
    }

    /**
     * Sends the text once to each requested channel that is configured.
     *
     * @param eventId bus event, used so a retry does not post a channel twice.
     * @param courseId course identifier.
     * @param body professor message.
     * @param sendTelegram true when the message mentioned telegram.
     * @param sendDiscord true when the message mentioned discord.
     * @return true when every requested channel is settled.
     */
    public boolean publish(final UUID eventId, final UUID courseId, final String body,
                           final boolean sendTelegram, final boolean sendDiscord) {
        if (courseId == null || body == null || body.isBlank()) {
            return true;
        }
        CourseExternalGroup group = groups.findById(courseId).orElse(null);
        if (group == null || "CLOSED".equalsIgnoreCase(group.getStatus())) {
            return true;
        }
        String text = TextLimiter.truncate(body, TEXT_LIMIT);
        boolean pending = false;
        if (sendTelegram) {
            pending |= !settle(eventId, CourseExternalBroadcast.TELEGRAM, group.isTelegramReady(),
                    () -> group.getTelegramThreadId() != null
                            ? telegram.send(group.getTelegramChatId(), text, group.getTelegramThreadId())
                            : telegram.send(group.getTelegramChatId(), text),
                    () -> groupService.releaseTelegram(courseId));
        }
        if (sendDiscord) {
            pending |= !settle(eventId, CourseExternalBroadcast.DISCORD, group.isDiscordReady(),
                    () -> discord.sendToChannel(group.getDiscordChannelId(), text),
                    ExternalGroupBroadcaster::keepDiscord);
        }
        return !pending;
    }

    private boolean settle(final UUID eventId, final String consumer, final boolean ready,
                           final Supplier<ChannelPost> call, final Runnable onBlocked) {
        if (ledger.marked(eventId, consumer)) {
            return true;
        }
        if (!ready) {
            return true;
        }
        ChannelPost result = attempt(call);
        if (result.kind() == ChannelPost.Kind.DELIVERED) {
            ledger.mark(eventId, consumer);
            return true;
        }
        if (result.kind() == ChannelPost.Kind.BLOCKED) {
            onBlocked.run();
            ledger.mark(eventId, consumer);
            return true;
        }
        return false;
    }

    private ChannelPost attempt(final Supplier<ChannelPost> call) {
        ChannelPost result = ChannelPost.failed();
        for (int tried = 0; tried <= RETRIES; tried++) {
            try {
                result = call.get();
            } catch (RuntimeException ex) {
                LOGGER.warn("External group post failed. cause={}", ex.getClass().getSimpleName());
                return ChannelPost.failed();
            }
            if (result == null) {
                return ChannelPost.failed();
            }
            if (result.kind() != ChannelPost.Kind.RETRY || tried == RETRIES) {
                return result;
            }
            pause.forMillis(Math.min(Math.max(result.waitMillis(), 0L), MAX_WAIT_MILLIS));
        }
        return result;
    }

    private static void keepDiscord() {
        LOGGER.debug("Discord destination left unchanged after a refused post");
    }

    /**
     * Pauses the worker thread between rate-limited delivery attempts.
     * Note: This runs exclusively inside dedicated asynchronous Kafka consumer worker threads
     * (ExternalGroupListener), not in servlet request processing threads. It is therefore
     * outside the scope of servlet thread pool starvation mitigation under RES-02.
     *
     * @param millis pause length in milliseconds.
     */
    private static void sleep(final long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("External delivery pause was interrupted", ex);
        }
    }

    /**
     * Waits between two attempts after HTTP 429.
     */
    @FunctionalInterface
    interface DeliveryPause {

        /**
         * Pauses the current attempt.
         *
         * @param millis pause length.
         */
        void forMillis(long millis);
    }
}
