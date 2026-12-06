package com.utn.socialnotifications.chat.message;

import java.util.Optional;

/**
 * One rule of the send path. A refusal stops the message before moderation.
 */
@FunctionalInterface
public interface AuthorizationRule {

    /**
     * Checks one send attempt.
     *
     * @param context sender and room.
     * @return the refusal, or empty when the rule lets the message pass.
     */
    Optional<DenialReason> check(SendContext context);
}
