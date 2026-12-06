package com.utn.socialnotifications.notifications.iagovernance.model;

/**
 * Role an AI-governance alert was addressed to.
 *
 * <p>Students never receive these alerts, so the enum has no value for them.
 */
@SuppressWarnings("PMD.CommentSize")
public enum GovernanceRecipientType {

    /** Course owner (docente titular) of the affected course. */
    DOCENTE,

    /** Platform administrator, with global visibility over every course. */
    ADMIN
}
