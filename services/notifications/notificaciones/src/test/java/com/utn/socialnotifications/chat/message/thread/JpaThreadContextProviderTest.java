package com.utn.socialnotifications.chat.message.thread;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Limit;

/**
 * The provider turns two repository answers into the three positions of the context.
 *
 * <p>What it does not do is filter. Hidden messages and messages of another channel are already gone
 * by the time the repository answers, so these tests hold the provider to what it publishes (scope,
 * limits, positions, mapping) and leave the visibility rule to the SQL, which
 * {@code ChatMessageContextQueryIntegrationTest} checks against a real database.</p>
 */
@ExtendWith(MockitoExtension.class)
@SuppressWarnings("PMD.CommentSize")
class JpaThreadContextProviderTest {

    /** Channel the message is sent to. */
    private static final UUID CHANNEL = UUID.randomUUID();

    /** Another channel, whose messages must never reach a context. */
    private static final UUID OTHER_CHANNEL = UUID.randomUUID();

    /** Parent the message answers. */
    private static final UUID PARENT = UUID.randomUUID();

    /** Author used when a test does not care who wrote the message. */
    private static final UUID AUTHOR = UUID.randomUUID();

    /** Instant the message lands. */
    private static final Instant REFERENCE = Instant.parse("2026-10-04T12:00:00Z");

    /** One minute before the reference. */
    private static final Instant EARLIER = REFERENCE.minusSeconds(60);

    /** Two minutes before the reference. */
    private static final Instant MUCH_EARLIER = REFERENCE.minusSeconds(120);

    /** One minute after the reference. */
    private static final Instant LATER = REFERENCE.plusSeconds(60);

    /** Messages. */
    @Mock
    private ChatMessageRepository messages;

    /** Captor of the limits the provider asks for. */
    @Captor
    private ArgumentCaptor<Limit> limit;

    /** Provider under test. */
    private JpaThreadContextProvider provider;

    @BeforeEach
    void setUp() {
        provider = new JpaThreadContextProvider(messages);
    }

    @Test
    void readsTheWholeChannelWhenTheMessageAnswersNothing() {
        ChatMessage older = draft(UUID.randomUUID(), MUCH_EARLIER, "older").build();
        ChatMessage newer = draft(UUID.randomUUID(), EARLIER, "newer").build();
        when(messages.findContextBeforeInChannel(CHANNEL, REFERENCE, Limit.of(2)))
                .thenReturn(List.of(newer, older));

        ThreadContext context = provider.contextFor(CHANNEL, null, REFERENCE);

        assertThat(context.minusOne()).hasValueSatisfying(m -> assertThat(m.id()).isEqualTo(newer.getId()));
        assertThat(context.minusTwo()).hasValueSatisfying(m -> assertThat(m.id()).isEqualTo(older.getId()));
        verify(messages, never()).findContextBeforeInThread(any(), any(), any());
        verify(messages, never()).findContextAfterInThread(any(), any(), any());
    }

    @Test
    void readsTheThreadOfTheParentWhenTheMessageAnswersOne() {
        ChatMessage parent = draft(PARENT, MUCH_EARLIER, "parent").build();
        ChatMessage reply = draft(UUID.randomUUID(), EARLIER, "reply").replyTo(PARENT, ReplyType.THREAD_REPLY).build();
        when(messages.findContextBeforeInThread(PARENT, REFERENCE, Limit.of(2)))
                .thenReturn(List.of(reply, parent));

        ThreadContext context = provider.contextFor(CHANNEL, PARENT, REFERENCE);

        assertThat(context.minusOne()).hasValueSatisfying(m -> assertThat(m.id()).isEqualTo(reply.getId()));
        assertThat(context.minusTwo()).hasValueSatisfying(m -> assertThat(m.id()).isEqualTo(parent.getId()));
        verify(messages, never()).findContextBeforeInChannel(any(), any(), any());
        verify(messages, never()).findContextAfterInChannel(any(), any(), any());
    }

