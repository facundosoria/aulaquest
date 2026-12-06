package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.live.AgentFeedback;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reports invocations that did not receive a resolution within the configured timeout.
 * Not {@code final}: Spring needs a subclass proxy for {@link Transactional}.
 */
@Component
@Profile("kafka")
@SuppressWarnings({"PMD.CommentSize", "checkstyle:DesignForExtension"})
public class AgentMentionTimeoutJob {

    /** How far back a tick looks, so a restart does not replay the whole table. */
    private static final Duration LOOKBACK = Duration.ofHours(1);

    /** Mentions processed per tick. */
    private static final int BATCH = 100;

    /** Messages. */
    private final ChatMessageRepository messages;

    /** Private feedback. */
    private final ChatDelivery delivery;

    /** Seconds a mention may wait. */
    private final long timeoutSeconds;

    /**
     * Creates the job.
     *
     * @param messageRepository messages.
     * @param chatDelivery private feedback.
     * @param configuredTimeoutSeconds seconds a mention may wait.
     */
    public AgentMentionTimeoutJob(final ChatMessageRepository messageRepository,
                                  final ChatDelivery chatDelivery,
                                  @Value("${app.chat.agent.response-timeout-seconds:60}")
                                  final long configuredTimeoutSeconds) {
        this.messages = messageRepository;
        this.delivery = chatDelivery;
        this.timeoutSeconds = configuredTimeoutSeconds;
    }

    /**
     * Marks expired waits and tells the author once. {@code endAgentWait} returning 1 is the claim:
     * a replica that already resolved, or a late llm event, stays silent.
     */
    @Scheduled(fixedDelayString = "${app.chat.agent.timeout-check-millis:5000}")
    @Transactional
    public void reportExpired() {
        final Instant before = Instant.now().minus(timeoutSeconds, ChronoUnit.SECONDS);
        final Instant since = before.minus(LOOKBACK);
        for (final ChatMessage message : messages.findAwaitedAgentMentions(since, before, BATCH)) {
            if (messages.endAgentWait(message.getInvocationId(), Instant.now()) == 1) {
                delivery.notifyAgentFeedback(message.getAuthorId(),
                        new AgentFeedback("AGENT_UNAVAILABLE", message.getInvocationId(), message.getChannelId(),
                                message.getId(), "TIMEOUT", null));
            }
        }
    }
}
