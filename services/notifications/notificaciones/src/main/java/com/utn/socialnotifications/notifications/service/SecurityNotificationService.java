package com.utn.socialnotifications.notifications.service;

import com.utn.socialnotifications.notifications.dto.PasswordChangedEvent;

/**
 * Contract for generating and dispatching security-related notifications.
 */
public interface SecurityNotificationService {

    /**
     * Processes a password change event and generates an atomic in-app notification.
     *
     * @param event password changed event details.
     */
    void processPasswordChange(PasswordChangedEvent event);
}
