package com.utn.socialnotifications.chat.channel;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.conversation.ParticipantRole;
import com.utn.socialnotifications.chat.conversation.RoomAccess;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.model.ChatChannel;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.service.ChatService;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Visibility of the course group channel by role and state (HU3/1, CA4): a draft is visible only to
 * its teachers, and an archived channel is listed to nobody.
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/1 / T04 — Course channel visibility")
class CourseChannelVisibilityTest {

    @Autowired
    private ConversationService conversationService;

    @Autowired
    private ChatService chatService;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatChannelMemberRepository memberRepository;

    @Test
    @DisplayName("A draft channel is hidden from the student and visible to the professor")
    void aDraftChannelIsHiddenFromStudents() {
        UUID courseId = UUID.randomUUID();
        UUID channelId = channelRepository.saveAndFlush(
                ChatFixtures.courseChannel(UUID.randomUUID(), "draft", courseId)).getId();
        markDraft(channelId);
        UUID student = join(channelId, ParticipantRole.STUDENT);
        UUID professor = join(channelId, ParticipantRole.PROFESSOR);

        assertThat(idsIn(conversationService.list(student))).doesNotContain(channelId);
        assertThat(idsIn(conversationService.list(professor))).contains(channelId);
        assertThat(chatService.listChannels(student)).extracting(ChatChannel::getId).doesNotContain(channelId);
        assertThat(chatService.listChannels(professor)).extracting(ChatChannel::getId).contains(channelId);
    }

    @Test
    @DisplayName("An archived channel is not listed to its members")
    void anArchivedChannelIsNotListed() {
        UUID courseId = UUID.randomUUID();
        ChatChannel channel = channelRepository.saveAndFlush(
                ChatFixtures.courseChannel(UUID.randomUUID(), "archived", courseId));
        channel.applyAccess(RoomAccess.HIDDEN, Instant.now());
        channelRepository.saveAndFlush(channel);
        UUID student = join(channel.getId(), ParticipantRole.STUDENT);

        assertThat(idsIn(conversationService.list(student))).doesNotContain(channel.getId());
        assertThat(chatService.listChannels(student)).extracting(ChatChannel::getId)
                .doesNotContain(channel.getId());
    }

    private void markDraft(final UUID channelId) {
        ChatChannel channel = channelRepository.findById(channelId).orElseThrow();
        channel.markDraft();
        channelRepository.saveAndFlush(channel);
    }

    private UUID join(final UUID channelId, final ParticipantRole role) {
        UUID userId = UUID.randomUUID();
        memberRepository.saveAndFlush(new ChatChannelMember(UUID.randomUUID(), channelId, userId, role,
                Instant.now()));
        return userId;
    }

    private List<UUID> idsIn(final List<ConversationResponse> conversations) {
        return conversations.stream().map(ConversationResponse::id).toList();
    }
}
