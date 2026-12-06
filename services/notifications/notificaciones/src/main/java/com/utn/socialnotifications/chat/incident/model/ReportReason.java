package com.utn.socialnotifications.chat.incident.model;

/**
 * Closed catalog of reasons for user message reporting (HU 5/3 - T03, RF-CHT-14).
 */
@SuppressWarnings("PMD.CommentSize")
public enum ReportReason {

    /** Insult, bullying or persistent harassment directed at a person. */
    HARASSMENT,

    /** Sexually explicit or inappropriate content for an academic environment. */
    INAPPROPRIATE_CONTENT,

    /** Discriminatory, hateful or disparaging remarks based on identity or origin. */
    HATE_SPEECH,

    /** Unsolicited commercial advertising or repetitive flooding. */
    SPAM,

    /** Threats, coercion, physical violence or encouragement of self-harm. */
    VIOLENCE,

    /** Other reasons not captured by the main categories. */
    OTHER
}
