package com.utn.socialnotifications.chat.message;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.live.AgentFeedback;
import com.utn.socialnotifications.chat.live.ChatDelivery;
import com.utn.socialnotifications.chat.model.AuthorType;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consumes asynchronous agent resolutions from {@code llm.events}. Not {@code final}: Spring needs a
 * subclass proxy for {@link Transactional}.
 *
 * <p>Uses its own consumer group: the moderation listener on the same topic must keep receiving every
 * event, and idempotency is owned by the durable {@code agent_resolved_at} claim, not by the shared
 * {@code processed_events} table.</p>
 */
@Component
@Profile("kafka")
@SuppressWarnings({"PMD.CommentSize", "PMD.CyclomaticComplexity", "checkstyle:DesignForExtension"})
public class AgentMentionResolvedListener {

    /** Only this producer may post a course-channel answer as the agent. */
    static final String LLM_PRODUCER = "tema-07-llm-service";

    /** JSON reader. */
    private final ObjectMapper mapper;

    /** Mentions and generated answers. */
    private final ChatMessageRepository messages;

    /** Persists the generated answer through the send path. */
    private final SendMessageUseCase sendMessages;

    /** Private feedback to the author. */
    private final ChatDelivery delivery;

    /**
     * Creates the listener.
     *
     * @param objectMapper JSON reader.
     * @param messageRepository mentions and generated answers.
     * @param sendMessageUseCase send path for the generated answer.
     * @param chatDelivery private feedback.
     */
    public AgentMentionResolvedListener(final ObjectMapper objectMapper,
                                        final ChatMessageRepository messageRepository,
                                        final SendMessageUseCase sendMessageUseCase,
                                        final ChatDelivery chatDelivery) {
        this.mapper = objectMapper;
        this.messages = messageRepository;
        this.sendMessages = sendMessageUseCase;
        this.delivery = chatDelivery;
    }

    /**
     * Applies one {@code AGENT_MENTION_RESOLVED} event.
     *
     * @param raw JSON envelope.
     */
    @KafkaListener(topics = "${app.kafka.topics.llm-events:llm.events}",
            groupId = "${app.kafka.consumer.agent-group-id:tema-11-chat-agent}")
    @Transactional
    public void onEvent(final String raw) {
        try {
            final JsonNode root = mapper.readTree(raw);
            if (!"AGENT_MENTION_RESOLVED".equals(text(root, "event_type", "eventType"))
                    || !LLM_PRODUCER.equals(text(root, "producer"))
                    || !"CHAT".equalsIgnoreCase(text(root, "source", "payload.source"))) {
                return;
            }
            final JsonNode payload = root.has("payload") ? root.get("payload") : root;
            final UUID requestId = uuid(payload, "request_id", "requestId");
            if (requestId == null) {
                return;
            }
            messages.findFirstByInvocationIdAndAuthorType(requestId, AuthorType.USER).ifPresent(original -> {
                final int claimed = messages.endAgentWait(requestId, Instant.now());
                final String status = text(payload, "status");
                if ("ANSWERED".equals(status) || "NO_SOURCE".equals(status)) {
                    if (messages.findFirstByInvocationIdAndAuthorType(requestId, AuthorType.AGENT).isPresent()) {
                        return;
                    }
                    sendMessages.postAgentReply(original.getChannelId(), original.getId(), requestId,
                            text(payload, "reply_text", "replyText"), citations(payload, status));
                } else if (claimed == 1) {
                    delivery.notifyAgentFeedback(original.getAuthorId(),
                            new AgentFeedback("AGENT_UNAVAILABLE", requestId, original.getChannelId(), original.getId(),
                                    normalizeReason(status), integer(payload, "retry_after_seconds", "retryAfterSeconds")));
                }
            });
        } catch (Exception ex) {
            throw new IllegalStateException("Invalid AGENT_MENTION_RESOLVED event", ex);
        }
    }

    private List<AgentMentionResolvedPayload.AgentCitation> citations(final JsonNode payload, final String status) {
        if (!"ANSWERED".equals(status) || !payload.has("citations")) {
            return List.of();
        }
        try {
            return mapper.convertValue(payload.get("citations"),
                    mapper.getTypeFactory().constructCollectionType(List.class,
                            AgentMentionResolvedPayload.AgentCitation.class));
        } catch (IllegalArgumentException ex) {
            return List.of();
        }
    }

    private static String text(final JsonNode node, final String... paths) {
        for (String path : paths) {
            JsonNode current = node;
            for (String part : path.split("\\.")) {
                current = current == null ? null : current.get(part);
            }
            if (current != null && !current.isNull() && !current.asText().isBlank()) {
                return current.asText();
            }
        }
        return null;
    }

    private static UUID uuid(final JsonNode node, final String... names) {
        String value = text(node, names);
        try {
            return value == null ? null : UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static Integer integer(final JsonNode node, final String... names) {
        String value = text(node, names);
        try {
            return value == null ? null : Integer.valueOf(value);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static String normalizeReason(final String status) {
        return switch (status == null ? "" : status.toUpperCase(Locale.ROOT)) {
            case "BLOCKED", "DISCARDED", "QUOTA_EXCEEDED", "LOOP_SUSPECTED", "TIMEOUT", "FAILED" -> status;
            default -> "FAILED";
        };
    }
}
