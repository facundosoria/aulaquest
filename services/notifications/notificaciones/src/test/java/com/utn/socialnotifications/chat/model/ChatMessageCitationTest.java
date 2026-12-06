package com.utn.socialnotifications.chat.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatMessageCitationTest {

    @Test
    void keepsWhereTheAnswerCameFrom() {
        final UUID message = UUID.randomUUID();
        final UUID document = UUID.randomUUID();

        final ChatMessageCitation citation = new ChatMessageCitation(message, 2, document, "Apunte.pdf", 7, 3,
                "fragmento");

        assertEquals(message, citation.getMessageId());
        assertEquals(2, citation.getPosition());
        assertEquals(document, citation.getDocumentId());
        assertEquals("Apunte.pdf", citation.getDocumentName());
        assertEquals(7, citation.getPageNumber());
        assertEquals(3, citation.getChunkIndex());
        assertEquals("fragmento", citation.getExcerpt());
    }

    @Test
    void aCitationMayNotNameItsDocumentPageOrChunk() {
        final ChatMessageCitation citation = new ChatMessageCitation(UUID.randomUUID(), 0, null, "Notas", null,
                null, "texto");

        assertNull(citation.getDocumentId());
        assertNull(citation.getPageNumber());
        assertNull(citation.getChunkIndex());
    }
}
