package com.utn.socialnotifications.chat.moderation.listener;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.moderation.cache.ApprovedMessageCacheService;
import com.utn.socialnotifications.chat.moderation.cache.ApprovedMessageCacheServiceImpl;
import com.utn.socialnotifications.chat.moderation.service.LexicalFilterService;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Kafka listener that consumes {@code DICTIONARY_UPDATED} events and
 * triggers in-memory dictionary reload and cache invalidation.
 */
@Component
@Profile("kafka")
@SuppressWarnings("PMD.CommentSize")
public final class ModerationDictionaryEventListener {

    /** Expected event type constant for dictionary updates. */
    public static final String DICTIONARY_UPDATED_EVENT_TYPE = "DICTIONARY_UPDATED";

    /** Backoffice event type currently published with a dash. */
    private static final String DICTIONARY_UPDATED_DASH_EVENT_TYPE = "DICTIONARY-UPDATED";

    /** Logger instance. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ModerationDictionaryEventListener.class);

    /** Lexical filter service instance. */
    private final LexicalFilterService lexicalFilterService;

    /** Approved message cache service instance. */
    private final ApprovedMessageCacheService cacheService;

    /** Jackson object mapper for event deserialization. */
    private final ObjectMapper objectMapper;

    /**
     * Constructs the listener with required dependencies.
     *
     * @param filterService lexical filter service.
     * @param appCacheService approved message cache service.
     * @param mapper Jackson object mapper.
     */
    @Autowired
    public ModerationDictionaryEventListener(final LexicalFilterService filterService,
                                             final ApprovedMessageCacheService appCacheService,
                                             final ObjectMapper mapper) {
        this.lexicalFilterService = Objects.requireNonNull(filterService, "filterService must not be null");
        this.cacheService = Objects.requireNonNull(appCacheService, "appCacheService must not be null");
        this.objectMapper = Objects.requireNonNull(mapper, "mapper must not be null");
    }

    /**
     * Backward-compatible constructor for tests without cache service.
     *
     * @param filterService lexical filter service.
     * @param mapper Jackson object mapper.
     */
    public ModerationDictionaryEventListener(final LexicalFilterService filterService,
                                             final ObjectMapper mapper) {
        this(filterService, new ApprovedMessageCacheServiceImpl(), mapper);
    }

    /**
     * Consumes messages from the chat-events Kafka topic.
     *
     * @param rawPayload raw JSON payload from Kafka.
     */
    @KafkaListener(topics = "${app.kafka.topics.chat-events:chat.events}",
            groupId = "tema-11-chat-dictionary-${HOSTNAME:local}")
    public void onChatEvent(final String rawPayload) {
        if (rawPayload == null || rawPayload.isBlank()) {
            return;
        }

        try {
            final JsonNode rootNode = objectMapper.readTree(rawPayload);
            final JsonNode eventTypeNode = rootNode.get("event_type");

            if (eventTypeNode == null || !isDictionaryUpdated(eventTypeNode.asText())) {
                return;
            }

            LOGGER.info("Received {} event. Rebuilding in-memory Aho-Corasick automaton...",
                    DICTIONARY_UPDATED_EVENT_TYPE);
            lexicalFilterService.reloadDictionary();
            cacheService.invalidateAll();
            LOGGER.info("In-memory Aho-Corasick automaton successfully rebuilt and approved cache invalidated.");

        } catch (final JsonProcessingException e) {
            LOGGER.warn("Failed to parse Kafka chat event payload: {}", e.getMessage());
        }
    }

    private static boolean isDictionaryUpdated(final String eventType) {
        return DICTIONARY_UPDATED_EVENT_TYPE.equalsIgnoreCase(eventType)
                || DICTIONARY_UPDATED_DASH_EVENT_TYPE.equalsIgnoreCase(eventType);
    }
}
