package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.notifications.dto.PasswordChangedEvent;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Handles incoming password changed events and triggers security notification workflow.
 */
@Component
@SuppressWarnings("PMD.CommentSize")
public final class PasswordChangedEventHandler {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(PasswordChangedEventHandler.class);

    /** Service responsible for persisting and dispatching security notifications. */
    private final SecurityNotificationService securityNotificationService;

    /**
     * Constructs handler with required security notification service.
     *
     * @param service security notification service.
     */
    public PasswordChangedEventHandler(final SecurityNotificationService service) {
        this.securityNotificationService = Objects.requireNonNull(service, "service must not be null");
    }

    /**
     * Handles password changed event after validating presence of mandatory data.
     *
     * @param event password changed event to handle.
     */
    public void handle(final PasswordChangedEvent event) {
        if (event == null) {
            throw new IllegalArgumentException("PasswordChangedEvent must not be null");
        }
        LOGGER.info("Handling password changed event for student {}", event.studentId());
        securityNotificationService.processPasswordChange(event);
    }
}
