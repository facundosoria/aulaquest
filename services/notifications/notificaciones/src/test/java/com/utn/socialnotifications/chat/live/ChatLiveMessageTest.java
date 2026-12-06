package com.utn.socialnotifications.chat.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.utn.socialnotifications.chat.model.ReplyReference;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The wire shape of a message pushed to a room (HU3/22). */
@SuppressWarnings("PMD.CommentSize")
class ChatLiveMessageTest {

    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules()
            .setPropertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE);

    @Test
    void aReplyTravelsWithTheQuoteInSnakeCase() throws Exception {
        final UUID parent = UUID.randomUUID();
        final UUID author = UUID.randomUUID();
        final ChatLiveMessage line = new ChatLiveMessage(UUID.randomUUID(), UUID.randomUUID(), author, "probando",
                Instant.parse("2026-10-19T12:00:00Z"), List.of(), new ReplyReference(parent, "QUOTE", author,
                "prueba", true));

        final JsonNode reply = MAPPER.readTree(MAPPER.writeValueAsString(line)).get("reply_to");

        assertEquals(parent.toString(), reply.get("message_id").asText());
        assertEquals("QUOTE", reply.get("type").asText());
        assertEquals(author.toString(), reply.get("author_id").asText());
        assertEquals("prueba", reply.get("content").asText());
        assertTrue(reply.get("available").asBoolean());
    }

    @Test
    void aMessageThatAnswersNothingHasNoQuote() throws Exception {
        final ChatLiveMessage line = new ChatLiveMessage(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "hola", Instant.parse("2026-10-19T12:00:00Z"));

        final JsonNode json = MAPPER.readTree(MAPPER.writeValueAsString(line));

        assertTrue(json.get("reply_to") == null || json.get("reply_to").isNull());
    }
}
