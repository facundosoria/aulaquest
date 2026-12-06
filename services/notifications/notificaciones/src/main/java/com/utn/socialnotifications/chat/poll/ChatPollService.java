package com.utn.socialnotifications.chat.poll;

import com.utn.socialnotifications.chat.channel.ChannelAccessDeniedException;
import com.utn.socialnotifications.chat.conversation.ConversationNotFoundException;
import com.utn.socialnotifications.chat.live.ChatChannelEventPublisher;
import com.utn.socialnotifications.chat.message.ContentGate;
import com.utn.socialnotifications.chat.message.ContentModerationGate;
import com.utn.socialnotifications.chat.message.SendMessageCommand;
import com.utn.socialnotifications.chat.message.SendMessageUseCase;
import com.utn.socialnotifications.chat.model.ChannelType;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import com.utn.socialnotifications.common.web.NotificationsErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Polls in course group channels.
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops", "PMD.CouplingBetweenObjects",
        "PMD.GodClass", "PMD.CognitiveComplexity", "PMD.AvoidDuplicateLiterals",
        "PMD.AvoidLiteralsInIfCondition"})
public class ChatPollService {

    /** Maximum question length. */
    private static final int MAX_QUESTION_LENGTH = 2000;

    /** Maximum option length. */
    private static final int MAX_OPTION_LENGTH = 500;

    /** Polls. */
    private final ChatPollRepository polls;

    /** Options. */
    private final ChatPollOptionRepository options;

    /** Votes. */
    private final ChatPollVoteRepository votes;

    /** Channels. */
    private final ChatChannelRepository channels;

    /** Members. */
    private final ChatChannelMemberRepository members;

    /** Send path for the question message. */
    private final SendMessageUseCase sendMessages;

    /** Messages, to check whether the carrying message is visible. */
    private final ChatMessageRepository messages;

    /** Text-only validation of option labels. */
    private final ContentGate contentGate;

    /** Semantic moderation of option labels. */
    private final ContentModerationGate moderationGate;

    /** Clock. */
    private final Clock clock;

    /** Channel event publisher, or null in tests. */
    private final ChatChannelEventPublisher events;

    /**
     * Creates the service without live delivery.
     *
     * @param pollRepository polls.
     * @param optionRepository options.
     * @param voteRepository votes.
     * @param channelRepository channels.
     * @param memberRepository members.
     * @param sendMessageUseCase send path.
     * @param serviceClock clock.
     */
    public ChatPollService(final ChatPollRepository pollRepository,
                           final ChatPollOptionRepository optionRepository,
                           final ChatPollVoteRepository voteRepository,
                           final ChatChannelRepository channelRepository,
                           final ChatChannelMemberRepository memberRepository,
                           final SendMessageUseCase sendMessageUseCase,
                           final Clock serviceClock) {
        this(pollRepository, optionRepository, voteRepository, channelRepository, memberRepository,
                sendMessageUseCase, null, null, null, serviceClock, null);
    }

    /**
     * Creates the service with the full collaboration set.
     *
     * @param pollRepository polls.
     * @param optionRepository options.
     * @param voteRepository votes.
     * @param channelRepository channels.
     * @param memberRepository members.
     * @param sendMessageUseCase send path.
     * @param messageRepository messages.
     * @param textGate text-only validation.
     * @param contentModeration semantic moderation.
     * @param serviceClock clock.
     * @param eventPublisher channel event publisher.
     */
    @Autowired
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatPollService(final ChatPollRepository pollRepository,
                           final ChatPollOptionRepository optionRepository,
                           final ChatPollVoteRepository voteRepository,
                           final ChatChannelRepository channelRepository,
                           final ChatChannelMemberRepository memberRepository,
                           final SendMessageUseCase sendMessageUseCase,
                           final ChatMessageRepository messageRepository,
                           final ContentGate textGate,
                           final ContentModerationGate contentModeration,
                           final Clock serviceClock,
                           @Autowired(required = false) final ChatChannelEventPublisher eventPublisher) {
        this.polls = pollRepository;
        this.options = optionRepository;
        this.votes = voteRepository;
        this.channels = channelRepository;
        this.members = memberRepository;
        this.sendMessages = sendMessageUseCase;
        this.messages = messageRepository;
        this.contentGate = textGate;
        this.moderationGate = contentModeration;
        this.clock = serviceClock;
        this.events = eventPublisher;
    }

