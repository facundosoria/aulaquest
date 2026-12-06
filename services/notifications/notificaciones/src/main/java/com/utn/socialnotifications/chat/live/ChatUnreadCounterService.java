package com.utn.socialnotifications.chat.live;

import com.utn.socialnotifications.chat.dto.UnreadBreakdown;
import com.utn.socialnotifications.chat.dto.UnreadBreakdown.ChannelUnread;
import com.utn.socialnotifications.chat.model.ChatChannelMember;
import com.utn.socialnotifications.chat.model.ChatMessage;
import com.utn.socialnotifications.chat.model.ChatMessageReceipt;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageReceiptRepository;
import com.utn.socialnotifications.chat.repository.ChatMessageReceiptRepository.UnreadByChannel;
import com.utn.socialnotifications.chat.service.PresencePort;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Live unread badge. Receipts in Postgres are the source of truth; Redis only caches the counts.
 *
 * <p>The cache is a hash {@code chat:unread:{userId}} whose field is the channel id. It lives seven
 * days and the ttl is renewed on every hit. A missing key is rebuilt under a short lock so a burst
 * of readers does not stampede the database. Redis being down never fails the read: the same query
 * answers it.</p>
 */
@Service
@SuppressWarnings({"PMD.CommentSize", "PMD.GodClass"})
public class ChatUnreadCounterService {

    /** Hash of unread counts for one person. */
    static final String KEY_PREFIX = "chat:unread:";

    /** Lock held while one reader rebuilds that hash. */
    static final String LOCK_PREFIX = "chat:lock:unread:";

    /** Field stored when a person has nothing unread, so the empty hash still exists. */
    private static final String EMPTY_FIELD = "_";

    /** Count that means the channel has nothing unread. */
    private static final long NO_UNREAD = 0L;

    /** How long a cached badge is trusted. Renewed on every hit. */
    private static final Duration CACHE_TTL = Duration.ofDays(7);

    /** How long the rebuild lock is held if the holder dies. */
    private static final Duration LOCK_TTL = Duration.ofSeconds(5);

    /** How many times a waiter looks for the hash the lock holder is building. */
    private static final int REBUILD_WAIT_ATTEMPTS = 10;

