package com.utn.socialnotifications.chat.websocket;

import com.utn.socialnotifications.chat.live.ChatPresence;
import com.utn.socialnotifications.chat.live.ChatPresenceHeartbeatDecorator;
import com.utn.socialnotifications.chat.live.ChatPresenceInterceptor;
import com.utn.socialnotifications.chat.live.ChatUserPresence;
import com.utn.socialnotifications.chat.live.SessionDeliveryDeduplicator;
import java.security.Principal;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.annotation.Order;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

/**
 * STOMP transport of the chat module: the endpoint, the destinations of the canon, and who may
 * subscribe to what.
 *
 * <p>The endpoint is derived from the module's API prefix, never written as a literal, so it lands
 * on {@code /api/notifications/chat/ws}. The canon's {@code /ws/chat} is unreachable from a browser: nginx only
 * forwards {@code /api/}, and the gateway routes {@code /api/{name}/**} without rewriting the
 * path.</p>
 *
 * <p>The broker is the in-memory one. It only ever reaches the sessions of the replica it runs in,
 * which is enough for one instance and not enough for CA4; the fan-out that bridges replicas is
 * HU3/14 T03 and plugs in beside it, without changing anything here.</p>
 */
@Configuration(proxyBeanMethods = false)
@Order(1)
@SuppressWarnings("PMD.CommentSize")
public final class ChatWebSocketConfig implements WebSocketMessageBrokerConfigurer {

    /** Broadcast and private-queue prefixes the simple broker serves. */
    private static final String[] BROKER_PREFIXES = {"/topic", "/queue"};

    /** Prefix of a frame addressed to the application rather than to the broker. */
    private static final String APPLICATION_PREFIX = "/app";

    /** Prefix Spring resolves against the session's own principal. */
    private static final String USER_PREFIX = "/user";

    /** Heartbeat of the broker, in milliseconds, in both directions. */
    private static final long HEARTBEAT_MILLIS = 25_000L;

    /** Largest frame a client may send, in bytes. */
    private static final int FRAME_LIMIT_BYTES = 64 * 1024;

    /** How much undelivered data one session may hold, in bytes. */
    private static final int SEND_BUFFER_LIMIT_BYTES = 512 * 1024;

    /** How long a single send may block before the session is closed, in milliseconds. */
    private static final int SEND_TIME_LIMIT_MILLIS = 10_000;

    /** Gateway identity of the upgrade. */
    private final GatewayHandshakeInterceptor handshakeInterceptor;

    /** Membership check of a channel subscription. */
    private final ChannelSubscriptionInterceptor subscriptionInterceptor;

    /** Presence renewal out of the frames a session already sends. */
    private final ChatPresenceInterceptor presenceInterceptor;

    /** Drops a message a session was already given. */
    private final SessionDeliveryDeduplicator deliveryDeduplicator;

    /** Renews presence when a heartbeat arrives. */
    private final ChatPresence chatPresence;

    /** Global presence, renewed by the same heartbeat. */
    private final ChatUserPresence chatUserPresence;

    /** STOMP endpoint path. */
    private final String endpoint;

    /** Browser origins allowed to open the socket, as Spring origin patterns. */
    private final String[] allowedOriginPatterns;

    /**
     * Scheduler the broker needs to send heartbeats. Injected lazily, by the pattern the Spring
     * reference uses: the bean comes from the configuration that enabling the message broker brings
     * in, which is also the one this configurer feeds.
     */
    private TaskScheduler heartbeatScheduler;

