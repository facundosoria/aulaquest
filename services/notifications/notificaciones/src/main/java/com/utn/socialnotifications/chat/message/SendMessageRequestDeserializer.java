package com.utn.socialnotifications.chat.message;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Reads a chat send body in either casing. The browser sends {@code client_message_id}
 * and this service also accepts {@code clientMessageId}.
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CyclomaticComplexity", "PMD.CognitiveComplexity", "PMD.CommentSize"})
public final class SendMessageRequestDeserializer extends ValueDeserializer<SendMessageRequest> {

    /** JSON field name for the message body. */
    private static final String FIELD_CONTENT = "content";

    /** JSON field name for the people mentioned (HU3/16). */
    private static final String FIELD_MENTIONS = "mentions";

    @Override
    public SendMessageRequest deserialize(final JsonParser parser, final DeserializationContext context) {
        if (!parser.isExpectedStartObjectToken()) {
            return context.reportInputMismatch(SendMessageRequest.class, "message body must be a JSON object");
        }
        String content = null;
        String clientMessageId = null;
        UUID parentMessageId = null;
        String replyType = null;
        List<UUID> mentions = List.of();
        while (parser.nextToken() != JsonToken.END_OBJECT) {
            String field = parser.currentName();
            JsonToken value = parser.nextToken();
            if (value == JsonToken.VALUE_NULL) {
                continue;
            }
            if (FIELD_CONTENT.equals(field)) {
                content = text(parser, context);
            } else if ("clientMessageId".equals(field) || "client_message_id".equals(field)) {
                clientMessageId = text(parser, context);
            } else if ("parentMessageId".equals(field) || "parent_message_id".equals(field)) {
                parentMessageId = uuid(parser, context);
            } else if ("replyType".equals(field) || "reply_type".equals(field)) {
                replyType = text(parser, context);
            } else if (FIELD_MENTIONS.equals(field)) {
                mentions = uuids(parser, context);
            } else {
                parser.skipChildren();
            }
        }
        if (content == null) {
            return context.reportInputMismatch(SendMessageRequest.class, "content is required");
        }
        return new SendMessageRequest(content, clientMessageId, parentMessageId, replyType, mentions);
    }

    private static List<UUID> uuids(final JsonParser parser, final DeserializationContext context) {
        if (parser.currentToken() != JsonToken.START_ARRAY) {
            return context.reportInputMismatch(List.class, "mentions must be a JSON array");
        }
        final List<UUID> ids = new ArrayList<>();
        while (parser.nextToken() != JsonToken.END_ARRAY) {
            ids.add(uuid(parser, context));
        }
        return ids;
    }

    private static String text(final JsonParser parser, final DeserializationContext context) {
        if (parser.currentToken() != JsonToken.VALUE_STRING) {
            return context.reportInputMismatch(String.class, "content must be a JSON string");
        }
        return parser.getString();
    }

    private static UUID uuid(final JsonParser parser, final DeserializationContext context) {
        if (parser.currentToken() != JsonToken.VALUE_STRING) {
            return context.reportInputMismatch(UUID.class, "identifier must be a JSON string");
        }
        try {
            return UUID.fromString(parser.getString());
        } catch (IllegalArgumentException ex) {
            return context.reportInputMismatch(UUID.class, "identifier must be a UUID");
        }
    }
}
