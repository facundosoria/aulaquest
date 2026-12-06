package com.utn.socialnotifications.chat.live;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.dto.UnreadBreakdown;
import com.utn.socialnotifications.chat.model.AuthorRole;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ChatMessageReceipt;
import com.utn.socialnotifications.chat.model.ModerationStatus;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageReceiptRepository;
import com.utn.socialnotifications.chat.service.PresencePort;
import com.utn.socialnotifications.chat.repository.ChatMessageReceiptRepository.UnreadByChannel;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class ChatUnreadCounterServiceTest {

    private static final Instant NOW = Instant.parse("2026-04-01T12:00:00Z");

    private StringRedisTemplate redis;

    @SuppressWarnings("unchecked")
    private final HashOperations<String, Object, Object> hashes = mock(HashOperations.class);

    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);

    private ChatMessageReceiptRepository receipts;

    private ChatChannelMemberRepository members;

    private PresencePort presence;

    private ChatUnreadCounterService service;

    @BeforeEach
    void setUp() {
        redis = mock(StringRedisTemplate.class);
        receipts = mock(ChatMessageReceiptRepository.class);
        members = mock(ChatChannelMemberRepository.class);
        presence = mock(PresencePort.class);
        when(redis.opsForHash()).thenReturn(hashes);
        when(redis.opsForValue()).thenReturn(values);
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        service = new ChatUnreadCounterService(redis, receipts, members,
                Clock.fixed(NOW, ZoneOffset.UTC), new ChatRedisGuard(meters), meters, presence);
    }

    @Test
    void deliveringAMessageIncrementsOnlyTheOtherMembers() {
        UUID channel = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        UUID recipient = UUID.randomUUID();
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(channel)
                .author(author, AuthorRole.STUDENT)
                .content("hello")
                .moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(NOW)
                .build();
        ChatChannelMember authorMember = mock(ChatChannelMember.class);
        ChatChannelMember recipientMember = mock(ChatChannelMember.class);
        when(authorMember.getUserId()).thenReturn(author);
        when(recipientMember.getUserId()).thenReturn(recipient);
        when(members.findByChannelIdAndLeftAtIsNull(channel)).thenReturn(List.of(authorMember, recipientMember));
        when(redis.hasKey("chat:unread:" + recipient)).thenReturn(true);

        service.onMessageDelivered(message, NOW);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ChatMessageReceipt>> saved = ArgumentCaptor.forClass(List.class);
        verify(receipts).saveAll(saved.capture());
        assertEquals(1, saved.getValue().size());
        assertEquals(recipient, saved.getValue().get(0).getUserId());
        assertEquals(NOW, saved.getValue().get(0).getDeliveredAt());
        assertNull(saved.getValue().get(0).getReadAt());
        verify(hashes).increment("chat:unread:" + recipient, channel.toString(), 1L);
        verify(redis).expire("chat:unread:" + recipient, Duration.ofDays(7));
    }

    @Test
    void aMemberLookingAtTheChatReadsTheMessageAsItArrivesAndTheBadgeStaysStill() {
        UUID channel = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        UUID viewer = UUID.randomUUID();
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(channel)
                .author(author, AuthorRole.STUDENT)
                .content("hello")
                .moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(NOW)
                .build();
        ChatChannelMember viewerMember = mock(ChatChannelMember.class);
        when(viewerMember.getUserId()).thenReturn(viewer);
        when(members.findByChannelIdAndLeftAtIsNull(channel)).thenReturn(List.of(viewerMember));
        when(presence.isViewing(viewer, channel)).thenReturn(true);
        when(redis.hasKey("chat:unread:" + viewer)).thenReturn(true);

        service.onMessageDelivered(message, NOW);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ChatMessageReceipt>> saved = ArgumentCaptor.forClass(List.class);
        verify(receipts).saveAll(saved.capture());
        assertEquals(NOW, saved.getValue().get(0).getReadAt());
        verify(hashes, never()).increment(anyString(), anyString(), anyLong());
    }

    @Test
    void markingAChannelReadClearsTheReceiptsAndTheCacheField() {
        UUID user = UUID.randomUUID();
        UUID channel = UUID.randomUUID();
        ChatMessageReceipt receipt = new ChatMessageReceipt(UUID.randomUUID(), user);
        receipt.markDelivered(NOW.minusSeconds(30));
        when(receipts.findUnreadInChannel(user, channel)).thenReturn(List.of(receipt));

        service.markChannelAsRead(user, channel);

        assertEquals(NOW, receipt.getReadAt());
        verify(receipts).saveAll(anyList());
        verify(hashes).delete("chat:unread:" + user, channel.toString());
    }

    @Test
    void aStrangerDoesNotClearTheChannel() {
        UUID user = UUID.randomUUID();
        UUID channel = UUID.randomUUID();
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channel, user)).thenReturn(false);

        assertFalse(service.markReadForMember(user, channel));

        verify(receipts, never()).findUnreadInChannel(user, channel);
    }

    @Test
    void aMemberMarksTheChannelRead() {
        UUID user = UUID.randomUUID();
        UUID channel = UUID.randomUUID();
        when(members.existsByChannelIdAndUserIdAndLeftAtIsNull(channel, user)).thenReturn(true);
        when(receipts.findUnreadInChannel(user, channel)).thenReturn(List.of());

        assertTrue(service.markReadForMember(user, channel));

        verify(receipts).findUnreadInChannel(user, channel);
    }

    @Test
    void aMissingKeyIsRebuiltFromReceipts() {
        UUID user = UUID.randomUUID();
        UUID channel = UUID.randomUUID();
        when(redis.hasKey("chat:unread:" + user)).thenReturn(false);
        when(values.setIfAbsent("chat:lock:unread:" + user, "1", Duration.ofSeconds(5))).thenReturn(true);
        UnreadByChannel row = mock(UnreadByChannel.class);
        when(row.getChannelId()).thenReturn(channel);
        when(row.getUnread()).thenReturn(4L);
        when(receipts.countUnreadByChannel(user)).thenReturn(List.of(row));

        UnreadBreakdown badge = service.unreadOf(user);

        assertEquals(4L, badge.total());
        assertEquals(channel, badge.channels().get(0).channelId());
        assertEquals(4L, badge.channels().get(0).count());
        verify(hashes).putAll(eq("chat:unread:" + user), eq(Map.of(channel.toString(), "4")));
        verify(redis).expire("chat:unread:" + user, Duration.ofDays(7));
        verify(redis).delete("chat:lock:unread:" + user);
    }

    @Test
    void aSecondReaderReusesTheLockInsteadOfQueryingAgain() {
        UUID user = UUID.randomUUID();
        UUID channel = UUID.randomUUID();
        when(redis.hasKey("chat:unread:" + user)).thenReturn(false, true);
        when(values.setIfAbsent("chat:lock:unread:" + user, "1", Duration.ofSeconds(5))).thenReturn(false);
        when(hashes.entries("chat:unread:" + user)).thenReturn(Map.of(channel.toString(), "2"));
        when(members.findReadableChannelIds(user)).thenReturn(List.of(channel));

        UnreadBreakdown badge = service.unreadOf(user);

        assertEquals(2L, badge.total());
        assertEquals(channel, badge.channels().get(0).channelId());
        verify(receipts, never()).countUnreadByChannel(any());
    }

    @Test
    void redisDownFallsBackToReceipts() {
        UUID user = UUID.randomUUID();
        UUID channel = UUID.randomUUID();
        when(redis.hasKey(anyString())).thenThrow(new RedisConnectionFailureException("down"));
        UnreadByChannel row = mock(UnreadByChannel.class);
        when(row.getChannelId()).thenReturn(channel);
        when(row.getUnread()).thenReturn(5L);
        when(receipts.countUnreadByChannel(user)).thenReturn(List.of(row));

        UnreadBreakdown badge = service.unreadOf(user);

        assertEquals(5L, badge.total());
        assertEquals(1, badge.channels().size());
    }

    @Test
    void warm_cache_ignores_empty_invalid_and_zero_entries() {
        UUID user = UUID.randomUUID();
        UUID channel = UUID.randomUUID();
        when(redis.hasKey("chat:unread:" + user)).thenReturn(true);
        when(hashes.entries("chat:unread:" + user)).thenReturn(Map.of(
                "_", "0",
                "not-a-uuid", "3",
                UUID.randomUUID().toString(), "not-a-number",
                UUID.randomUUID().toString(), "0",
                channel.toString(), "6"));
        when(members.findReadableChannelIds(user)).thenReturn(List.of(channel));

        UnreadBreakdown badge = service.unreadOf(user);

        assertEquals(6L, badge.total());
        assertEquals(List.of(new UnreadBreakdown.ChannelUnread(channel, 6L)), badge.channels());
        verify(redis).expire("chat:unread:" + user, Duration.ofDays(7));
    }

    @Test
    void aCachedChannelThePersonCanNoLongerReadIsLeftOut() {
        UUID user = UUID.randomUUID();
        UUID mine = UUID.randomUUID();
        UUID left = UUID.randomUUID();
        when(redis.hasKey("chat:unread:" + user)).thenReturn(true);
        when(hashes.entries("chat:unread:" + user)).thenReturn(Map.of(mine.toString(), "2", left.toString(), "7"));
        when(members.findReadableChannelIds(user)).thenReturn(List.of(mine));

        UnreadBreakdown badge = service.unreadOf(user);

        assertEquals(2L, badge.total());
        assertEquals(List.of(new UnreadBreakdown.ChannelUnread(mine, 2L)), badge.channels());
    }

    @Test
    void empty_rebuild_stores_empty_marker() {
        UUID user = UUID.randomUUID();
        when(redis.hasKey("chat:unread:" + user)).thenReturn(false);
        when(values.setIfAbsent("chat:lock:unread:" + user, "1", Duration.ofSeconds(5))).thenReturn(true);
        when(receipts.countUnreadByChannel(user)).thenReturn(List.of());

        UnreadBreakdown badge = service.unreadOf(user);

        assertEquals(0L, badge.total());
        assertEquals(List.of(), badge.channels());
        verify(hashes).put("chat:unread:" + user, "_", "0");
    }

    @Test
    void no_unread_rows_are_not_cached_as_channels() {
        UUID user = UUID.randomUUID();
        when(redis.hasKey("chat:unread:" + user)).thenReturn(false);
        when(values.setIfAbsent("chat:lock:unread:" + user, "1", Duration.ofSeconds(5))).thenReturn(true);
        UnreadByChannel row = mock(UnreadByChannel.class);
        when(row.getChannelId()).thenReturn(UUID.randomUUID());
        when(row.getUnread()).thenReturn(0L);
        when(receipts.countUnreadByChannel(user)).thenReturn(List.of(row));

        UnreadBreakdown badge = service.unreadOf(user);

        assertEquals(0L, badge.total());
        verify(hashes).put("chat:unread:" + user, "_", "0");
    }

    @Test
    void cache_failures_do_not_break_mark_read_or_delivery() {
        UUID user = UUID.randomUUID();
        UUID channel = UUID.randomUUID();
        ChatMessageReceipt receipt = new ChatMessageReceipt(UUID.randomUUID(), user);
        when(receipts.findUnreadInChannel(user, channel)).thenReturn(List.of(receipt));
        when(hashes.delete("chat:unread:" + user, channel.toString()))
                .thenThrow(new RedisConnectionFailureException("down"));

        service.markChannelAsRead(user, channel);

        assertEquals(NOW, receipt.getReadAt());
        verify(receipts).saveAll(anyList());
    }

    @Test
    void delivery_to_cold_cache_only_stores_receipts() {
        UUID channel = UUID.randomUUID();
        UUID author = UUID.randomUUID();
        UUID recipient = UUID.randomUUID();
        ChatMessage message = ChatMessage.builder()
                .id(UUID.randomUUID())
                .channelId(channel)
                .author(author, AuthorRole.STUDENT)
                .content("hello")
                .moderationStatus(ModerationStatus.ALLOWED)
                .createdAt(NOW)
                .build();
        ChatChannelMember recipientMember = mock(ChatChannelMember.class);
        when(recipientMember.getUserId()).thenReturn(recipient);
        when(members.findByChannelIdAndLeftAtIsNull(channel)).thenReturn(List.of(recipientMember));
        when(redis.hasKey("chat:unread:" + recipient)).thenReturn(false);

        service.onMessageDelivered(message, NOW);

        verify(receipts).saveAll(anyList());
        verify(hashes, never()).increment(anyString(), anyString(), eq(1L));
    }

    @Test
    void cache_rebuilt_by_other_reader_after_lock_is_acquired_is_reused() {
        UUID user = UUID.randomUUID();
        UUID channel = UUID.randomUUID();
        when(redis.hasKey("chat:unread:" + user)).thenReturn(false, true);
        when(values.setIfAbsent("chat:lock:unread:" + user, "1", Duration.ofSeconds(5))).thenReturn(true);
        when(hashes.entries("chat:unread:" + user)).thenReturn(Map.of(channel.toString(), "3"));
        when(members.findReadableChannelIds(user)).thenReturn(List.of(channel));

        UnreadBreakdown badge = service.unreadOf(user);

        assertEquals(3L, badge.total());
        verify(receipts, never()).countUnreadByChannel(any());
        verify(redis).delete("chat:lock:unread:" + user);
    }

    @Test
    void release_lock_failure_does_not_hide_rebuilt_value() {
        UUID user = UUID.randomUUID();
        when(redis.hasKey("chat:unread:" + user)).thenReturn(false);
        when(values.setIfAbsent("chat:lock:unread:" + user, "1", Duration.ofSeconds(5))).thenReturn(true);
        when(receipts.countUnreadByChannel(user)).thenReturn(List.of());
        when(redis.delete("chat:lock:unread:" + user)).thenThrow(new RedisConnectionFailureException("down"));

        UnreadBreakdown badge = service.unreadOf(user);

        assertEquals(0L, badge.total());
        verify(hashes).put("chat:unread:" + user, "_", "0");
    }
}
