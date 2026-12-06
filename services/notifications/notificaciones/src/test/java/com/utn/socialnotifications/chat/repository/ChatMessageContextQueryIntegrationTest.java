package com.utn.socialnotifications.chat.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.model.ReplyType;
import com.utn.socialnotifications.chat.support.ChatFixtures;
import com.utn.socialnotifications.chat.support.ChatPostgresIntegrationTest;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Limit;

/**
 * The context queries decide in SQL what moderation is allowed to read: a hidden message must not
 * occupy a position, and a message of another channel must never be reachable. The provider only maps
 * what these queries answer, so this is where the visibility rule, both scopes and both orders are
 * checked against a real database.
 *
 * <p>It needs PostgreSQL, because the queries ride the {@code (channel_id, created_at)} and
 * {@code parent_message_id} indexes and the module validates its schema against a real one. Like the
 * other integration tests it skips itself when Docker is not available.</p>
 */
class ChatMessageContextQueryIntegrationTest extends ChatPostgresIntegrationTest {

    /** Positions the context keeps before the reference. */
    private static final int BEFORE = 2;

    /** Origin of the timeline every test measures from. */
    private static final Instant ORIGIN = Instant.parse("2026-10-04T12:00:00Z");

    /** Channels. */
    @Autowired
    private ChatChannelRepository channelRepository;

    /** Messages. */
    @Autowired
    private ChatMessageRepository messageRepository;

    /** Channel the messages are written to. */
    private UUID channelId;

    @BeforeEach
    void setUp() {
        channelId = UUID.randomUUID();
        channelRepository.saveAndFlush(ChatFixtures.channel(channelId, "context"));
    }

    @Test
    void thePreviousOfAChannelAreTheOnesRightBeforeTheReferenceNewestFirst() {
        save(channelId, 1, null, ModerationStatus.ALLOWED);
        save(channelId, 2, null, ModerationStatus.ALLOWED);
        save(channelId, 3, null, ModerationStatus.ALLOWED);
        save(channelId, 4, null, ModerationStatus.ALLOWED);

        List<ChatMessage> found = messageRepository.findContextBeforeInChannel(channelId, at(3), Limit.of(BEFORE));

        assertThat(found).extracting(ChatMessage::getId)
                .containsExactly(idAt(channelId, 2), idAt(channelId, 1));
    }

    @Test
    void theChannelKeepsOnlyTheTwoNearestBeforeTheReference() {
        save(channelId, 1, null, ModerationStatus.ALLOWED);
        save(channelId, 2, null, ModerationStatus.ALLOWED);
        save(channelId, 3, null, ModerationStatus.ALLOWED);
        save(channelId, 4, null, ModerationStatus.ALLOWED);
        save(channelId, 5, null, ModerationStatus.ALLOWED);

        List<ChatMessage> found = messageRepository.findContextBeforeInChannel(channelId, at(6), Limit.of(BEFORE));

        assertThat(found).extracting(ChatMessage::getId)
                .containsExactly(idAt(channelId, 5), idAt(channelId, 4));
    }

    @Test
    void blockedAndPendingMessagesNeverOccupyAPosition() {
        save(channelId, 1, null, ModerationStatus.ALLOWED);
        save(channelId, 2, null, ModerationStatus.BLOCKED);
        save(channelId, 3, null, ModerationStatus.PENDING);
        save(channelId, 4, null, ModerationStatus.ALLOWED);

        List<ChatMessage> found = messageRepository.findContextBeforeInChannel(channelId, at(5), Limit.of(BEFORE));

        assertThat(found).extracting(ChatMessage::getId)
                .containsExactly(idAt(channelId, 4), idAt(channelId, 1));
    }

    @Test
    void aMessageOfAnotherChannelIsOutOfReach() {
        UUID other = UUID.randomUUID();
        channelRepository.saveAndFlush(ChatFixtures.channel(other, "other"));
        save(channelId, 1, null, ModerationStatus.ALLOWED);
        save(other, 2, null, ModerationStatus.ALLOWED);

        List<ChatMessage> found = messageRepository.findContextBeforeInChannel(channelId, at(3), Limit.of(BEFORE));

        assertThat(found).extracting(ChatMessage::getId).containsExactly(idAt(channelId, 1));
    }

