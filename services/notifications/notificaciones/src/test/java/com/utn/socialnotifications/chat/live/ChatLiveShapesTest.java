package com.utn.socialnotifications.chat.live;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.channel.ChannelMessageResponse;
import com.utn.socialnotifications.chat.model.AuthorRole;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The short forms of the live and history message shapes fill the rest with defaults. */
class ChatLiveShapesTest {

    private static final Instant AT = Instant.parse("2026-10-30T12:00:00Z");

    private final UUID message = UUID.randomUUID();
    private final UUID channel = UUID.randomUUID();
    private final UUID author = UUID.randomUUID();

    @Test
    void aLiveMessageWithoutRoleOrCitationsHasNone() {
        final ChatLiveMessage plain = new ChatLiveMessage(message, channel, author, "hola", AT, List.of());
        final ChatLiveMessage withRole = new ChatLiveMessage(message, channel, author, "hola", AT, List.of(), null,
                AuthorRole.STUDENT);
        final ChatLiveMessage withCitations = new ChatLiveMessage(message, channel, author, "hola", AT, List.of(),
                null, AuthorRole.PROFESSOR, List.of());

        assertThat(plain.authorRole()).isNull();
        assertThat(plain.citations()).isEmpty();
        assertThat(withRole.authorRole()).isEqualTo(AuthorRole.STUDENT);
        assertThat(withCitations.authorRole()).isEqualTo(AuthorRole.PROFESSOR);
        assertThat(withCitations.broadcast()).isFalse();
    }

    @Test
    void aHistoryLineWithoutKindIsText() {
        final ChannelMessageResponse line = new ChannelMessageResponse(message, author, AuthorRole.STUDENT, "hola",
                AT, List.of(), AT.plusSeconds(60));
        final ChannelMessageResponse reply = new ChannelMessageResponse(message, author, AuthorRole.STUDENT, "hola",
                AT, List.of(), null, null);

        assertThat(line.kind()).isEqualTo("TEXT");
        assertThat(line.retentionUntil()).isEqualTo(AT.plusSeconds(60));
        assertThat(reply.replyTo()).isNull();
        assertThat(reply.citations()).isEmpty();
    }

    @Test
    void aMessageUnderReviewIsShownAsPending() {
        final ChatMessageModeratedEvent event = ChatMessageModeratedEvent.inReview(message, channel);

        assertThat(event.messageId()).isEqualTo(message);
        assertThat(event.moderationStatus()).isEqualTo("PENDING");
        assertThat(event.deliveryStatus()).isEqualTo("PENDING");
    }
}
