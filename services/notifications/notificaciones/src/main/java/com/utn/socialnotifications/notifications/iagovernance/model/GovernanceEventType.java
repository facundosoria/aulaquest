package com.utn.socialnotifications.notifications.iagovernance.model;

/**
 * Kind of AI-governance condition that produced an alert.
 *
 * <p>Values follow the contract of the V10 migration
 * (ENUM {@code CURSO_SIN_CALIBRACION|DESVIO_RECALIBRACION}).
 */
@SuppressWarnings("PMD.CommentSize")
public enum GovernanceEventType {

    /** A draft course is about to start without an approved AI calibration (RF-IA-36b). */
    CURSO_SIN_CALIBRACION,

    /** Periodic re-calibration reported a deviation above the tolerated threshold (RF-IA-32). */
    DESVIO_RECALIBRACION
}
