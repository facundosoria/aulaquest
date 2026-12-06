package com.utn.socialnotifications.notifications.iagovernance.model;

/**
 * Severity carried by an AI-governance alert, surfaced in the bell and in the alert text.
 *
 * <p>It also acts as the deduplication discriminator for preventive alerts: the 7-day warning and
 * the 48-hour critical notice are two different rows for the same course and recipient.
 */
@SuppressWarnings("PMD.CommentSize")
public enum GovernanceSeverity {

    /** Preventive warning; there is still time to act before the course starts. */
    ADVERTENCIA,

    /** Critical notice: the deadline is imminent, or a deviation already exceeded the threshold. */
    CRITICA
}
