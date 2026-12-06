package com.utn.socialnotifications.chat.mute;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.mute.model.ChatChannelMute;
import com.utn.socialnotifications.chat.mute.repository.ChatChannelMuteRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

/**
 * Persistence tests of the mute preference (HU3/17, T01): the entity maps to its table, there is
 * never more than one row per person and channel, and the listing query resolves the whole chat
 * list in a single call.
 */
@SpringBootTest
@Transactional
@DisplayName("HU3/17 / T01 — Mute preference persistence")
class ChatChannelMuteRepositoryTest {

    @Autowired
    private ChatChannelMuteRepository repository;

    @Test
    @DisplayName("A mute preference is stored and read back")
    void aMutePreferenceIsStoredAndReadBack() {
        UUID channelId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        repository.saveAndFlush(new ChatChannelMute(channelId, userId, true, now));

        ChatChannelMute stored = repository.findByChannelIdAndUserId(channelId, userId).orElseThrow();
        assertThat(stored.isMuted()).isTrue();
        assertThat(stored.getUpdatedAt()).isEqualTo(now);
    }

    @Test
    @DisplayName("Muting the same channel twice keeps one row")
    void mutingTheSameChannelTwiceKeepsOneRow() {
        UUID channelId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant first = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.MILLIS);
        Instant second = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        repository.saveAndFlush(new ChatChannelMute(channelId, userId, true, first));
        repository.saveAndFlush(new ChatChannelMute(channelId, userId, true, second));

        assertThat(repository.findByUserId(userId)).hasSize(1);
        assertThat(repository.findByChannelIdAndUserId(channelId, userId).orElseThrow().getUpdatedAt())
                .isEqualTo(second);
    }

    @Test
    @DisplayName("Unmuting keeps the row and flips the flag")
    void unmutingKeepsTheRowAndFlipsTheFlag() {
        UUID channelId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        Instant mutedAt = Instant.now().minusSeconds(60).truncatedTo(ChronoUnit.MILLIS);
        Instant unmutedAt = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        ChatChannelMute mute = new ChatChannelMute(channelId, userId, true, mutedAt);
        repository.saveAndFlush(mute);

        mute.change(false, unmutedAt);
        repository.saveAndFlush(mute);

        assertThat(repository.findByUserId(userId)).hasSize(1);
        ChatChannelMute stored = repository.findByChannelIdAndUserId(channelId, userId).orElseThrow();
        assertThat(stored.isMuted()).isFalse();
        assertThat(stored.getUpdatedAt()).isEqualTo(unmutedAt);
    }

    @Test
    @DisplayName("The muted channels of a person are resolved in one query")
    void theMutedChannelsOfAPersonAreResolvedInOneQuery() {
        UUID userId = UUID.randomUUID();
        UUID mutedChannel = UUID.randomUUID();
        UUID alsoMutedChannel = UUID.randomUUID();
        UUID audibleChannel = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        repository.saveAndFlush(new ChatChannelMute(mutedChannel, userId, true, now));
        repository.saveAndFlush(new ChatChannelMute(alsoMutedChannel, userId, true, now));
        repository.saveAndFlush(new ChatChannelMute(audibleChannel, userId, false, now));

        assertThat(repository.findMutedChannelIds(userId))
                .containsExactlyInAnyOrder(mutedChannel, alsoMutedChannel);
    }

    @Test
    @DisplayName("The people who silenced one channel are resolved in one query")
    void thePeopleWhoSilencedOneChannelAreResolvedInOneQuery() {
        UUID channelId = UUID.randomUUID();
        UUID otherChannelId = UUID.randomUUID();
        UUID ana = UUID.randomUUID();
        UUID bruno = UUID.randomUUID();
        UUID sofia = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        repository.saveAndFlush(new ChatChannelMute(channelId, ana, true, now));
        repository.saveAndFlush(new ChatChannelMute(channelId, bruno, false, now));
        repository.saveAndFlush(new ChatChannelMute(otherChannelId, sofia, true, now));

        assertThat(repository.findMutedUserIds(channelId)).containsExactly(ana);
    }

    @Test
    @DisplayName("Silencing a channel does not silence it for the other members")
    void silencingAChannelDoesNotSilenceItForTheOtherMembers() {
        UUID channelId = UUID.randomUUID();
        UUID ana = UUID.randomUUID();
        UUID bruno = UUID.randomUUID();
        Instant now = Instant.now().truncatedTo(ChronoUnit.MILLIS);

        repository.saveAndFlush(new ChatChannelMute(channelId, ana, true, now));

        assertThat(repository.findMutedChannelIds(ana)).containsExactly(channelId);
        assertThat(repository.findMutedChannelIds(bruno)).isEmpty();
        assertThat(repository.findByChannelIdAndUserId(channelId, bruno)).isEmpty();
    }
}
