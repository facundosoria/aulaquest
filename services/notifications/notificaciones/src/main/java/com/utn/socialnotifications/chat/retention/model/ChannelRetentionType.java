package com.utn.socialnotifications.chat.retention.model;

/**
 * Permitted channel types for academic channel retention (HU 5/2 - T01, RF-CHT-08).
 */
@SuppressWarnings("PMD.CommentSize")
public enum ChannelRetentionType {

    /** Conversation between a student and a teacher. */
    STUDENT_TEACHER,

    /** Conversation between teachers. */
    TEACHER_TEACHER
}
