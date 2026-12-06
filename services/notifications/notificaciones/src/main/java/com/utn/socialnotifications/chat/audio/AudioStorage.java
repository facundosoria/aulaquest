package com.utn.socialnotifications.chat.audio;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.springframework.core.io.Resource;
import org.springframework.web.multipart.MultipartFile;

/**
 * Storage seam for chat audio files.
 */
public interface AudioStorage {

    /**
     * Stores a file.
     *
     * @param attachmentId attachment identifier.
     * @param file uploaded file.
     * @return the storage key.
     */
    String store(UUID attachmentId, MultipartFile file);

    /**
     * Loads a stored file.
     *
     * @param storageKey key returned by {@link #store}.
     * @return the resource.
     */
    Resource load(String storageKey);

    /**
     * Deletes a stored file.
     *
     * @param storageKey key returned by {@link #store}.
     */
    void delete(String storageKey);

    /**
     * Lists the keys of the files currently stored.
     *
     * @return storage keys.
     */
    List<String> listKeys();

    /**
     * Streams the keys of the files currently stored.
     *
     * @return stream of storage keys.
     */
    default Stream<String> streamKeys() {
        return listKeys().stream();
    }

    /**
     * Returns the last modification time of one stored file.
     *
     * @param storageKey key returned by {@link #store}.
     * @return last modification instant.
     */
    Instant lastModified(String storageKey);
}
