package com.utn.socialnotifications.chat.mute;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.chat.conversation.CoursePhase;
import com.utn.socialnotifications.chat.conversation.CourseSnapshot;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.mute.model.ChatChannelMute;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.service.ConversationService;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.support.Organizations;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * The chat list says which channels the caller silenced (HU3/17, T04).
 *
 * <p>It also pins the two properties the story asks for beyond the flag itself: the whole list
 * costs one query for the preferences, and the paths that report a channel with no caller still
 * work.</p>
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/17 / T04 — Muted flag in the chat list")
class ChatChannelMuteListingTest {

    private final UUID ana = UUID.randomUUID();

    @Autowired
    private ConversationService conversationService;

    @Autowired
    private ChatChannelRepository channelRepository;

    @Autowired
    private ChatChannelMemberRepository memberRepository;

    @MockitoSpyBean
    private ChatChannelMuteRepository muteRepository;

    private UUID joinedChannel(final String name) {
        final UUID channelId = UUID.randomUUID();
        channelRepository.saveAndFlush(ChatFixtures.channel(channelId, name));
        memberRepository.saveAndFlush(ChatFixtures.member(channelId, ana));
        return channelId;
    }

    @Test
    @DisplayName("The list marks the channels this person silenced")
    void theListMarksTheChannelsThisPersonSilenced() {
        final UUID mutedChannel = joinedChannel("muted");
        final UUID audibleChannel = joinedChannel("audible");
        muteRepository.saveAndFlush(
                new ChatChannelMute(mutedChannel, ana, true, Instant.now()));

        assertThat(conversationService.list(ana))
                .filteredOn(row -> row.id().equals(mutedChannel) || row.id().equals(audibleChannel))
                .extracting(ConversationResponse::id, ConversationResponse::muted)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(mutedChannel, true),
                        org.assertj.core.groups.Tuple.tuple(audibleChannel, false));
    }

    @Test
    @DisplayName("A channel reactivated after being silenced is listed as audible again")
    void aChannelReactivatedAfterBeingSilencedIsListedAsAudibleAgain() {
        final UUID channelId = joinedChannel("reactivated");
        final ChatChannelMute preference =
                new ChatChannelMute(channelId, ana, true, Instant.now().minusSeconds(60));
        muteRepository.saveAndFlush(preference);
        preference.change(false, Instant.now());
        muteRepository.saveAndFlush(preference);

        assertThat(conversationService.list(ana))
                .filteredOn(row -> row.id().equals(channelId))
                .singleElement()
                .extracting(ConversationResponse::muted)
                .isEqualTo(false);
    }

    @Test
    @DisplayName("The whole list costs one query for the preferences")
    void theWholeListCostsOneQueryForThePreferences() {
        joinedChannel("one");
        joinedChannel("two");
        joinedChannel("three");

        conversationService.list(ana);

        // Not once per channel: the listing is rendered on every visit to the chat.
        verify(muteRepository, times(1)).findMutedChannelIds(ana);
    }

    @Test
    @DisplayName("A channel reported with no caller is not silenced and does not fail")
    void aChannelReportedWithNoCallerIsNotSilencedAndDoesNotFail() {
        final CourseSnapshot course = new CourseSnapshot(UUID.randomUUID(), CoursePhase.ACTIVE, Set.of(ana), Set.of());

        // Provisioning a course room reports it with no caller at all, so the mute lookup has no user
        // to ask about and must answer false instead of blowing up on a null id.
        assertThatCode(() -> assertThat(conversationService.provisionCourseGroup(course, false, Organizations.ORG_A).muted())
                .isFalse())
                .doesNotThrowAnyException();
    }
}
