package com.utn.socialnotifications.chat.poll;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.live.ChatChannelEventPublisher;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class ChatPollVotePostgresIntegrationTest extends ChatPostgresIntegrationTest {

    @Autowired
    private ChatPollService service;

    @Autowired
    private ChatChannelRepository channels;

    @Autowired
    private ChatChannelMemberRepository members;

    @Autowired
    private ChatMessageRepository messages;

    @Autowired
    private ChatPollRepository polls;

    @Autowired
    private ChatPollOptionRepository options;

    @MockitoBean
    private ChatChannelEventPublisher events;

    @Test
    void revotingTheSameOptionReplacesTheVoteWithoutAUniqueViolation() {
        final UUID channelId = UUID.randomUUID();
        final UUID creator = UUID.randomUUID();
        final UUID voter = UUID.randomUUID();
        final UUID messageId = UUID.randomUUID();
        final UUID pollId = UUID.randomUUID();
        final UUID optionId = UUID.randomUUID();
        final ChatChannel channel = ChatFixtures.courseChannel(channelId, "Curso", UUID.randomUUID());
        channels.save(channel);
        members.save(ChatFixtures.member(channelId, voter));
        final ChatMessage message = ChatFixtures.message(messageId, channelId, creator, "Cual?", false,
                Instant.now());
        messages.save(message);
        polls.save(new ChatPoll(pollId, messageId, channelId, creator, "Cual?",
                ChatSelectionMode.SINGLE, 1, Instant.now()));
        options.save(new ChatPollOption(optionId, pollId, 0, "A"));

        service.vote(pollId, voter, new VotePollRequest(List.of(optionId)));
        final ChatPollResponse second = service.vote(pollId, voter, new VotePollRequest(List.of(optionId)));

        assertThat(second.myOptionIds()).containsExactly(optionId);
    }
}