    /**
     * Creates the transport configuration.
     *
     * @param handshake gateway identity interceptor.
     * @param subscriptions channel membership interceptor.
     * @param presence presence renewal interceptor.
     * @param deduplicator drops a message a session was already given.
     * @param presenceLayer per-channel presence renewed by a heartbeat.
     * @param userPresenceLayer global presence renewed by the same heartbeat.
     * @param privatePath the module's private API prefix, the same one the controllers hang from.
     * @param originPatterns comma-separated origin patterns allowed to open the socket; {@code *} allows any.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatWebSocketConfig(final GatewayHandshakeInterceptor handshake,
                               final ChannelSubscriptionInterceptor subscriptions,
                               final ChatPresenceInterceptor presence,
                               final SessionDeliveryDeduplicator deduplicator,
                               final ChatPresence presenceLayer,
                               final ChatUserPresence userPresenceLayer,
                               @Value("${app.chat.api-path:/api/notifications/chat}") final String privatePath,
                               @Value("${app.chat.websocket.allowed-origin-patterns:*}")
                               final String... originPatterns) {
        this.allowedOriginPatterns = originPatterns.clone();
        this.handshakeInterceptor = handshake;
        this.subscriptionInterceptor = subscriptions;
        this.presenceInterceptor = presence;
        this.deliveryDeduplicator = deduplicator;
        this.chatPresence = presenceLayer;
        this.chatUserPresence = userPresenceLayer;
        this.endpoint = privatePath + "/ws";
    }

    @Override
    public void configureMessageBroker(final MessageBrokerRegistry registry) {
        // The outbound channel uses a thread pool, so without this two messages of the same channel
        // can reach a session out of order. The story fixes that order (HU3/1, T09), and the broker
        // is asked to keep it.
        registry.setPreservePublishOrder(true);
        registry.enableSimpleBroker(BROKER_PREFIXES)
                .setHeartbeatValue(new long[] {HEARTBEAT_MILLIS, HEARTBEAT_MILLIS})
                .setTaskScheduler(heartbeatScheduler);
        registry.setApplicationDestinationPrefixes(APPLICATION_PREFIX);
        registry.setUserDestinationPrefix(USER_PREFIX);
    }

    @Override
    public void registerStompEndpoints(final StompEndpointRegistry registry) {
        final GatewayPrincipalHandshakeHandler handler = new GatewayPrincipalHandshakeHandler();
        // Registered twice on purpose. withSockJS() moves the native transport to
        // {endpoint}/websocket, so a client speaking plain WebSocket would stop finding the path the
        // canon publishes; the first registration is what keeps /api/notifications/chat/ws itself working.
        // The gateway rewrites Host to the Eureka instance, so the default same-origin check
        // rejects the browser Origin and the socket never opens. Identity still comes from the gateway.
        // So the origin list is configuration, not code: a deployment names the sites that serve the
        // front (app.chat.websocket.allowed-origin-patterns) and any other page is refused, instead of
        // every site on the web being able to open a socket with the visitor's cookie.
        registry.addEndpoint(endpoint)
                .setHandshakeHandler(handler)
                .addInterceptors(handshakeInterceptor, new PlainUpgradeInterceptor())
                .setAllowedOriginPatterns(allowedOriginPatterns);
        registry.addEndpoint(endpoint)
                .setHandshakeHandler(handler)
                .addInterceptors(handshakeInterceptor)
                .setAllowedOriginPatterns(allowedOriginPatterns)
                .withSockJS();
    }

    @Override
    public void configureWebSocketTransport(final WebSocketTransportRegistration registration) {
        // The 64 KB frame is the transport budget and the 4 KB body limit of HU3/7 is the message
        // one: the two coexist, and a frame past this is refused before it is assembled. The buffer
        // and time limits are what close a session that stopped reading instead of letting the
        // server hold its backlog, which is the socket-level DoS the story asks to mitigate.
        registration.setMessageSizeLimit(FRAME_LIMIT_BYTES)
                .setSendBufferSizeLimit(SEND_BUFFER_LIMIT_BYTES)
                .setSendTimeLimit(SEND_TIME_LIMIT_MILLIS)
                .addDecoratorFactory(handler -> new ChatPresenceHeartbeatDecorator(handler, chatPresence, chatUserPresence));
    }

    @Override
    public void configureClientInboundChannel(final ChannelRegistration registration) {
        // A SEND aimed at the broker is refused first: it would be broadcast without passing the send path.
        // Order matters: a subscription the membership check refuses never reaches the presence one,
        // so a refused client is never reported as being in the room.
        registration.interceptors(new ClientSendDestinationInterceptor(), subscriptionInterceptor, presenceInterceptor);
    }

    @Override
    public void configureClientOutboundChannel(final ChannelRegistration registration) {
        registration.interceptors(deliveryDeduplicator);
    }

    /**
     * Takes the scheduler the broker sends its heartbeats with.
     *
     * @param taskScheduler the broker scheduler, resolved lazily to avoid a cycle.
     */
    @Autowired
    public void setHeartbeatScheduler(@Lazy final TaskScheduler taskScheduler) {
        this.heartbeatScheduler = taskScheduler;
    }

    /**
     * Turns the user id the handshake resolved into the principal Spring routes user destinations
     * with, so {@code /user/queue/messages} reaches exactly the sessions of that person.
     */
    private static final class GatewayPrincipalHandshakeHandler extends DefaultHandshakeHandler {

        @Override
        protected Principal determineUser(final ServerHttpRequest request,
                                          final WebSocketHandler wsHandler,
                                          final Map<String, Object> attributes) {
            final Object userId = attributes.get(GatewayHandshakeInterceptor.USER_ID_ATTRIBUTE);
            return userId instanceof String name ? () -> name : null;
        }
    }
}
