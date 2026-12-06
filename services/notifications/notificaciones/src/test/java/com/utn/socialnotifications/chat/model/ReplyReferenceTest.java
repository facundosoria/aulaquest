package com.utn.socialnotifications.chat.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What a message shows of the message it answers. */
@SuppressWarnings("PMD.CommentSize")
class ReplyReferenceTest {

    private static final UUID CHANNEL_ID = UUID.randomUUID();
    private static final UUID PARENT_AUTHOR = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-10-19T12:00:00Z");

    @Test
    void aMessageThatAnswersNothingHasNoReference() {
        final ChatMessage plain = message(UUID.randomUUID(), "hola", ModerationStatus.ALLOWED).build();

        assertNull(ReplyReference.of(plain, null));
    }

    @Test
    void aQuoteShowsWhoWroteTheParentAndWhatTheyWrote() {
        final ChatMessage parent = message(UUID.randomUUID(), "prueba", ModerationStatus.ALLOWED).build();
        final ChatMessage reply = reply(parent, ReplyType.QUOTE);

        final ReplyReference reference = ReplyReference.of(reply, parent);

        assertEquals(parent.getId(), reference.messageId());
        assertEquals("QUOTE", reference.type());
        assertEquals(PARENT_AUTHOR, reference.authorId());
        assertEquals("prueba", reference.content());
        assertTrue(reference.available());
    }

    @Test
    void aThreadReplyKeepsItsType() {
        final ChatMessage parent = message(UUID.randomUUID(), "tema", ModerationStatus.ALLOWED).build();

        final ReplyReference reference = ReplyReference.of(reply(parent, ReplyType.THREAD_REPLY), parent);

        assertEquals("THREAD_REPLY", reference.type());
    }

    @Test
    void cutsALongParentToTheLengthOfAPreview() {
        final ChatMessage parent = message(UUID.randomUUID(), "a".repeat(500), ModerationStatus.ALLOWED).build();

        final ReplyReference reference = ReplyReference.of(reply(parent, ReplyType.QUOTE), parent);

        assertEquals(ReplyReference.PREVIEW_LENGTH, reference.content().length());
    }

    @Test
    void neverSplitsACharacterMadeOfTwoUnitsWhenCutting() {
        final String text = "a".repeat(ReplyReference.PREVIEW_LENGTH - 1) + "😀" + "cola";
        final ChatMessage parent = message(UUID.randomUUID(), text, ModerationStatus.ALLOWED).build();

        final String content = ReplyReference.of(reply(parent, ReplyType.QUOTE), parent).content();

        assertEquals(ReplyReference.PREVIEW_LENGTH, content.codePointCount(0, content.length()));
        assertTrue(content.endsWith("😀"));
    }

    @Test
    void doesNotRevealAParentThatModerationKeptOutOfTheRoom() {
        for (final ModerationStatus hidden : new ModerationStatus[] {ModerationStatus.BLOCKED, ModerationStatus.PENDING}) {
            final ChatMessage parent = message(UUID.randomUUID(), "insulto", hidden).build();

            final ReplyReference reference = ReplyReference.of(reply(parent, ReplyType.QUOTE), parent);

            assertFalse(reference.available());
            assertNull(reference.content());
            assertNull(reference.authorId());
            assertEquals(parent.getId(), reference.messageId());
        }
    }

    @Test
    void doesNotRevealAnAiInteractionToWhoeverQuotesIt() {
        final ChatMessage parent = message(UUID.randomUUID(), "respuesta del agente", ModerationStatus.ALLOWED)
                .retentionClass(RetentionClass.AI).build();

        final ReplyReference reference = ReplyReference.of(reply(parent, ReplyType.QUOTE), parent);

        assertFalse(reference.available());
        assertNull(reference.content());
    }

    @Test
    void saysTheParentIsUnavailableWhenItIsGone() {
        final ChatMessage parent = message(UUID.randomUUID(), "borrado", ModerationStatus.ALLOWED).build();
        final ChatMessage reply = reply(parent, ReplyType.QUOTE);

        final ReplyReference reference = ReplyReference.of(reply, null);

        assertEquals(parent.getId(), reference.messageId());
        assertFalse(reference.available());
        assertNull(reference.content());
        assertNull(reference.authorId());
    }

    @Test
    void doesNotRevealAParentOfAnotherChannel() {
        final ChatMessage elsewhere = ChatMessage.builder().id(UUID.randomUUID()).channelId(UUID.randomUUID())
                .author(PARENT_AUTHOR, AuthorRole.STUDENT).content("otro canal")
                .moderationStatus(ModerationStatus.ALLOWED).createdAt(NOW).build();

        final ReplyReference reference = ReplyReference.of(reply(elsewhere, ReplyType.QUOTE), elsewhere);

        assertFalse(reference.available());
        assertNull(reference.content());
    }

    @Test
    void looksTheParentUpOnlyForAMessageThatAnswersSomething() {
        final ChatMessage plain = message(UUID.randomUUID(), "hola", ModerationStatus.ALLOWED).build();

        assertNull(ReplyReference.resolve(plain, id -> {
            throw new AssertionError("no parent to look up");
        }));
    }

    @Test
    void usesTheLookupToFindTheParent() {
        final ChatMessage parent = message(UUID.randomUUID(), "prueba", ModerationStatus.ALLOWED).build();

        final ReplyReference reference = ReplyReference.resolve(reply(parent, ReplyType.QUOTE),
                id -> parent.getId().equals(id) ? Optional.of(parent) : Optional.empty());

        assertEquals("prueba", reference.content());
        assertTrue(reference.available());
    }

    @Test
    void saysTheParentIsUnavailableWhenTheLookupFindsNothing() {
        final ChatMessage parent = message(UUID.randomUUID(), "prueba", ModerationStatus.ALLOWED).build();

        final ReplyReference reference = ReplyReference.resolve(reply(parent, ReplyType.QUOTE), id -> Optional.empty());

        assertFalse(reference.available());
    }

    private static ChatMessage reply(final ChatMessage parent, final ReplyType type) {
        return message(UUID.randomUUID(), "respuesta", ModerationStatus.ALLOWED)
                .replyTo(parent.getId(), type).build();
    }

    private static ChatMessage.Builder message(final UUID id, final String content, final ModerationStatus status) {
        return ChatMessage.builder().id(id).channelId(CHANNEL_ID).author(PARENT_AUTHOR, AuthorRole.STUDENT)
                .content(content).moderationStatus(status).createdAt(NOW);
    }
}
