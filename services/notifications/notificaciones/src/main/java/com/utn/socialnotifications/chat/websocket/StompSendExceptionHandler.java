package com.utn.socialnotifications.chat.websocket;

import com.utn.socialnotifications.chat.message.ContentRejectedException;
import com.utn.socialnotifications.chat.message.MessageBlockedException;
import com.utn.socialnotifications.chat.message.SendDeniedException;
import com.utn.socialnotifications.chat.message.SendRefusalProblems;
import com.utn.socialnotifications.chat.message.ratelimit.RateLimitedException;
import com.utn.socialnotifications.chat.message.thread.ReplyRejectedException;
import com.utn.socialnotifications.chat.websocket.dto.MessageBlockedFeedbackDTO;
import com.utn.socialnotifications.common.web.Problems;
import java.security.Principal;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.ProblemDetail;
import org.springframework.messaging.handler.annotation.MessageExceptionHandler;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.web.bind.annotation.ControllerAdvice;

/**
 * Turns a send-path refusal into frames for the sender.
 *
 * <p>Every refusal goes out twice: the legacy text frame on {@code /user/queue/errors}, unchanged
 * ({@code "<status> <reason>"}), and the problem in the common error contract as JSON on
 * {@code /user/queue/problems}, the same body the REST path returns. A blocked message keeps its
 * feedback on {@code /user/queue/chat-feedback}, now with {@code code} and {@code params}.
 */
@ControllerAdvice
@SuppressWarnings({"PMD.AtLeastOneConstructor", "deprecation", "PMD.CommentSize"})
public class StompSendExceptionHandler {

    /** Private queue a refused send is answered on as text. A literal, never a pattern. */
    public static final String ERROR_QUEUE = "/queue/errors";

    /** Private queue a refused send is answered on as a JSON problem. A literal, never a pattern. */
    public static final String PROBLEM_QUEUE = "/queue/problems";

    /** Private feedback queue for blocked message notifications (HU 4/4 / T01). */
    public static final String CHAT_FEEDBACK_QUEUE = "/queue/chat-feedback";

    /** Sends the JSON problem to the user. Lazy: the template depends on the broker configuration. */
    private final SimpMessagingTemplate messaging;

    /**
     * Creates the handler.
     *
     * @param messagingTemplate template used for the JSON problem frames.
     */
    public StompSendExceptionHandler(@Lazy final SimpMessagingTemplate messagingTemplate) {
        this.messaging = messagingTemplate;
    }

    /**
     * A rule refused the sender.
     *
     * @param exception refusal.
     * @param user sender.
     * @return status and reason.
     */
    @MessageExceptionHandler(SendDeniedException.class)
    @SendToUser(ERROR_QUEUE)
    public String denied(final SendDeniedException exception, final Principal user) {
        return publish(SendRefusalProblems.denied(exception), user, exception.reason().name());
    }

    /**
     * The text filter refused the content.
     *
     * @param exception refusal.
     * @param user sender.
     * @return status and reason.
     */
    @MessageExceptionHandler(ContentRejectedException.class)
    @SendToUser(ERROR_QUEUE)
    public String rejected(final ContentRejectedException exception, final Principal user) {
        return publish(SendRefusalProblems.rejected(exception), user, exception.reason().name());
    }

    /**
     * A reply that cannot be sent.
     *
     * @param exception refusal.
     * @param user sender.
     * @return status and reason.
     */
    @MessageExceptionHandler(ReplyRejectedException.class)
    @SendToUser(ERROR_QUEUE)
    public String reply(final ReplyRejectedException exception, final Principal user) {
        return publish(SendRefusalProblems.reply(exception), user, exception.reason().name());
    }

    /**
     * The sender is over the rate limit.
     *
     * @param exception refusal.
     * @param user sender.
     * @return status, reason and the seconds to wait.
     */
    @MessageExceptionHandler(RateLimitedException.class)
    @SendToUser(ERROR_QUEUE)
    public String rateLimited(final RateLimitedException exception, final Principal user) {
        return publish(SendRefusalProblems.rateLimited(exception), user,
                "RATE_LIMITED " + exception.retryAfterSeconds());
    }

    /**
     * Moderation blocked the text. Dispatches opaque feedback exclusively to the sender.
     *
     * @param exception refusal.
     * @return opaque feedback payload for the sender.
     */
    @MessageExceptionHandler(MessageBlockedException.class)
    @SendToUser(CHAT_FEEDBACK_QUEUE)
    public MessageBlockedFeedbackDTO blocked(final MessageBlockedException exception) {
        return MessageBlockedFeedbackDTO.standard(
                exception.messageId(),
                exception.clientMessageId(),
                exception.channelId(),
                SendRefusalProblems.blockedParams(exception)
        );
    }

    private String publish(final Problems problem, final Principal user, final String reason) {
        ProblemDetail detail = problem.build((String) null, (String) null);
        if (user != null) {
            messaging.convertAndSendToUser(user.getName(), PROBLEM_QUEUE, Problems.toMap(detail));
        }
        return detail.getStatus() + " " + reason;
    }
}