    /** Pause between those looks, in milliseconds. */
    private static final long REBUILD_WAIT_MILLIS = 50L;

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatUnreadCounterService.class);

    /** Cache. */
    private final StringRedisTemplate redis;

    /** Source of truth. */
    private final ChatMessageReceiptRepository receipts;

    /** Active members of a channel, who each get a receipt. */
    private final ChatChannelMemberRepository members;

    /** Clock for delivery and read timestamps. */
    private final Clock clock;

    /** Who is looking at each chat right now: they read a message as it arrives. */
    private final PresencePort presence;

    /** Skips Redis after a run of failures. */
    private final ChatRedisGuard guard;

    /** Badge served from the hash. */
    private final Counter cacheHits;

    /** Badge rebuilt because the hash was missing. */
    private final Counter cacheMisses;

    /**
     * Creates the counter.
     *
     * @param redisTemplate unread cache.
     * @param receiptRepository source of truth.
     * @param memberRepository active members of a channel.
     * @param timeClock clock.
     * @param redisGuard skips Redis after a run of failures.
     * @param meters metric registry.
     * @param presencePort who is looking at each chat right now.
     */
    public ChatUnreadCounterService(
            final StringRedisTemplate redisTemplate,
            final ChatMessageReceiptRepository receiptRepository,
            final ChatChannelMemberRepository memberRepository,
            final Clock timeClock,
            final ChatRedisGuard redisGuard,
            final MeterRegistry meters,
            final PresencePort presencePort) {
        this.redis = redisTemplate;
        this.receipts = receiptRepository;
        this.members = memberRepository;
        this.clock = timeClock;
        this.guard = redisGuard;
        this.presence = presencePort;
        this.cacheHits = Counter.builder("chat.unread.cache").tag("result", "hit").register(meters);
        this.cacheMisses = Counter.builder("chat.unread.cache").tag("result", "miss").register(meters);
    }

    /**
     * Records delivery of one visible message: a receipt per active member except the author, and
     * one increment of each warm cache.
     *
     * <p>A cold cache is left missing on purpose. The receipt is already stored, so the next read
     * rebuilds the whole badge instead of caching a partial count.</p>
     *
     * <p>A member looking at the chat right now sees the message arrive: their receipt is stored
     * already read and their badge does not move.</p>
     *
     * @param message stored message that entered the room.
     * @param deliveredAt when it was delivered.
     */
    @Transactional
    public void onMessageDelivered(final ChatMessage message, final Instant deliveredAt) {
        List<ChatMessageReceipt> created = new ArrayList<>();
        List<UUID> unread = new ArrayList<>();
        for (ChatChannelMember member : members.findByChannelIdAndLeftAtIsNull(message.getChannelId())) {
            if (message.getAuthorId().equals(member.getUserId())) {
                continue;
            }
            ChatMessageReceipt receipt = deliveredReceipt(message.getId(), member.getUserId(), deliveredAt);
            if (presence.isViewing(member.getUserId(), message.getChannelId())) {
                receipt.markRead(deliveredAt);
            } else {
                unread.add(member.getUserId());
            }
            created.add(receipt);
        }
        if (!created.isEmpty()) {
            receipts.saveAll(created);
        }
        for (UUID userId : unread) {
            increment(userId, message.getChannelId());
        }
    }

    /**
     * Marks the channel read when the caller is still a member.
     *
     * @param userId reader.
     * @param channelId channel just read.
     * @return false when the caller is not a member, and nothing is marked.
     */
    @Transactional
    public boolean markReadForMember(final UUID userId, final UUID channelId) {
        if (!members.existsByChannelIdAndUserIdAndLeftAtIsNull(channelId, userId)) {
            return false;
        }
        markChannelAsRead(userId, channelId);
        return true;
    }

    /**
     * Marks every unread receipt of one channel as read and drops that field from the cache.
     *
     * @param userId reader.
     * @param channelId channel just read.
     */
    @Transactional
    public void markChannelAsRead(final UUID userId, final UUID channelId) {
        Instant readAt = clock.instant();
        List<ChatMessageReceipt> pending = receipts.findUnreadInChannel(userId, channelId);
        for (ChatMessageReceipt receipt : pending) {
            receipt.markRead(readAt);
        }
        if (!pending.isEmpty()) {
            receipts.saveAll(pending);
        }
        if (!guard.allow()) {
            return;
        }
        try {
            redis.opsForHash().delete(unreadKey(userId), channelId.toString());
            redis.expire(unreadKey(userId), CACHE_TTL);
            guard.success();
        } catch (DataAccessException ex) {
            guard.failure();
            LOGGER.warn("Unread cache was not cleared for {}", userId, ex);
        }
    }

    /**
     * Returns the badge. A warm cache is renewed; a missing one is rebuilt once under a lock; a
     * Redis failure falls through to the receipts.
     *
     * @param userId person whose badge is asked.
     * @return total and per-channel counts.
     */
    public UnreadBreakdown unreadOf(final UUID userId) {
        if (!guard.allow()) {
            return loadFromReceipts(userId);
        }
        try {
            final UnreadBreakdown breakdown = readOrRebuild(userId);
            guard.success();
            return breakdown;
        } catch (DataAccessException ex) {
            guard.failure();
            LOGGER.warn("Unread cache unavailable, reading receipts for {}", userId, ex);
            return loadFromReceipts(userId);
        }
    }

    private UnreadBreakdown readOrRebuild(final UUID userId) {
        UnreadBreakdown cached = readCache(userId);
        if (cached != null) {
            cacheHits.increment();
            return cached;
        }
        if (!tryLock(userId)) {
            return waitForRebuild(userId);
        }
        try {
            cached = readCache(userId);
            if (cached != null) {
                cacheHits.increment();
                return cached;
            }
            UnreadBreakdown rebuilt = loadFromReceipts(userId);
            store(userId, rebuilt);
            cacheMisses.increment();
            return rebuilt;
        } finally {
            release(userId);
        }
    }

    private UnreadBreakdown waitForRebuild(final UUID userId) {
        for (int attempt = 0; attempt < REBUILD_WAIT_ATTEMPTS; attempt++) {
            UnreadBreakdown cached = readCache(userId);
            if (cached != null) {
                cacheHits.increment();
                return cached;
            }
            pause();
        }
        cacheMisses.increment();
        return loadFromReceipts(userId);
    }

    /**
     * Reads the hash when it exists, renewing its ttl. Absent means the caller must rebuild.
     *
     * @param userId person.
     * @return the cached badge, or null when the key is missing.
     */
    private UnreadBreakdown readCache(final UUID userId) {
        String key = unreadKey(userId);
        if (!Boolean.TRUE.equals(redis.hasKey(key))) {
            return null;
        }
        redis.expire(key, CACHE_TTL);
        // A channel the person left, or that was archived, stays in the hash until it expires: it is
        // dropped here so the badge never shows a number they cannot clear.
        final Set<UUID> readable = Set.copyOf(members.findReadableChannelIds(userId));
        return fromEntries(redis.opsForHash().entries(key), readable);
    }

    private void store(final UUID userId, final UnreadBreakdown breakdown) {
        String key = unreadKey(userId);
        if (breakdown.channels().isEmpty()) {
            redis.opsForHash().put(key, EMPTY_FIELD, "0");
        } else {
            Map<String, String> fields = new LinkedHashMap<>();
            for (ChannelUnread row : breakdown.channels()) {
                fields.put(row.channelId().toString(), Long.toString(row.count()));
            }
            redis.opsForHash().putAll(key, fields);
        }
        redis.expire(key, CACHE_TTL);
    }

    private static ChatMessageReceipt deliveredReceipt(final UUID messageId, final UUID userId,
                                                       final Instant deliveredAt) {
        ChatMessageReceipt receipt = new ChatMessageReceipt(messageId, userId);
        receipt.markDelivered(deliveredAt);
        return receipt;
    }

    private void increment(final UUID userId, final UUID channelId) {
        if (!guard.allow()) {
            return;
        }
        try {
            String key = unreadKey(userId);
            if (!Boolean.TRUE.equals(redis.hasKey(key))) {
                guard.success();
                return;
            }
            redis.opsForHash().delete(key, EMPTY_FIELD);
            redis.opsForHash().increment(key, channelId.toString(), 1L);
            redis.expire(key, CACHE_TTL);
            guard.success();
        } catch (DataAccessException ex) {
            guard.failure();
            LOGGER.warn("Unread increment skipped for {}", userId, ex);
        }
    }

    private UnreadBreakdown loadFromReceipts(final UUID userId) {
        List<ChannelUnread> channels = new ArrayList<>();
        long total = 0L;
        for (UnreadByChannel row : receipts.countUnreadByChannel(userId)) {
            if (row.getUnread() <= NO_UNREAD) {
                continue;
            }
            channels.add(new ChannelUnread(row.getChannelId(), row.getUnread()));
            total += row.getUnread();
        }
        return new UnreadBreakdown(total, List.copyOf(channels));
    }

    private UnreadBreakdown fromEntries(final Map<Object, Object> entries, final Set<UUID> readable) {
        List<ChannelUnread> channels = new ArrayList<>();
        long total = 0L;
        for (Map.Entry<Object, Object> entry : entries.entrySet()) {
            ChannelUnread row = channelOf(entry.getKey(), entry.getValue());
            if (row == null || !readable.contains(row.channelId())) {
                continue;
            }
            channels.add(row);
            total += row.count();
        }
        return new UnreadBreakdown(total, List.copyOf(channels));
    }

    private static ChannelUnread channelOf(final Object field, final Object rawCount) {
        String key = String.valueOf(field);
        if (EMPTY_FIELD.equals(key)) {
            return null;
        }
        long count;
        try {
            count = Long.parseLong(String.valueOf(rawCount));
        } catch (NumberFormatException ex) {
            return null;
        }
        if (count <= NO_UNREAD) {
            return null;
        }
        try {
            return new ChannelUnread(UUID.fromString(key), count);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private boolean tryLock(final UUID userId) {
        Boolean acquired = redis.opsForValue().setIfAbsent(lockKey(userId), "1", LOCK_TTL);
        return Boolean.TRUE.equals(acquired);
    }

    private void release(final UUID userId) {
        try {
            redis.delete(lockKey(userId));
        } catch (DataAccessException ex) {
            LOGGER.warn("Unread rebuild lock left to expire for {}", userId, ex);
        }
    }

    private static void pause() {
        try {
            Thread.sleep(REBUILD_WAIT_MILLIS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static String unreadKey(final UUID userId) {
        return KEY_PREFIX + userId;
    }

    private static String lockKey(final UUID userId) {
        return LOCK_PREFIX + userId;
    }
}
