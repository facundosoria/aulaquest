package com.utn.socialnotifications.chat.message.crypto;

import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Rewrites every message that is not stored under the active key: the plain text written before
 * encryption existed, and the ciphertext of a key that was rotated out. It runs once at startup on
 * its own thread, so a deployment that brings a new active key also re-encrypts what is there.
 *
 * <ul>
 *   <li>It walks the table in id order with a cursor, so every row is read once, however many are
 *       already encrypted.</li>
 *   <li>Each batch is one transaction that locks its rows with {@code SKIP LOCKED}, so several
 *       replicas share the work instead of repeating it. A row locked by somebody else is left for
 *       the next startup.</li>
 *   <li>A row it cannot decrypt is logged and skipped; it never stops the rest.</li>
 *   <li>It marks its transaction with {@code chat.content_encryption}. The immutability triggers only
 *       let that through when plain text becomes ciphertext or the key changes, so even with the flag
 *       nobody can swap one ciphertext for another of the same key.</li>
 * </ul>
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class MessageEncryptionBackfill {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(MessageEncryptionBackfill.class);

    /** Lowest possible id, where the cursor starts. */
    private static final UUID START = new UUID(0L, 0L);

    /** Rows after the cursor that still need a rewrite, locked for this batch. */
    private static final String SELECT_PENDING = """
            SELECT id, channel_id, content FROM chat_message
            WHERE id > ? AND content NOT LIKE ?
            ORDER BY id
            LIMIT ?
            FOR UPDATE SKIP LOCKED
            """;

    /** Cipher. */
    private final MessageCipher cipher;

    /** Plain SQL: the rewrite works on the stored value, below the entity. */
    private final JdbcTemplate jdbc;

    /** One transaction per batch. */
    private final TransactionTemplate transaction;

    /** Whether the startup run happens. */
    private final boolean enabled;

    /** Rows per batch. */
    private final int batchSize;

    /**
     * Creates the backfill.
     *
     * @param messageCipher cipher.
     * @param jdbcTemplate plain SQL access.
     * @param transactionManager transactions.
     * @param backfillEnabled whether the startup run happens.
     * @param size rows per batch.
     */
    public MessageEncryptionBackfill(final MessageCipher messageCipher, final JdbcTemplate jdbcTemplate,
                                     final PlatformTransactionManager transactionManager,
                                     @Value("${app.chat.encryption.backfill-enabled:true}") final boolean backfillEnabled,
                                     @Value("${app.chat.encryption.backfill-batch-size:500}") final int size) {
        this.cipher = messageCipher;
        this.jdbc = jdbcTemplate;
        this.transaction = new TransactionTemplate(transactionManager);
        this.enabled = backfillEnabled;
        this.batchSize = Math.max(1, size);
    }

    /**
     * Starts the rewrite after startup, without delaying readiness.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void startAfterStartup() {
        if (enabled) {
            Thread.ofVirtual().name("chat-encryption-backfill").start(this::runSafely);
        }
    }

    /**
     * Rewrites every pending message, batch after batch.
     *
     * @return what the run did.
     */
    public Result rewriteAll() {
        UUID cursor = START;
        long rewritten = 0;
        long skipped = 0;
        Batch batch;
        do {
            batch = rewriteBatch(cursor);
            rewritten += batch.rewritten();
            skipped += batch.skipped();
            cursor = batch.lastId();
        } while (batch.read() == batchSize);
        if (rewritten > 0 || skipped > 0) {
            LOGGER.info("Chat encryption backfill rewrote {} messages under the active key; {} could not be decrypted",
                    rewritten, skipped);
        }
        return new Result(rewritten, skipped);
    }

    private Batch rewriteBatch(final UUID after) {
        final Batch done = transaction.execute(status -> {
            jdbc.queryForObject("SELECT set_config('chat.content_encryption', 'true', true)", String.class);
            final List<Row> pending = jdbc.query(SELECT_PENDING,
                    (rs, index) -> new Row(rs.getObject("id", UUID.class), rs.getObject("channel_id", UUID.class),
                            rs.getString("content")),
                    after, cipher.activePrefix() + "%", batchSize);
            int rewritten = 0;
            int skipped = 0;
            for (final Row row : pending) {
                if (rewrite(row)) {
                    rewritten++;
                } else {
                    skipped++;
                }
            }
            final UUID last = pending.isEmpty() ? after : pending.get(pending.size() - 1).id();
            return new Batch(pending.size(), rewritten, skipped, last);
        });
        return done == null ? new Batch(0, 0, 0, after) : done;
    }

    private boolean rewrite(final Row row) {
        final String context = MessageContentEncryption.contextOf(row.id(), row.channelId());
        final String text;
        try {
            text = cipher.decrypt(row.content(), context);
        } catch (IllegalStateException ex) {
            LOGGER.error("Chat encryption backfill skipped message {}: it cannot be decrypted", row.id(), ex);
            return false;
        }
        jdbc.update("UPDATE chat_message SET content = ? WHERE id = ?", cipher.encrypt(text, context), row.id());
        return true;
    }

    private void runSafely() {
        try {
            rewriteAll();
        } catch (RuntimeException ex) {
            LOGGER.error("Chat encryption backfill stopped; it resumes at the next startup", ex);
        }
    }

    /**
     * Outcome of a run.
     *
     * @param rewritten messages rewritten under the active key.
     * @param skipped messages that could not be decrypted and were left as they were.
     */
    public record Result(long rewritten, long skipped) {
    }

    /**
     * Outcome of a batch.
     *
     * @param read rows read.
     * @param rewritten rows rewritten.
     * @param skipped rows that could not be decrypted.
     * @param lastId cursor for the next batch.
     */
    private record Batch(int read, int rewritten, int skipped, UUID lastId) {
    }

    /**
     * One stored message.
     *
     * @param id message identifier.
     * @param channelId channel identifier.
     * @param content stored value.
     */
    private record Row(UUID id, UUID channelId, String content) {
    }
}