    /**
     * Creates a poll and its question message.
     *
     * @param channelId course group channel.
     * @param userId creator.
     * @param request poll payload.
     * @return the created poll.
     */
    @Transactional
    public ChatPollResponse create(final UUID channelId, final UUID userId, final CreatePollRequest request) {
        requireCourseGroupMember(channelId, userId);
        validateRequest(request);
        validateOptions(channelId, userId, request);
        final ChatMessage message = sendMessages.send(new SendMessageCommand(channelId, userId,
                request.question().trim(), request.clientMessageId(), null, null));
        final ChatPoll existing = polls.findByMessageId(message.getId()).orElse(null);
        if (existing != null) {
            return response(existing, userId, false);
        }
        final ChatSelectionMode mode = request.selectionMode();
        final int maximum = mode == ChatSelectionMode.SINGLE ? 1 : request.options().size();
        final ChatPoll poll = new ChatPoll(UUID.randomUUID(), message.getId(), channelId, userId,
                request.question().trim(), mode, maximum, clock.instant());
        polls.save(poll);
        int position = 0;
        for (String option : request.options()) {
            options.save(new ChatPollOption(UUID.randomUUID(), poll.getId(), position++, option.trim()));
        }
        final ChatPollResponse response = response(poll, userId, false);
        if (!message.isHiddenFromRoom()) {
            publish(poll);
        }
        return response;
    }

    /**
     * Votes or replaces the caller's vote.
     *
     * @param pollId poll.
     * @param userId voter.
     * @param request selected options.
     * @return the poll after the vote.
     */
    @Transactional
    public ChatPollResponse vote(final UUID pollId, final UUID userId, final VotePollRequest request) {
        if (request == null) {
            throw InvalidChatRequestException.required("option_ids");
        }
        final ChatPoll poll = poll(pollId);
        requireMember(poll.getChannelId(), userId);
        requireVisibleMessage(poll, userId);
        if (poll.getStatus() != ChatPollStatus.OPEN) {
            throw new ChatPollClosedException();
        }
        final List<ChatPollOption> available = options.findByPollIdOrderByPositionAsc(pollId);
        final Set<UUID> valid = available.stream().map(ChatPollOption::getId).collect(Collectors.toSet());
        final List<UUID> selected = new ArrayList<>(new LinkedHashSet<>(request.optionIds()));
        if (selected.isEmpty() || !valid.containsAll(selected)) {
            throw InvalidChatRequestException.invalid("option_ids");
        }
        if (poll.getSelectionMode() == ChatSelectionMode.SINGLE && selected.size() != 1) {
            throw new InvalidChatRequestException("option_ids", NotificationsErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of("max", 1), "A single-choice poll accepts exactly one option.");
        }
        if (selected.size() > poll.getMaxSelections()) {
            throw new InvalidChatRequestException("option_ids", NotificationsErrorCode.VALIDATION_INVALID_VALUE,
                    Map.of("max", poll.getMaxSelections()), "Too many selected options.");
        }
        votes.deleteByPollIdAndUserId(pollId, userId);
        final Instant now = clock.instant();
        for (UUID optionId : selected) {
            votes.save(new ChatPollVote(UUID.randomUUID(), pollId, optionId, userId, now));
        }
        final ChatPollResponse response = response(poll, userId, false);
        publish(poll);
        return response;
    }

    /**
     * Closes a poll.
     *
     * @param pollId poll.
     * @param userId caller.
     * @param staff whether the caller is a professor or admin.
     * @return the closed poll.
     */
    @Transactional
    public ChatPollResponse close(final UUID pollId, final UUID userId, final boolean staff) {
        final ChatPoll poll = poll(pollId);
        requireMember(poll.getChannelId(), userId);
        requireVisibleMessage(poll, userId);
        if (!staff && !poll.getCreatorId().equals(userId)) {
            throw new ChatPollAccessDeniedException();
        }
        poll.close(clock.instant());
        polls.save(poll);
        final ChatPollResponse response = response(poll, userId, staff);
        publish(poll);
        return response;
    }

