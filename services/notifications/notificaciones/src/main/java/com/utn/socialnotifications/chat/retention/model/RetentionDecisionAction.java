package com.utn.socialnotifications.chat.retention.model;

/**
 * Discriminator of administrative retention actions (HU 5/2 - T07).
 */
@SuppressWarnings("PMD.CommentSize")
public enum RetentionDecisionAction {

    /** Administrative decision to extend the channel retention period. */
    EXTENDED,

    /** Administrative decision to request channel anonymization. */
    ANONYMIZATION_REQUESTED
}
