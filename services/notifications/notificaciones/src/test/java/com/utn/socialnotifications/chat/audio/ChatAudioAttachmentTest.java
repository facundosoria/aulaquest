package com.utn.socialnotifications.chat.audio;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** An uploaded voice note, before and after it is sent as a message. */
class ChatAudioAttachmentTest {

    private static final Instant AT = Instant.parse("2026-10-30T12:00:00Z");

    @Test
    void keepsWhatWasUploaded() {
        final UUID id = UUID.randomUUID();
        final UUID channel = UUID.randomUUID();
        final UUID uploader = UUID.randomUUID();

        final ChatAudioAttachment audio = new ChatAudioAttachment(id, channel, uploader, "k/1.webm", "nota.webm",
                "audio/webm", 2048L, 1500, AT);

        assertThat(audio.getId()).isEqualTo(id);
        assertThat(audio.getChannelId()).isEqualTo(channel);
        assertThat(audio.getUploaderId()).isEqualTo(uploader);
        assertThat(audio.getStorageKey()).isEqualTo("k/1.webm");
        assertThat(audio.getOriginalFilename()).isEqualTo("nota.webm");
        assertThat(audio.getMimeType()).isEqualTo("audio/webm");
        assertThat(audio.getSizeBytes()).isEqualTo(2048L);
        assertThat(audio.getDurationMs()).isEqualTo(1500);
        assertThat(audio.getCreatedAt()).isEqualTo(AT);
        assertThat(audio.getMessageId()).isNull();
    }

    @Test
    void sendingItLinksTheMessageAndMayCorrectTheDuration() {
        final UUID message = UUID.randomUUID();
        final ChatAudioAttachment audio = upload();

        audio.attachTo(message, 1800);

        assertThat(audio.getMessageId()).isEqualTo(message);
        assertThat(audio.getDurationMs()).isEqualTo(1800);
    }

    @Test
    void anUnknownOrNegativeDurationKeepsTheUploadedOne() {
        final ChatAudioAttachment audio = upload();

        audio.attachTo(UUID.randomUUID(), null);
        assertThat(audio.getDurationMs()).isEqualTo(1500);

        audio.attachTo(UUID.randomUUID(), -1);
        assertThat(audio.getDurationMs()).isEqualTo(1500);
    }

    @Test
    void canBeLinkedWithoutADuration() {
        final UUID message = UUID.randomUUID();
        final ChatAudioAttachment audio = upload();

        audio.attachTo(message);

        assertThat(audio.getMessageId()).isEqualTo(message);
        assertThat(audio.getDurationMs()).isEqualTo(1500);
    }

    private static ChatAudioAttachment upload() {
        return new ChatAudioAttachment(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), "k", "a.webm",
                "audio/webm", 10L, 1500, AT);
    }
}
