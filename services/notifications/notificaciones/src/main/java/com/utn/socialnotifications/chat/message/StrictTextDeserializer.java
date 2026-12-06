package com.utn.socialnotifications.chat.message;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * Reads a JSON string and nothing else. A number or a boolean is refused instead of being turned into text.
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class StrictTextDeserializer extends ValueDeserializer<String> {

    @Override
    public String deserialize(final JsonParser parser, final DeserializationContext context) {
        if (parser.currentToken() != JsonToken.VALUE_STRING) {
            return context.reportInputMismatch(String.class, "content must be a JSON string");
        }
        return parser.getString();
    }
}
