package com.utn.socialnotifications.chat.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.utn.socialnotifications.chat.dto.ConversationPage;
import com.utn.socialnotifications.chat.dto.ConversationResponse;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatChannelRepository;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Transactional;

/**
 * The chat list costs the same number of membership queries whatever the number of rooms.
 *
 * <p>The list is rendered on every visit to the chat. Reading the roster of each room one by one, or
 * asking whether the reader belongs to each, turns it into a query per room.</p>
 */
@SpringBootTest
@Transactional
@DisplayName("Chat list — membership queries do not grow with the rooms")
class ConversationListQueryCountTest {

    private final UUID ana = UUID.randomUUID();

    private final UUID beto = UUID.randomUUID();

    @Autowired
    private ConversationService conversationService;

    @Autowired
    private ChatChannelRepository channelRepository;

    @MockitoSpyBean
    private ChatChannelMemberRepository memberRepository;

    private UUID sharedChannel(final String name) {
        final UUID channelId = UUID.randomUUID();
        channelRepository.saveAndFlush(ChatFixtures.channel(channelId, name));
        memberRepository.saveAndFlush(ChatFixtures.member(channelId, ana));
        memberRepository.saveAndFlush(ChatFixtures.member(channelId, beto));
        return channelId;
    }

    @Test
    @DisplayName("The whole list reads every roster with one query")
    void theWholeListReadsEveryRosterWithOneQuery() {
        final UUID one = sharedChannel("one");
        final UUID two = sharedChannel("two");
        final UUID three = sharedChannel("three");

        final List<ConversationResponse> rows = conversationService.list(ana);

        assertThat(rows).extracting(ConversationResponse::id).contains(one, two, three);
        assertThat(rows).filteredOn(row -> List.of(one, two, three).contains(row.id()))
                .allSatisfy(row -> {
                    assertThat(row.memberIds()).containsExactlyInAnyOrder(ana, beto);
                    assertThat(row.canWrite()).isTrue();
                });
        verify(memberRepository, times(1)).findByChannelIdInAndLeftAtIsNull(anyCollection());
        verify(memberRepository, never()).findByChannelIdAndLeftAtIsNull(any());
        verify(memberRepository, never()).existsByChannelIdAndUserIdAndLeftAtIsNull(any(), any());
        verify(memberRepository, never()).findByChannelIdAndUserIdAndLeftAtIsNull(any(), any());
    }

    @Test
    @DisplayName("A page of the list reads every roster with one query")
    void aPageOfTheListReadsEveryRosterWithOneQuery() {
        final UUID one = sharedChannel("one");
        final UUID two = sharedChannel("two");

        final ConversationPage page = conversationService.list(ana, 0, 20);

        assertThat(page.content()).extracting(ConversationResponse::id).contains(one, two);
        assertThat(page.content()).allSatisfy(row -> assertThat(row.memberIds()).contains(ana));
        verify(memberRepository, times(1)).findByChannelIdInAndLeftAtIsNull(anyCollection());
        verify(memberRepository, never()).findByChannelIdAndLeftAtIsNull(any());
        verify(memberRepository, never()).existsByChannelIdAndUserIdAndLeftAtIsNull(any(), any());
    }

    @Test
    @DisplayName("A person with no rooms gets an empty list without reading any roster")
    void aPersonWithNoRoomsGetsAnEmptyListWithoutReadingAnyRoster() {
        final UUID nobody = UUID.randomUUID();

        assertThat(conversationService.list(nobody)).isEmpty();
        verify(memberRepository, never()).findByChannelIdInAndLeftAtIsNull(any());
    }
}