    /**
     * Reads one poll.
     *
     * @param pollId poll.
     * @param userId caller.
     * @param staff whether the caller is a professor or admin.
     * @return the poll.
     */
    @Transactional(readOnly = true)
    public ChatPollResponse get(final UUID pollId, final UUID userId, final boolean staff) {
        final ChatPoll poll = poll(pollId);
        requireMember(poll.getChannelId(), userId);
        requireVisibleMessage(poll, userId);
        return response(poll, userId, staff);
    }

    /**
     * Builds the poll snapshots needed by a channel history page.
     *
     * @param messageIds message identifiers of the page.
     * @param userId caller.
     * @param staff whether the caller is a professor or admin.
     * @return poll by message id.
     */
    @Transactional(readOnly = true)
    public Map<UUID, ChatPollResponse> byMessageIds(final Collection<UUID> messageIds,
                                                    final UUID userId, final boolean staff) {
        if (messageIds == null || messageIds.isEmpty()) {
            return Map.of();
        }
        final List<ChatPoll> found = polls.findByMessageIdIn(messageIds);
        if (found.isEmpty()) {
            return Map.of();
        }
        final List<UUID> pollIds = found.stream().map(ChatPoll::getId).toList();
        final Map<UUID, List<ChatPollOption>> optionsByPoll = options
                .findByPollIdInOrderByPollIdAscPositionAsc(pollIds).stream()
                .collect(Collectors.groupingBy(ChatPollOption::getPollId, LinkedHashMap::new, Collectors.toList()));
        final Map<UUID, List<ChatPollVote>> votesByPoll = votes.findByPollIdIn(pollIds).stream()
                .collect(Collectors.groupingBy(ChatPollVote::getPollId, LinkedHashMap::new, Collectors.toList()));
        final Map<UUID, ChatPollResponse> result = new LinkedHashMap<>();
        for (ChatPoll poll : found) {
            result.put(poll.getMessageId(), build(poll, optionsByPoll.getOrDefault(poll.getId(), List.of()),
                    votesByPoll.getOrDefault(poll.getId(), List.of()), userId, staff));
        }
        return result;
    }

    private ChatPollResponse response(final ChatPoll poll, final UUID userId, final boolean staff) {
        return build(poll, options.findByPollIdOrderByPositionAsc(poll.getId()),
                votes.findByPollId(poll.getId()), userId, staff);
    }

    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private PollSnapshot snapshot(final ChatPoll poll, final List<ChatPollOption> pollOptions,
                                  final List<ChatPollVote> pollVotes) {
        final Map<UUID, Long> counts = new LinkedHashMap<>();
        final Set<UUID> voters = new LinkedHashSet<>();
        for (ChatPollVote vote : pollVotes) {
            counts.merge(vote.getOptionId(), 1L, Long::sum);
            voters.add(vote.getUserId());
        }
        final List<ChatPollOptionResponse> rows = new ArrayList<>();
        for (ChatPollOption option : pollOptions) {
            rows.add(new ChatPollOptionResponse(option.getId(), option.getLabel(),
                    counts.getOrDefault(option.getId(), 0L)));
        }
        return new PollSnapshot(poll.getId(), poll.getMessageId(), poll.getChannelId(),
                poll.getCreatorId(), poll.getQuestion(), poll.getSelectionMode(), poll.getMaxSelections(),
                poll.getStatus(), List.copyOf(rows), voters.size(), poll.getCreatedAt(), poll.getClosedAt());
    }

