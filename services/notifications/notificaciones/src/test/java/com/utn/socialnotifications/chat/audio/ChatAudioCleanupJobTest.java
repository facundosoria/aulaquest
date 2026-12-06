package com.utn.socialnotifications.chat.audio;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class ChatAudioCleanupJobTest {

    private final ChatAudioAttachmentRepository attachments = mock(ChatAudioAttachmentRepository.class);
    private final AudioStorage storage = mock(AudioStorage.class);
    private final Instant now = Instant.parse("2026-10-25T12:00:00Z");
    private final ChatAudioCleanupJob job = new ChatAudioCleanupJob(attachments, storage,
            Clock.fixed(now, ZoneOffset.UTC), Duration.ofHours(24), Duration.ofHours(24));

    @Test
    void deletesUnsentUploadsAndOrphanFiles() {
        final ChatAudioAttachment unsent = mock(ChatAudioAttachment.class);
        when(unsent.getStorageKey()).thenReturn("unsent.webm");
        when(attachments.findByMessageIdIsNullAndCreatedAtBefore(any())).thenReturn(List.of(unsent));
        when(storage.streamKeys()).thenReturn(Stream.of("keep.webm", "orphan.webm"));
        when(attachments.existsByStorageKey("keep.webm")).thenReturn(true);
        when(attachments.existsByStorageKey("orphan.webm")).thenReturn(false);
        when(storage.lastModified("orphan.webm")).thenReturn(now.minus(Duration.ofDays(2)));

        job.cleanup();

        verify(storage).delete("unsent.webm");
        verify(attachments).delete(unsent);
        verify(storage).delete("orphan.webm");
        verify(storage, never()).listKeys();
        verify(attachments, never()).findAllStorageKeys();
    }

    @Test
    void retainsKnownShardedFileWhenKeyInDbIsFlat() {
        when(attachments.findByMessageIdIsNullAndCreatedAtBefore(any())).thenReturn(List.of());
        when(storage.streamKeys()).thenReturn(Stream.of("ab/cd/audio.webm", "12/34/orphan.webm"));
        when(attachments.existsByStorageKey("ab/cd/audio.webm")).thenReturn(false);
        when(attachments.existsByStorageKey("audio.webm")).thenReturn(true);
        when(attachments.existsByStorageKey("12/34/orphan.webm")).thenReturn(false);
        when(attachments.existsByStorageKey("orphan.webm")).thenReturn(false);
        when(storage.lastModified("12/34/orphan.webm")).thenReturn(now.minus(Duration.ofDays(2)));

        job.cleanup();

        verify(storage).delete("12/34/orphan.webm");
        verify(storage, never()).delete("ab/cd/audio.webm");
        verify(storage, never()).listKeys();
        verify(attachments, never()).findAllStorageKeys();
    }
}
