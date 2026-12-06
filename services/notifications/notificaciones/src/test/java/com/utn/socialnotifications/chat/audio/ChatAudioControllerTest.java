package com.utn.socialnotifications.chat.audio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;

/** Uploading, sending and downloading a voice note. */
class ChatAudioControllerTest {

    private final ChatAudioService service = mock(ChatAudioService.class);
    private final ChatAudioController controller = new ChatAudioController(service);

    private final UUID channel = UUID.randomUUID();
    private final UUID user = UUID.randomUUID();

    @Test
    void uploadsAndSendsForTheCaller() {
        final MockMultipartFile file = new MockMultipartFile("file", "a.webm", "audio/webm", new byte[] {1});
        final AudioAttachmentResponse uploaded = mock(AudioAttachmentResponse.class);
        final SendAudioMessageRequest request = mock(SendAudioMessageRequest.class);
        final AudioMessageResponse sent = mock(AudioMessageResponse.class);
        when(service.upload(channel, user, file, 1200)).thenReturn(uploaded);
        when(service.send(channel, user, request)).thenReturn(sent);

        assertThat(controller.upload(channel, user, file, 1200)).isSameAs(uploaded);
        assertThat(controller.send(channel, user, request)).isSameAs(sent);
    }

    @Test
    void downloadsInlineWithItsTypeSizeAndASafeName() {
        final ChatAudioAttachment audio = attachment("nota\"\r\n.webm");
        final Resource body = new ByteArrayResource(new byte[] {1, 2, 3});
        when(service.download(audio.getId(), user)).thenReturn(new ChatAudioService.AudioDownload(audio, body));

        final ResponseEntity<Resource> response = controller.download(audio.getId(), user);

        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.parseMediaType("audio/webm"));
        assertThat(response.getHeaders().getContentLength()).isEqualTo(3L);
        assertThat(response.getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .isEqualTo("inline; filename=\"nota___.webm\"");
        assertThat(response.getBody()).isSameAs(body);
    }

    @Test
    void anUnnamedNoteIsNamedAfterItsId() {
        final ChatAudioAttachment audio = attachment(null);
        when(service.download(audio.getId(), user))
                .thenReturn(new ChatAudioService.AudioDownload(audio, new ByteArrayResource(new byte[3])));

        assertThat(controller.download(audio.getId(), user).getHeaders().getFirst(HttpHeaders.CONTENT_DISPOSITION))
                .isEqualTo("inline; filename=\"" + audio.getId() + ".webm\"");
    }

    private ChatAudioAttachment attachment(final String name) {
        return new ChatAudioAttachment(UUID.randomUUID(), channel, user, "k", name, "audio/webm", 3L, 1000,
                Instant.parse("2026-10-30T12:00:00Z"));
    }
}
