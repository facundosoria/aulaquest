package com.utn.socialnotifications.chat.message;

import com.utn.socialnotifications.chat.message.thread.ThreadContext;
import com.utn.socialnotifications.chat.service.ModerationService;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wiring of the send path.
 */
@Configuration
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public class MessageConfig {

    /**
     * Moderation of the send path: wraps the moderation service with {@link TimeboxedModeration}
     * so slow or hanging evaluations are fail-closed deferred to keep the HTTP send path fast and resilient.
     *
     * @param moderationService the moderation service.
     * @param timeoutMs time budget in ms before deferring evaluation.
     * @return the moderation port.
     */
    @Bean
    public ModerationPort moderationPort(
            final ModerationService moderationService,
            @Value("${app.chat.moderation.llm.timeout-ms:2500}") final long timeoutMs) {
        final ModerationPort underlying = new ModerationPort() {
            @Override
            public ModerationVerdict moderate(final UUID messageId, final String content,
                                               final ThreadContext context) {
                return moderationService.moderateMessage(messageId, content, context);
            }

            @Override
            public ModerationVerdict moderate(final UUID messageId, final UUID courseCohortId,
                                               final UUID senderId, final String content,
                                               final ThreadContext context) {
                return moderationService.moderateMessage(
                        messageId,
                        courseCohortId != null ? courseCohortId.toString() : null,
                        senderId != null ? senderId.toString() : null,
                        content,
                        context);
            }

            @Override
            public void persistPendingIncident(final UUID messageId) {
                moderationService.persistPendingIncident(messageId);
            }

            @Override
            public com.utn.socialnotifications.chat.moderation.model.ModerationSeverity lastSeverity(
                    final UUID messageId) {
                return moderationService.getLastSeverity(messageId);
            }
        };
        return new TimeboxedModeration(underlying, Duration.ofMillis(timeoutMs));
    }
}