    @Test
    void theThreadIsTheParentAndItsRepliesAndNothingElse() {
        UUID parent = idAt(channelId, 1);
        save(parent, channelId, 1, null, ModerationStatus.ALLOWED);
        save(channelId, 2, null, ModerationStatus.ALLOWED);
        save(channelId, 3, parent, ModerationStatus.ALLOWED);
        save(channelId, 4, parent, ModerationStatus.ALLOWED);
        save(channelId, 5, null, ModerationStatus.ALLOWED);

        List<ChatMessage> found = messageRepository.findContextBeforeInThread(parent, at(6), Limit.of(BEFORE));

        // Only the two replies fit the limit; the channel messages at 2 and 5 are not in the thread.
        assertThat(found).extracting(ChatMessage::getId)
                .containsExactly(idAt(channelId, 4), idAt(channelId, 3));
    }

    @Test
    void aThreadWhoseParentIsNewerFillsASinglePreviousPosition() {
        UUID parent = idAt(channelId, 5);
        save(parent, channelId, 5, null, ModerationStatus.ALLOWED);
        save(channelId, 1, parent, ModerationStatus.ALLOWED);

        // The parent lands after the reference, so the reply is the only message before it.
        List<ChatMessage> found = messageRepository.findContextBeforeInThread(parent, at(3), Limit.of(BEFORE));

        assertThat(found).extracting(ChatMessage::getId).containsExactly(idAt(channelId, 1));
    }

    @Test
    void theParentIsTheFirstElementOfItsOwnThread() {
        UUID parent = idAt(channelId, 1);
        save(parent, channelId, 1, null, ModerationStatus.ALLOWED);
        save(channelId, 2, parent, ModerationStatus.ALLOWED);

        List<ChatMessage> found = messageRepository.findContextBeforeInThread(parent, at(2), Limit.of(BEFORE));

        // The parent was written before the reference, so a reply at second 2 sees it.
        assertThat(found).extracting(ChatMessage::getId).containsExactly(parent);
    }

    @Test
    void aBlockedParentIsNotEvenTheFirstElementOfItsThread() {
        UUID parent = idAt(channelId, 1);
        save(parent, channelId, 1, null, ModerationStatus.BLOCKED);

        List<ChatMessage> found = messageRepository.findContextBeforeInThread(parent, at(2), Limit.of(BEFORE));

        assertThat(found).isEmpty();
    }

    @Test
    void theMessageAfterTheReferenceIsTheNearestOne() {
        save(channelId, 1, null, ModerationStatus.ALLOWED);
        save(channelId, 2, null, ModerationStatus.ALLOWED);
        save(channelId, 3, null, ModerationStatus.BLOCKED);

        List<ChatMessage> found = messageRepository.findContextAfterInChannel(channelId, at(1), Limit.of(1));

        // The blocked message at second 3 is skipped for the visible one at second 2.
        assertThat(found).extracting(ChatMessage::getId).containsExactly(idAt(channelId, 2));
    }

    @Test
    void anEmptyChannelHasNothingAroundIt() {
        assertThat(messageRepository.findContextBeforeInChannel(channelId, ORIGIN, Limit.of(BEFORE))).isEmpty();
        assertThat(messageRepository.findContextAfterInChannel(channelId, ORIGIN, Limit.of(1))).isEmpty();
    }

    private Instant at(final int secondFromOrigin) {
        return ORIGIN.plusSeconds(secondFromOrigin);
    }

    private void save(final UUID targetChannel, final int secondFromOrigin, final UUID parentId,
                      final ModerationStatus status) {
        save(idAt(targetChannel, secondFromOrigin), targetChannel, secondFromOrigin, parentId, status);
    }

    private void save(final UUID id, final UUID targetChannel, final int secondFromOrigin, final UUID parentId,
                      final ModerationStatus status) {
        ChatMessage.Builder builder = ChatMessage.builder()
                .id(id)
                .channelId(targetChannel)
                .author(UUID.randomUUID(), AuthorRole.STUDENT)
                .content("message of second " + secondFromOrigin)
                .moderationStatus(status)
                .createdAt(at(secondFromOrigin));
        if (parentId != null) {
            builder.replyTo(parentId, ReplyType.THREAD_REPLY);
        }
        messageRepository.saveAndFlush(builder.build());
    }

    /**
     * Deterministic identifier for a message, so a test can name a row it did not keep a reference to.
     *
     * @param targetChannel channel the message belongs to.
     * @param secondFromOrigin position in the timeline.
     * @return the identifier.
     */
    private static UUID idAt(final UUID targetChannel, final int secondFromOrigin) {
        return UUID.nameUUIDFromBytes((targetChannel + ":" + secondFromOrigin)
                .getBytes(StandardCharsets.UTF_8));
    }
}
