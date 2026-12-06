package com.utn.socialnotifications.chat.audio;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Removes audio files that no row references and uploads that were never sent.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public class ChatAudioCleanupJob {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatAudioCleanupJob.class);

    /** Attachments. */
    private final ChatAudioAttachmentRepository attachments;

    /** Storage. */
    private final AudioStorage storage;

    /** Clock. */
    private final Clock clock;

    /** How long an unreferenced file is kept before deletion. */
    private final Duration orphanGrace;

    /** How long an unattached upload is kept. */
    private final Duration unsentTtl;

    /**
     * Creates the job.
     *
     * @param attachmentRepository attachments.
     * @param audioStorage storage.
     * @param serviceClock clock.
     * @param grace orphan grace period.
     * @param ttl unsent upload TTL.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ChatAudioCleanupJob(final ChatAudioAttachmentRepository attachmentRepository,
                               final AudioStorage audioStorage,
                               final Clock serviceClock,
                               @Value("${app.chat.audio.orphan-grace:PT24H}") final Duration grace,
                               @Value("${app.chat.audio.unsent-ttl:PT24H}") final Duration ttl) {
        this.attachments = attachmentRepository;
        this.storage = audioStorage;
        this.clock = serviceClock;
        this.orphanGrace = grace;
        this.unsentTtl = ttl;
    }

    /** Runs the cleanup on the configured interval. */
    @Scheduled(fixedDelayString = "${app.chat.audio.cleanup-interval-ms:86400000}")
    public void run() {
        cleanup();
    }

    /** Deletes orphan files and unsent uploads. */
    @Transactional
    public void cleanup() {
        final Instant now = clock.instant();
        deleteUnsent(now.minus(unsentTtl));
        deleteOrphanFiles(now.minus(orphanGrace));
    }

    private void deleteUnsent(final Instant cutoff) {
        for (ChatAudioAttachment attachment : attachments.findByMessageIdIsNullAndCreatedAtBefore(cutoff)) {
            try {
                storage.delete(attachment.getStorageKey());
            } catch (RuntimeException ex) {
                LOGGER.warn("Could not delete unsent audio file {}", attachment.getStorageKey(), ex);
            }
            attachments.delete(attachment);
        }
    }

    private void deleteOrphanFiles(final Instant cutoff) {
        try (Stream<String> keys = storage.streamKeys()) {
            keys.forEach(key -> {
                if (isKnown(key)) {
                    return;
                }
                try {
                    if (storage.lastModified(key).isBefore(cutoff)) {
                        storage.delete(key);
                    }
                } catch (RuntimeException ex) {
                    LOGGER.warn("Could not inspect or delete orphan audio file {}", key, ex);
                }
            });
        } catch (RuntimeException ex) {
            LOGGER.warn("Could not stream audio files during cleanup", ex);
        }
    }

    private boolean isKnown(final String key) {
        if (attachments.existsByStorageKey(key)) {
            return true;
        }
        final int lastSlash = key.lastIndexOf('/');
        if (lastSlash >= 0) {
            final String flatKey = key.substring(lastSlash + 1);
            return attachments.existsByStorageKey(flatKey);
        }
        return false;
    }
}
