package com.utn.socialnotifications.chat.audio;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Audio attachments.
 */
public interface ChatAudioAttachmentRepository extends JpaRepository<ChatAudioAttachment, UUID> {

    /**
     * Finds the attachment of one message.
     *
     * @param messageId message.
     * @return attachment, if present.
     */
    Optional<ChatAudioAttachment> findByMessageId(UUID messageId);

    /**
     * Finds the attachments of a set of messages.
     *
     * @param messageIds messages.
     * @return attachments.
     */
    List<ChatAudioAttachment> findByMessageIdIn(Collection<UUID> messageIds);

    /**
     * Checks whether an attachment exists with the given storage key.
     *
     * @param storageKey storage key.
     * @return true if an attachment references this key.
     */
    boolean existsByStorageKey(String storageKey);

    /**
     * Lists the storage keys currently referenced by the database.
     *
     * @return storage keys.
     */
    @org.springframework.data.jpa.repository.Query("SELECT a.storageKey FROM ChatAudioAttachment a")
    List<String> findAllStorageKeys();

    /**
     * Finds uploads that were never attached to a message before a cutoff.
     *
     * @param cutoff oldest creation instant to keep.
     * @return attachments without a message.
     */
    List<ChatAudioAttachment> findByMessageIdIsNullAndCreatedAtBefore(Instant cutoff);
}
