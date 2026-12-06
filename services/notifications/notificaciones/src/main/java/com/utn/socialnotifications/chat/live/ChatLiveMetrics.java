package com.utn.socialnotifications.chat.live;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import java.util.stream.Stream;
import org.springframework.context.annotation.Lazy;
import org.springframework.messaging.simp.user.SimpSubscription;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.stereotype.Component;

/**
 * Publishes how many WebSocket sessions this replica is holding.
 *
 * <p>Read from Spring's own {@code SimpUserRegistry}, which already tracks every connected session
 * and drops it when the socket closes. Keeping a second count of the same thing is how the two end up
 * disagreeing, and the registry is the one that cannot be wrong.</p>
 *
 * <p>This is the sessions of <b>this</b> replica, which is what a leak shows up in: the requirement
 * of 120 sustained connections is per instance. How many of them are live across replicas is what
 * presence answers, not a metric.</p>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class ChatLiveMetrics implements MeterBinder {

    /** Sessions held by this replica. */
    private static final String SESSIONS_GAUGE = "chat.websocket.sessions";

    /** People connected to this replica. */
    private static final String USERS_GAUGE = "chat.websocket.users";

    /** Subscriptions to a channel broadcast held by this replica. */
    private static final String SUBSCRIPTIONS_GAUGE = "chat.channel.subscriptions";

    /** Channels this replica has at least one subscriber for. */
    private static final String CHANNELS_GAUGE = "chat.channel.subscribed";

    /** Spring's registry of connected users and their sessions. */
    private final SimpUserRegistry userRegistry;

    /**
     * Creates the binder.
     *
     * @param users registry of connected sessions, taken lazily because it is created by the
     *              configuration of the broker this module also configures.
     */
    public ChatLiveMetrics(@Lazy final SimpUserRegistry users) {
        this.userRegistry = users;
    }

    @Override
    public void bindTo(final MeterRegistry registry) {
        Gauge.builder(SESSIONS_GAUGE, userRegistry, ChatLiveMetrics::sessions)
                .description("WebSocket sessions currently held by this replica")
                .register(registry);
        Gauge.builder(USERS_GAUGE, userRegistry, users -> users.getUserCount())
                .description("People currently connected to this replica")
                .register(registry);
        // Subscribers per channel, aggregated instead of one series per channel: a tag carrying a
        // channel id would create a time series per conversation and keep creating them forever.
        // These two answer the same question without that — how much the replica is carrying, and
        // over how many rooms it is spread.
        Gauge.builder(SUBSCRIPTIONS_GAUGE, userRegistry, ChatLiveMetrics::channelSubscriptions)
                .description("Subscriptions to a channel broadcast held by this replica")
                .register(registry);
        Gauge.builder(CHANNELS_GAUGE, userRegistry, ChatLiveMetrics::subscribedChannels)
                .description("Channels this replica has at least one subscriber for")
                .register(registry);
    }

    /**
     * Counts the channel subscriptions of every session.
     *
     * @param users registry of connected sessions.
     * @return how many channel subscriptions this replica holds.
     */
    private static double channelSubscriptions(final SimpUserRegistry users) {
        return channelDestinations(users).count();
    }

    /**
     * Counts the channels this replica would have to deliver to.
     *
     * @param users registry of connected sessions.
     * @return how many distinct channels have a subscriber here.
     */
    private static double subscribedChannels(final SimpUserRegistry users) {
        return channelDestinations(users).distinct().count();
    }

    /**
     * The channel destinations every session of this replica is subscribed to.
     *
     * @param users registry of connected sessions.
     * @return one destination per subscription.
     */
    private static Stream<String> channelDestinations(final SimpUserRegistry users) {
        return users.getUsers().stream()
                .flatMap(user -> user.getSessions().stream())
                .flatMap(session -> session.getSubscriptions().stream())
                .map(SimpSubscription::getDestination)
                .filter(destination -> destination != null && destination.startsWith(ChatDelivery.TOPIC_PREFIX));
    }

    /**
     * Counts the sessions of every connected person.
     *
     * @param users registry of connected sessions.
     * @return how many sessions this replica is holding.
     */
    private static double sessions(final SimpUserRegistry users) {
        return users.getUsers().stream().mapToInt(user -> user.getSessions().size()).sum();
    }
}