    @SuppressWarnings("PMD.AvoidInstantiatingObjectsInLoops")
    private ChatPollResponse build(final ChatPoll poll, final List<ChatPollOption> pollOptions,
                                   final List<ChatPollVote> pollVotes, final UUID userId,
                                   final boolean staff) {
        final PollSnapshot snapshot = snapshot(poll, pollOptions, pollVotes);
        final List<UUID> mine = new ArrayList<>();
        for (ChatPollVote vote : pollVotes) {
            if (userId != null && userId.equals(vote.getUserId())) {
                mine.add(vote.getOptionId());
            }
        }
        final boolean canClose = poll.getStatus() == ChatPollStatus.OPEN
                && (staff || poll.getCreatorId().equals(userId));
        return new ChatPollResponse(snapshot.pollId(), snapshot.messageId(), snapshot.channelId(),
                snapshot.creatorId(), snapshot.question(), snapshot.selectionMode(),
                snapshot.maxSelections(), snapshot.status(), snapshot.options(), snapshot.totalVoters(),
                List.copyOf(mine), canClose, snapshot.createdAt(), snapshot.closedAt());
    }

    private void publish(final ChatPoll poll) {
        if (events == null) {
            return;
        }
        if (messages != null) {
            final ChatMessage message = messages.findById(poll.getMessageId()).orElse(null);
            if (message == null || message.isHiddenFromRoom()) {
                return;
            }
        }
        final PollSnapshot aggregate = snapshot(poll, options.findByPollIdOrderByPositionAsc(poll.getId()),
                votes.findByPollId(poll.getId()));
        events.publishAfterCommit(poll.getChannelId(), PollUpdatedEvent.of(poll.getChannelId(), aggregate));
    }

    private ChatPoll poll(final UUID pollId) {
        return polls.findById(pollId).orElseThrow(ChatPollNotFoundException::new);
    }

    private void validateRequest(final CreatePollRequest request) {
        if (request == null) {
            throw InvalidChatRequestException.required("request");
        }
        if (request.question() == null || request.question().isBlank()) {
            throw InvalidChatRequestException.required("question");
        }
        if (request.question().trim().length() > MAX_QUESTION_LENGTH) {
            throw new InvalidChatRequestException("question", NotificationsErrorCode.VALIDATION_TOO_LONG,
                    Map.of("max", MAX_QUESTION_LENGTH), "Question exceeds maximum length.");
        }
        if (request.options().size() < 2) {
            throw InvalidChatRequestException.required("options");
        }
        for (String option : request.options()) {
            if (option == null || option.isBlank()) {
                throw InvalidChatRequestException.required("options");
            }
            if (option.trim().length() > MAX_OPTION_LENGTH) {
                throw new InvalidChatRequestException("options", NotificationsErrorCode.VALIDATION_TOO_LONG,
                        Map.of("max", MAX_OPTION_LENGTH), "An option exceeds maximum length.");
            }
        }
        if (request.selectionMode() == null) {
            throw InvalidChatRequestException.required("selection_mode");
        }
    }

    private void requireCourseGroupMember(final UUID channelId, final UUID userId) {
        final ChatChannel channel = channels.findById(channelId)
                .orElseThrow(ConversationNotFoundException::new);
        if (channel.getType() != ChannelType.COURSE_GROUP) {
            throw InvalidChatRequestException.invalid("channel_id");
        }
        if (!channel.isWritable()) {
            throw InvalidChatRequestException.invalid("channel_id");
        }
        requireMember(channelId, userId);
    }

    private void requireMember(final UUID channelId, final UUID userId) {
        if (!members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            throw new ChannelAccessDeniedException();
        }
    }

    private void requireVisibleMessage(final ChatPoll poll, final UUID userId) {
        if (messages == null) {
            return;
        }
        final ChatMessage message = messages.findById(poll.getMessageId())
                .orElseThrow(ChatPollNotFoundException::new);
        if (!message.isVisibleTo(userId)) {
            throw new ChatPollNotFoundException();
        }
    }

    private void validateOptions(final UUID channelId, final UUID userId, final CreatePollRequest request) {
        for (String option : request.options()) {
            final String text = option.trim();
            if (contentGate != null) {
                contentGate.require(channelId, userId, text);
            }
            if (moderationGate != null) {
                moderationGate.requireApproved(UUID.randomUUID(), text);
            }
        }
    }
}
