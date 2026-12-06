package com.utn.socialnotifications.chat.poll;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.live.ChatChannelEventPublisher;
import com.utn.socialnotifications.chat.message.ContentGate;
import com.utn.socialnotifications.chat.message.ContentModerationGate;
import com.utn.socialnotifications.chat.message.ContentModerationRejectedException;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ChatPollServiceTest {

    private final ChatPollRepository polls = mock(ChatPollRepository.class);
    private final ChatPollOptionRepository options = mock(ChatPollOptionRepository.class);
    private final ChatPollVoteRepository votes = mock(ChatPollVoteRepository.class);
    private final ChatChannelRepository channels = mock(ChatChannelRepository.class);
    private final ChatChannelMemberRepository members = mock(ChatChannelMemberRepository.class);
    private final SendMessageUseCase sendMessages = mock(SendMessageUseCase.class);
    private final ChatMessageRepository messages = mock(ChatMessageRepository.class);
    private final ContentGate contentGate = mock(ContentGate.class);
    private final ContentModerationGate moderationGate = mock(ContentModerationGate.class);
    private final ChatChannelEventPublisher events = mock(ChatChannelEventPublisher.class);
    private final ChatPollService service = new ChatPollService(polls, options, votes, channels, members,
            sendMessages, messages, contentGate, moderationGate,
            Clock.fixed(Instant.parse("2026-10-25T12:00:00Z"), ZoneOffset.UTC), events);

    @Test
    void singleChoiceRejectsMoreThanOneOption() {
        final UUID pollId = UUID.randomUUID();
        final UUID channelId = UUID.randomUUID();
        final UUID creator = UUID.randomUUID();
        final UUID voter = UUID.randomUUID();
        final ChatPoll poll = new ChatPoll(pollId, UUID.randomUUID(), channelId, creator, "??Cu??l?",
                ChatSelectionMode.SINGLE, 1, Instant.now());
        final ChatPollOption first = new ChatPollOption(UUID.randomUUID(), pollId, 0, "A");
        final ChatPollOption second = new ChatPollOption(UUID.randomUUID(), pollId, 1, "B");
        visibleMessage(poll, voter);
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, voter)).thenReturn(true);
        when(polls.findById(pollId)).thenReturn(Optional.of(poll));
        when(options.findByPollIdOrderByPositionAsc(pollId)).thenReturn(List.of(first, second));

        assertThrows(InvalidChatRequestException.class,
                () -> service.vote(pollId, voter, new VotePollRequest(List.of(first.getId(), second.getId()))));
    }

    @Test
    void multipleChoiceAllowsSelectingEveryOption() {
        final UUID pollId = UUID.randomUUID();
        final UUID channelId = UUID.randomUUID();
        final UUID creator = UUID.randomUUID();
        final UUID voter = UUID.randomUUID();
        final ChatPoll poll = new ChatPoll(pollId, UUID.randomUUID(), channelId, creator, "??Cu??les?",
                ChatSelectionMode.MULTIPLE, 3, Instant.now());
        final List<ChatPollOption> available = List.of(
                new ChatPollOption(UUID.randomUUID(), pollId, 0, "A"),
                new ChatPollOption(UUID.randomUUID(), pollId, 1, "B"),
                new ChatPollOption(UUID.randomUUID(), pollId, 2, "C"));
        visibleMessage(poll, voter);
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, voter)).thenReturn(true);
        when(polls.findById(pollId)).thenReturn(Optional.of(poll));
        when(options.findByPollIdOrderByPositionAsc(pollId)).thenReturn(available);
        when(votes.findByPollId(pollId)).thenReturn(List.of());

        assertDoesNotThrow(() -> service.vote(pollId, voter,
                new VotePollRequest(available.stream().map(ChatPollOption::getId).toList())));

        verify(votes, times(3)).save(any(ChatPollVote.class));
    }

    @Test
    void aBlockedOptionDoesNotCreateThePollOrSendTheQuestion() {
        final UUID channelId = UUID.randomUUID();
        final UUID creator = UUID.randomUUID();
        final ChatChannel channel = mock(ChatChannel.class);
        when(channel.getType()).thenReturn(ChannelType.COURSE_GROUP);
        when(channel.isWritable()).thenReturn(true);
        when(channels.findById(channelId)).thenReturn(Optional.of(channel));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, creator)).thenReturn(true);
        doThrow(new ContentModerationRejectedException("blocked"))
                .when(moderationGate).requireApproved(any(), any());

        assertThrows(ContentModerationRejectedException.class, () -> service.create(channelId, creator,
                new CreatePollRequest("Cual?", List.of("A", "B"), ChatSelectionMode.SINGLE, null)));

        verify(sendMessages, never()).send(any());
    }
    @Test
    void aPendingMessageDoesNotPublishThePoll() {
        final UUID channelId = UUID.randomUUID();
        final UUID creator = UUID.randomUUID();
        final ChatChannel channel = mock(ChatChannel.class);
        when(channel.getType()).thenReturn(ChannelType.COURSE_GROUP);
        when(channel.isWritable()).thenReturn(true);
        when(channels.findById(channelId)).thenReturn(Optional.of(channel));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, creator)).thenReturn(true);
        final ChatMessage message = mock(ChatMessage.class);
        when(message.getId()).thenReturn(UUID.randomUUID());
        when(message.isHiddenFromRoom()).thenReturn(true);
        when(sendMessages.send(any())).thenReturn(message);
        when(polls.findByMessageId(any())).thenReturn(Optional.empty());
        when(options.findByPollIdOrderByPositionAsc(any())).thenReturn(List.of());
        when(votes.findByPollId(any())).thenReturn(List.of());

        service.create(channelId, creator, new CreatePollRequest("??Cu??l?",
                List.of("A", "B"), ChatSelectionMode.SINGLE, null));

        verify(events, never()).publishAfterCommit(any(), any());
    }

    @Test
    void votingOnAHiddenMessageIsNotFound() {
        final UUID pollId = UUID.randomUUID();
        final UUID channelId = UUID.randomUUID();
        final UUID voter = UUID.randomUUID();
        final ChatPoll poll = new ChatPoll(pollId, UUID.randomUUID(), channelId, UUID.randomUUID(), "??Cu??l?",
                ChatSelectionMode.SINGLE, 1, Instant.now());
        final ChatMessage hidden = mock(ChatMessage.class);
        when(hidden.isVisibleTo(voter)).thenReturn(false);
        when(messages.findById(poll.getMessageId())).thenReturn(Optional.of(hidden));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, voter)).thenReturn(true);
        when(polls.findById(pollId)).thenReturn(Optional.of(poll));

        assertThrows(ChatPollNotFoundException.class,
                () -> service.vote(pollId, voter, new VotePollRequest(List.of(UUID.randomUUID()))));
    }

    @Test
    void votingOnAPendingPollDoesNotPublishTheLiveEvent() {
        final UUID pollId = UUID.randomUUID();
        final UUID channelId = UUID.randomUUID();
        final UUID creator = UUID.randomUUID();
        final ChatPoll poll = new ChatPoll(pollId, UUID.randomUUID(), channelId, creator, "Cual?",
                ChatSelectionMode.SINGLE, 1, Instant.now());
        final ChatPollOption option = new ChatPollOption(UUID.randomUUID(), pollId, 0, "A");
        final ChatMessage hidden = mock(ChatMessage.class);
        when(hidden.isVisibleTo(creator)).thenReturn(true);
        when(hidden.isHiddenFromRoom()).thenReturn(true);
        when(messages.findById(poll.getMessageId())).thenReturn(Optional.of(hidden));
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, creator)).thenReturn(true);
        when(polls.findById(pollId)).thenReturn(Optional.of(poll));
        when(options.findByPollIdOrderByPositionAsc(pollId)).thenReturn(List.of(option));
        when(votes.findByPollId(pollId)).thenReturn(List.of());

        service.vote(pollId, creator, new VotePollRequest(List.of(option.getId())));

        verify(events, never()).publishAfterCommit(any(), any());
    }
    private void visibleMessage(final ChatPoll poll, final UUID userId) {
        final ChatMessage message = mock(ChatMessage.class);
        when(message.isVisibleTo(userId)).thenReturn(true);
        when(messages.findById(poll.getMessageId())).thenReturn(Optional.of(message));
    }
}
