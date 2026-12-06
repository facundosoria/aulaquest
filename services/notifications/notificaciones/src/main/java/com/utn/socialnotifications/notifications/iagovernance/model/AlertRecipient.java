package com.utn.socialnotifications.notifications.iagovernance.model;

import java.util.Objects;
import java.util.UUID;

/**
 * Who an AI-governance alert is addressed to, and as which role.
 *
 * <p>Keeping both together makes it impossible to record an identifier with the wrong role.
 *
 * @param id docente titular or admin identifier.
 * @param type role the alert is addressed to.
 */
@SuppressWarnings("PMD.CommentSize")
public record AlertRecipient(UUID id, GovernanceRecipientType type) {

    /**
     * Validates the recipient.
     *
     * @param id recipient identifier.
     * @param type recipient role.
     */
    public AlertRecipient {
        Objects.requireNonNull(id, "recipientId must not be null");
        Objects.requireNonNull(type, "recipientType must not be null");
    }

    /**
     * Builds a recipient addressed as the docente titular.
     *
     * @param docenteId docente identifier.
     * @return the recipient.
     */
    public static AlertRecipient docente(final UUID docenteId) {
        return new AlertRecipient(docenteId, GovernanceRecipientType.DOCENTE);
    }

    /**
     * Builds a recipient addressed as a platform administrator.
     *
     * @param adminId admin identifier.
     * @return the recipient.
     */
    public static AlertRecipient admin(final UUID adminId) {
        return new AlertRecipient(adminId, GovernanceRecipientType.ADMIN);
    }
}
