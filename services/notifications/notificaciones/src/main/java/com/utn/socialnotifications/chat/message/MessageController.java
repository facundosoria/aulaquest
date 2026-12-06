package com.utn.socialnotifications.chat.message;

import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.web.InvalidChatRequestException;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Entry point of the send message path. A sent message is not edited or deleted: its text is immutable.
 *
 * <p>The author is the caller the gateway vouches for, in the {@code X-User-Id} header. Nothing in the
 * body says who writes.
 */
@RestController
@RequestMapping("${app.chat.api-path:/api/notifications/chat}/channels")
@RequirePermission(value = "notifications.chat.use", legacyRoles = {"STUDENT", "PROFESSOR", "TEACHER"})
@SuppressWarnings("PMD.CommentSize")
public class MessageController {

    /** Header the gateway injects with the identity of the caller. */
    private static final String USER_ID = "X-User-Id";

    /** The send path. */
    private final SendMessageUseCase sendMessage;

    /**
     * Creates the controller.
     *
     * @param useCase the send path.
     */
    @Autowired
    public MessageController(final SendMessageUseCase useCase) {
        this.sendMessage = useCase;
    }

    /**
     * Sends a text message to a channel. Only JSON is accepted.
     *
     * @param channelId destination channel.
     * @param userId caller, from the gateway.
     * @param request the text.
     * @return the stored message.
     */
    @Operation(summary = "Send a message to a channel")
    @ApiResponse(responseCode = "201", description = "Stored and delivered.",
            content = @Content(schema = @Schema(implementation = SentMessageResponse.class)))
    @ApiResponse(responseCode = "200", description = "A retry with the same client_message_id: the message already stored.",
            content = @Content(schema = @Schema(implementation = SentMessageResponse.class)))
    @ApiResponse(responseCode = "202", description = "Kept, not delivered until moderation decides.",
            content = @Content(schema = @Schema(implementation = SentMessageResponse.class)))
    @ApiResponse(responseCode = "400", description = "Refused content. With more than 10 distinct mentions the error is"
            + " VALIDATION_TOO_LONG on the field mentions with max=10, and nothing is stored.",
            content = @Content(mediaType = "application/problem+json", schema = @Schema(ref = "#/components/schemas/Problem"),
                    examples = @ExampleObject(name = "tooManyMentions",
                    value = "{\"type\":\"https://tpi.utn.frc/errors/validation\",\"title\":\"Validation failed\",\"status\":400,"
                            + "\"code\":\"VALIDATION_TOO_LONG\",\"errors\":[{\"field\":\"mentions\","
                            + "\"code\":\"VALIDATION_TOO_LONG\",\"params\":{\"max\":10}}]}")))
    @PostMapping(value = "/{channelId}/messages", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SentMessageResponse> send(@PathVariable("channelId") final UUID channelId,
                                                    @RequestHeader(USER_ID) final UUID userId,
                                                    @RequestBody final SendMessageRequest request) {
        if (request == null) {
            throw InvalidChatRequestException.required("content");
        }
        SendOutcome outcome = sendMessage.submit(new SendMessageCommand(channelId, userId, request.content(),
                request.clientMessageId(), request.parentMessageId(), request.replyType(), request.mentions()));
        return ResponseEntity.status(statusOf(outcome)).body(SentMessageResponse.of(outcome.message()));
    }

    /**
     * 202 when moderation has not decided yet (kept, not delivered); otherwise a retry is not a new
     * resource: 200 with what was stored, 201 only the first time.
     *
     * @param outcome what the send produced.
     * @return the status to answer.
     */
    private static HttpStatus statusOf(final SendOutcome outcome) {
        if (outcome.pending()) {
            return HttpStatus.ACCEPTED;
        }
        return outcome.replayed() ? HttpStatus.OK : HttpStatus.CREATED;
    }
}
