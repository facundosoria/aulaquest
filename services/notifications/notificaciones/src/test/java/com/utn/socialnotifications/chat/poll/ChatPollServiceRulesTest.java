package com.utn.socialnotifications.chat.poll;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.live.ChatChannelEventPublisher;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.RetentionClass;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The rules around a poll: what a valid one is, who closes it, who sees it and how it is listed. */
class ChatPollServiceRulesTest {

    private static final Instant NOW = Instant.parse("2026-10-30T12:00:00Z");

    private final ChatPollRepository polls = mock(ChatPollRepository.class);
    private final ChatPollOptionRepository options = mock(ChatPollOptionRepository.class);
    private final ChatPollVoteRepository votes = mock(ChatPollVoteRepository.class);
    private final ChatChannelRepository channels = mock(ChatChannelRepository.class);
    private final ChatChannelMemberRepository members = mock(ChatChannelMemberRepository.class);
    private final SendMessageUseCase send = mock(SendMessageUseCase.class);
    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final ChatChannelEventPublisher events = mock(ChatChannelEventPublisher.class);
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);

    private final ChatPollService plain = new ChatPollService(polls, options, votes, channels, members, send, clock);
    private final ChatPollService full = new ChatPollService(polls, options, votes, channels, members, send,
            messages, null, null, clock, events);

    private final UUID channelId = UUID.randomUUID();
    private final UUID creator = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private ChatChannel channel;
    private ChatPoll poll;
    private ChatPollOption yes;
    private ChatPollOption no;

    @BeforeEach
    void setUp() {
        channel = mock(ChatChannel.class);
        when(channel.getType()).thenReturn(ChannelType.COURSE_GROUP);
        when(channel.isWritable()).thenReturn(true);
        when(channels.findById(channelId)).thenReturn(Optional.of(channel));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, creator)).thenReturn(true);
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, other)).thenReturn(true);
        poll = new ChatPoll(UUID.randomUUID(), UUID.randomUUID(), channelId, creator, "¿Rendimos?",
                ChatSelectionMode.MULTIPLE, 2, NOW);
        yes = new ChatPollOption(UUID.randomUUID(), poll.getId(), 0, "Sí");
        no = new ChatPollOption(UUID.randomUUID(), poll.getId(), 1, "No");
        when(polls.findById(poll.getId())).thenReturn(Optional.of(poll));
        when(options.findByPollIdOrderByPositionAsc(poll.getId())).thenReturn(List.of(yes, no));
        when(votes.findByPollId(poll.getId())).thenReturn(List.of());
    }

    @Test
    void aPollNeedsAQuestionTwoShortOptionsAndAMode() {
        assertInvalid(null);
        assertInvalid(request(null, "a", "b"));
        assertInvalid(request(" ", "a", "b"));
        assertInvalid(request("x".repeat(2001), "a", "b"));
        assertInvalid(request("¿?", "a"));
        assertInvalid(request("¿?", "a", " "));
        assertInvalid(request("¿?", "a", "x".repeat(501)));
        assertInvalid(new CreatePollRequest("¿?", List.of("a", "b"), null, "c-1"));
        verify(send, never()).send(any());
    }

    @Test
    void onlyAWritableCourseGroupTakesPolls() {
        final CreatePollRequest valid = request("¿?", "a", "b");
        when(channel.isWritable()).thenReturn(false);
        assertThrows(InvalidChatRequestException.class, () -> plain.create(channelId, creator, valid));

        when(channel.getType()).thenReturn(ChannelType.DIRECT);
        assertThrows(InvalidChatRequestException.class, () -> plain.create(channelId, creator, valid));

        final UUID unknown = UUID.randomUUID();
        when(channels.findById(unknown)).thenReturn(Optional.empty());
        assertThrows(ConversationNotFoundException.class, () -> plain.create(unknown, creator, valid));
    }

    @Test
    void aRepeatedCreateAnswersThePollAlreadyMade() {
        final ChatMessage message = message(poll.getMessageId(), ModerationStatus.ALLOWED);
        when(send.send(any())).thenReturn(message);
        when(polls.findByMessageId(message.getId())).thenReturn(Optional.of(poll));

        final ChatPollResponse response = plain.create(channelId, creator, request("¿Rendimos?", "Sí", "No"));

        assertThat(response.pollId()).isEqualTo(poll.getId());
        verify(polls, never()).save(any());
    }

    @Test
    void aVoteNeedsOptionsOfThePoll() {
        assertThrows(InvalidChatRequestException.class, () -> plain.vote(poll.getId(), other, null));
        assertThrows(InvalidChatRequestException.class,
                () -> plain.vote(poll.getId(), other, new VotePollRequest(List.of())));
        assertThrows(InvalidChatRequestException.class,
                () -> plain.vote(poll.getId(), other, new VotePollRequest(List.of(UUID.randomUUID()))));
    }

    @Test
    void aSingleChoicePollTakesExactlyOneOption() {
        final ChatPoll single = new ChatPoll(UUID.randomUUID(), UUID.randomUUID(), channelId, creator, "¿?",
                ChatSelectionMode.SINGLE, 1, NOW);
        when(polls.findById(single.getId())).thenReturn(Optional.of(single));
        when(options.findByPollIdOrderByPositionAsc(single.getId())).thenReturn(List.of(yes, no));

        assertThrows(InvalidChatRequestException.class,
                () -> plain.vote(single.getId(), other, new VotePollRequest(List.of(yes.getId(), no.getId()))));
    }

    @Test
    void aMultipleChoicePollCapsTheSelection() {
        final ChatPollOption third = new ChatPollOption(UUID.randomUUID(), poll.getId(), 2, "Tal vez");
        when(options.findByPollIdOrderByPositionAsc(poll.getId())).thenReturn(List.of(yes, no, third));

        assertThrows(InvalidChatRequestException.class, () -> plain.vote(poll.getId(), other,
                new VotePollRequest(List.of(yes.getId(), no.getId(), third.getId()))));
    }

    @Test
    void aClosedPollTakesNoVotes() {
        poll.close(NOW);

        assertThrows(ChatPollClosedException.class,
                () -> plain.vote(poll.getId(), other, new VotePollRequest(List.of(yes.getId()))));
    }

    @Test
    void onlyItsCreatorOrStaffClosesAPoll() {
        assertThrows(ChatPollAccessDeniedException.class, () -> plain.close(poll.getId(), other, false));

        final ChatPollResponse closed = plain.close(poll.getId(), other, true);

        assertThat(closed.status()).isEqualTo(ChatPollStatus.CLOSED);
        assertThat(closed.canClose()).isFalse();
        verify(polls).save(poll);
    }

    @Test
    void theCreatorMayCloseAndSeesItWhileOpen() {
        assertThat(plain.get(poll.getId(), creator, false).canClose()).isTrue();
        assertThat(plain.get(poll.getId(), other, false).canClose()).isFalse();
        assertThat(plain.get(poll.getId(), other, true).canClose()).isTrue();
    }

    @Test
    void onlyMembersSeeAPollAndAnUnknownOneIsNotFound() {
        final UUID stranger = UUID.randomUUID();

        assertThrows(ChannelAccessDeniedException.class, () -> plain.get(poll.getId(), stranger, false));
        assertThrows(ChatPollNotFoundException.class, () -> plain.get(UUID.randomUUID(), creator, false));
    }

    @Test
    void aPollWhoseMessageIsGoneOrHiddenIsNotFound() {
        when(messages.findById(poll.getMessageId())).thenReturn(Optional.empty());
        assertThrows(ChatPollNotFoundException.class, () -> full.get(poll.getId(), creator, false));

        when(messages.findById(poll.getMessageId()))
                .thenReturn(Optional.of(ChatMessage.builder().id(poll.getMessageId()).channelId(channelId)
                        .author(creator, AuthorRole.STUDENT).content("¿Rendimos?")
                        .retentionClass(RetentionClass.SOCIAL).moderationStatus(ModerationStatus.PENDING)
                        .createdAt(NOW).build()));
        assertThrows(ChatPollNotFoundException.class, () -> full.get(poll.getId(), other, false));
    }

    @Test
    void closingTellsTheRoomOnlyWhileTheMessageIsShown() {
        when(messages.findById(poll.getMessageId()))
                .thenReturn(Optional.of(message(poll.getMessageId(), ModerationStatus.ALLOWED)));

        full.close(poll.getId(), creator, false);

        verify(events).publishAfterCommit(any(), any());
    }

    @Test
    void listsPollsByMessageWithCountsAndTheCallersVotes() {
        final ChatPoll second = new ChatPoll(UUID.randomUUID(), UUID.randomUUID(), channelId, other, "¿Otra?",
                ChatSelectionMode.SINGLE, 1, NOW);
        when(polls.findByMessageIdIn(List.of(poll.getMessageId(), second.getMessageId())))
                .thenReturn(List.of(poll, second));
        when(options.findByPollIdInOrderByPollIdAscPositionAsc(List.of(poll.getId(), second.getId())))
                .thenReturn(List.of(yes, no));
        when(votes.findByPollIdIn(List.of(poll.getId(), second.getId()))).thenReturn(List.of(
                new ChatPollVote(UUID.randomUUID(), poll.getId(), yes.getId(), creator, NOW),
                new ChatPollVote(UUID.randomUUID(), poll.getId(), yes.getId(), other, NOW),
                new ChatPollVote(UUID.randomUUID(), poll.getId(), no.getId(), other, NOW)));

        final Map<UUID, ChatPollResponse> byMessage = plain.byMessageIds(
                List.of(poll.getMessageId(), second.getMessageId()), other, false);

        final ChatPollResponse first = byMessage.get(poll.getMessageId());
        assertThat(first.totalVoters()).isEqualTo(2);
        assertThat(first.options()).extracting(ChatPollOptionResponse::votes).containsExactly(2L, 1L);
        assertThat(first.myOptionIds()).containsExactly(yes.getId(), no.getId());
        assertThat(byMessage.get(second.getMessageId()).options()).isEmpty();
    }

    @Test
    void nothingToListIsAnEmptyMap() {
        assertThat(plain.byMessageIds(null, creator, false)).isEmpty();
        assertThat(plain.byMessageIds(List.of(), creator, false)).isEmpty();
        when(polls.findByMessageIdIn(any())).thenReturn(List.of());
        assertThat(plain.byMessageIds(List.of(UUID.randomUUID()), creator, false)).isEmpty();
    }

    private void assertInvalid(final CreatePollRequest request) {
        assertThrows(InvalidChatRequestException.class, () -> plain.create(channelId, creator, request));
    }

    private static CreatePollRequest request(final String question, final String... answers) {
        return new CreatePollRequest(question, Arrays.asList(answers), ChatSelectionMode.MULTIPLE, "c-1");
    }

    private ChatMessage message(final UUID id, final ModerationStatus status) {
        return ChatMessage.builder().id(id).channelId(channelId).author(creator, AuthorRole.STUDENT)
                .content("¿Rendimos?").retentionClass(RetentionClass.SOCIAL).moderationStatus(status)
                .createdAt(NOW).publishedAt(NOW).build();
    }
}
