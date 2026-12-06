package com.utn.socialnotifications.chat.audio;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.security.IdentityHeaders;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * HTTP API for chat audio.
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR", "TEACHER"})
@SuppressWarnings("PMD.CommentSize")
public class ChatAudioController {

    /** Audio use cases. */
    private final ChatAudioService service;

    /**
     * Creates the controller.
     *
     * @param audioService audio.
     */
    public ChatAudioController(final ChatAudioService audioService) {
        this.service = audioService;
    }

    /**
     * Uploads an audio file.
     *
     * @param channelId channel.
     * @param userId caller.
     * @param file audio file.
     * @param durationMs duration, or null.
     * @return attachment metadata.
     */
    @PostMapping(value = "/channels/{channelId}/audio", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AudioAttachmentResponse upload(@PathVariable("channelId") final UUID channelId,
                                          @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                          @RequestPart("file") final MultipartFile file,
                                          @RequestParam(name = "duration_ms", required = false) final Integer durationMs) {
        return service.upload(channelId, userId, file, durationMs);
    }

    /**
     * Sends an uploaded file as an audio message.
     *
     * @param channelId channel.
     * @param userId caller.
     * @param request attachment and idempotency key.
     * @return message and attachment metadata.
     */
    @PostMapping("/channels/{channelId}/audio-messages")
    @ResponseStatus(HttpStatus.CREATED)
    public AudioMessageResponse send(@PathVariable("channelId") final UUID channelId,
                                     @RequestHeader(IdentityHeaders.USER_ID) final UUID userId,
                                     @RequestBody final SendAudioMessageRequest request) {
        return service.send(channelId, userId, request);
    }

    /**
     * Serves an audio file to a member.
     *
     * @param attachmentId attachment.
     * @param userId caller.
     * @return the file.
     */
    @GetMapping("/attachments/{attachmentId}")
    public ResponseEntity<org.springframework.core.io.Resource> download(
            @PathVariable("attachmentId") final UUID attachmentId,
            @RequestHeader(IdentityHeaders.USER_ID) final UUID userId) {
        final ChatAudioService.AudioDownload download = service.download(attachmentId, userId);
        final ChatAudioAttachment attachment = download.attachment();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(attachment.getMimeType()))
                .contentLength(attachment.getSizeBytes())
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\""
                        + (attachment.getOriginalFilename() == null ? attachment.getId() + ".webm"
                        : attachment.getOriginalFilename().replaceAll("[\\r\\n\"]", "_")) + "\"")
                .body(download.resource());
    }
}