    @Test
    void keepsTheNearestTwoWhenTheScopeIsLonger() {
        ChatMessage oldest = draft(UUID.randomUUID(), REFERENCE.minusSeconds(300), "oldest").build();
        ChatMessage middle = draft(UUID.randomUUID(), REFERENCE.minusSeconds(240), "middle").build();
        ChatMessage newest = draft(UUID.randomUUID(), REFERENCE.minusSeconds(180), "newest").build();
        // The repository answers newest first and lets the provider do the ordering.
        when(messages.findContextBeforeInChannel(CHANNEL, REFERENCE, Limit.of(2)))
                .thenReturn(List.of(newest, middle, oldest));

        ThreadContext context = provider.contextFor(CHANNEL, null, REFERENCE);

        assertThat(context.minusOne()).hasValueSatisfying(m -> assertThat(m.id()).isEqualTo(newest.getId()));
        assertThat(context.minusTwo()).hasValueSatisfying(m -> assertThat(m.id()).isEqualTo(middle.getId()));
    }

    @Test
    void fillsOnlyMinusOneWhenTheScopeHasOnePreviousMessage() {
        ChatMessage only = draft(UUID.randomUUID(), EARLIER, "only").build();
        when(messages.findContextBeforeInChannel(CHANNEL, REFERENCE, Limit.of(2))).thenReturn(List.of(only));

        ThreadContext context = provider.contextFor(CHANNEL, null, REFERENCE);

        assertThat(context.minusOne()).hasValueSatisfying(m -> assertThat(m.id()).isEqualTo(only.getId()));
        assertThat(context.minusTwo()).isEmpty();
        assertThat(context.isEmpty()).isFalse();
    }

    @Test
    void fillsNothingWhenTheChannelIsEmpty() {
        ThreadContext context = provider.contextFor(OTHER_CHANNEL, null, REFERENCE);

        assertThat(context.isEmpty()).isTrue();
        assertThat(context).isEqualTo(ThreadContext.empty());
    }

    @Test
    void fillsPlusOneWhenAMessageAlreadyFollows() {
        ChatMessage before = draft(UUID.randomUUID(), EARLIER, "before").build();
        ChatMessage after = draft(UUID.randomUUID(), LATER, "after").build();
        when(messages.findContextBeforeInChannel(CHANNEL, REFERENCE, Limit.of(2))).thenReturn(List.of(before));
        when(messages.findContextAfterInChannel(CHANNEL, REFERENCE, Limit.of(1))).thenReturn(List.of(after));

        ThreadContext context = provider.contextFor(CHANNEL, null, REFERENCE);

        assertThat(context.plusOne()).hasValueSatisfying(m -> assertThat(m.id()).isEqualTo(after.getId()));
    }

    @Test
    void leavesPlusOneEmptyAtTheTail() {
        ThreadContext context = provider.contextFor(CHANNEL, null, REFERENCE);

        assertThat(context.plusOne()).isEmpty();
    }

    @Test
    void asksForTwoBeforeAndOneAfter() {
        provider.contextFor(CHANNEL, null, REFERENCE);

        verify(messages).findContextBeforeInChannel(eq(CHANNEL), eq(REFERENCE), limit.capture());
        verify(messages).findContextAfterInChannel(eq(CHANNEL), eq(REFERENCE), limit.capture());
        assertThat(limit.getAllValues()).extracting(Limit::max).containsExactly(2, 1);
    }

    @Test
    void carriesEveryFieldOfTheMessageIntoTheContext() {
        UUID professor = UUID.randomUUID();
        ChatMessage before = draft(UUID.randomUUID(), EARLIER, "hello there")
                .author(professor, AuthorRole.PROFESSOR).build();
        when(messages.findContextBeforeInChannel(CHANNEL, REFERENCE, Limit.of(2))).thenReturn(List.of(before));

        ContextMessage mapped = provider.contextFor(CHANNEL, null, REFERENCE).minusOne().orElseThrow();

        assertThat(mapped.id()).isEqualTo(before.getId());
        assertThat(mapped.authorId()).isEqualTo(professor);
        assertThat(mapped.authorRole()).isEqualTo(AuthorRole.PROFESSOR);
        assertThat(mapped.content()).isEqualTo("hello there");
        assertThat(mapped.createdAt()).isEqualTo(EARLIER);
    }

    /**
     * Starts a visible message of {@link #CHANNEL}, so a test only spells out what it cares about.
     *
     * @param id identifier the message will carry.
     * @param createdAt creation timestamp.
     * @param content text.
     * @return the builder.
     */
    private ChatMessage.Builder draft(final UUID id, final Instant createdAt, final String content) {
        return ChatMessage.builder()
                .id(id)
                .channelId(CHANNEL)
                .author(AUTHOR, AuthorRole.STUDENT)
                .content(content)
                .moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(createdAt);
    }
}
