package com.utn.socialnotifications.notifications.useraccount;

/**
 * Functional categories for personal user notifications (1:1).
 */
public enum NotificationCategory {

    /** Grades, academic evaluations and feedback. */
    GRADES,

    /** Published challenges, submissions and ranking percentile events. */
    CHALLENGES,

    /** Academic risk, dropout alerts, inactivity and deadlines. */
    ALERTS,

    /** Direct chat messages, course mentions and appeal resolutions. */
    CHAT,

    /** Marketplace bids, outbids, wins and sales. */
    MARKET,

    /** Answers, comments and moderation of one's own community posts. */
    COMMUNITY,

    /** Institutional, AI governance and system announcements. */
    SYSTEM;

    /**
     * PAL in-app category that owns this 1:1 bucket.
     *
     * @return MENSAJES, DESAFIOS, NOTAS, SUBASTAS, COMUNIDAD or SISTEMA.
     */
    public String palCode() {
        return switch (this) {
            case CHAT -> "MENSAJES";
            case CHALLENGES -> "DESAFIOS";
            case GRADES -> "NOTAS";
            case ALERTS -> "SISTEMA";
            case MARKET -> "SUBASTAS";
            case COMMUNITY -> "COMUNIDAD";
            case SYSTEM -> "SISTEMA";
        };
    }
}
