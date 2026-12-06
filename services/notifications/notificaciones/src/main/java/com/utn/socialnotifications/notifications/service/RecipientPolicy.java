package com.utn.socialnotifications.notifications.service;

import java.util.Map;

/**
 * Who receives the in-app notification of an event type.
 */
public enum RecipientPolicy {

    /** The student in {@code payload.studentId}. */
    STUDENT(true, false, false, false),

    /** The student and, when present, the docente in {@code payload.docenteId}. */
    STUDENT_AND_DOCENTE(true, true, false, false),

    /** The docente in {@code payload.docenteId} and every configured admin. */
    DOCENTE_AND_ADMINS(false, true, true, false),

    /** Every configured admin. */
    ADMINS(false, false, true, false),

    /** The user in {@code payload.recipient_user_id}, student or docente (G08). */
    RECIPIENT_USER(false, false, false, true),

    /** Only the docente in {@code payload.docenteId} (or {@code docente_id}); never the student. */
    DOCENTE(false, true, false, false);

    /** Policies that differ from {@link #STUDENT}. */
    private static final Map<String, RecipientPolicy> BY_EVENT_TYPE = Map.ofEntries(
            Map.entry("AI_GOVERNANCE_ALERT", DOCENTE_AND_ADMINS),
            Map.entry("RANKING_PERCENTILE_REACHED", STUDENT_AND_DOCENTE),
            Map.entry("DATA_RETENTION_EXPIRING", ADMINS),
            Map.entry("PREAVISO_90D_CONSERVACION", ADMINS),
            Map.entry("VENCIMIENTO_5A_CONSERVACION", ADMINS),
            Map.entry("DRAFT_COURSE_CALIBRATION_MISSING", DOCENTE_AND_ADMINS),
            Map.entry("COMMUNITY_ANSWER_RECEIVED", RECIPIENT_USER),
            Map.entry("COMMUNITY_COMMENT_RECEIVED", RECIPIENT_USER),
            Map.entry("COMMUNITY_ANSWER_ACCEPTED", RECIPIENT_USER),
            Map.entry("COMMUNITY_CONTENT_MODERATED", RECIPIENT_USER),
            Map.entry("COMMUNITY_AGENT_REPLY_READY", RECIPIENT_USER),
            Map.entry("COMMUNITY_REPORTS_PENDING_REMINDER", RECIPIENT_USER),
            Map.entry("COMMUNITY_TEACHER_VALIDATION_CHANGED", RECIPIENT_USER),
            Map.entry("COMMUNITY_REPORT_REVIEWED", RECIPIENT_USER),
            Map.entry("COMMUNITY_MODERATOR_ASSIGNMENT_CHANGED", RECIPIENT_USER),
            Map.entry("COMMUNITY_CONTENT_EDITED", RECIPIENT_USER),
            Map.entry("COMMUNITY_CHALLENGE_RESOLUTIONS_RELEASED", RECIPIENT_USER),
            Map.entry("COMMUNITY_REPORT_CREATED", RECIPIENT_USER),

            Map.entry("MANUAL_CORRECTION_DUE_SOON", RECIPIENT_USER),
            Map.entry("MANUAL_CORRECTION_HANDED_TO_AI", RECIPIENT_USER),
            Map.entry("MANUAL_CORRECTION_WITHOUT_SUGGESTION", RECIPIENT_USER),

            Map.entry("AI_TEACHER_KEY_SUSPENDED", RECIPIENT_USER),
            Map.entry("AI_TEACHER_KEY_NO_BALANCE", RECIPIENT_USER),
            Map.entry("AI_TEACHER_KEY_REPLACED", RECIPIENT_USER),
            Map.entry("AI_TEACHER_KEY_AUTO_DEACTIVATED", RECIPIENT_USER),
            Map.entry("AI_FALLBACK_USED", RECIPIENT_USER),
            Map.entry("AI_FALLBACK_CAP_REACHED", RECIPIENT_USER),
            Map.entry("AI_FUNCTION_MODE_CHANGE_SCHEDULED", RECIPIENT_USER),
            Map.entry("AI_FUNCTION_MODE_CHANGED", RECIPIENT_USER),
            Map.entry("AI_FUNCTION_RETURNED_TO_ORGANIZATION", RECIPIENT_USER),
            Map.entry("AI_GRADING_MOVED_TO_MANUAL", RECIPIENT_USER),

            Map.entry("PRACTICAL_RETEST_FINISHED", DOCENTE)
    );

    /** Whether the student is notified. */
    private final boolean student;

    /** Whether the docente is notified. */
    private final boolean docente;

    /** Whether the configured admins are notified. */
    private final boolean admins;

    /** Whether the user in {@code payload.recipient_user_id} is notified. */
    private final boolean recipientUser;

    RecipientPolicy(final boolean notifyStudent, final boolean notifyDocente, final boolean notifyAdmins,
                    final boolean notifyRecipientUser) {
        this.student = notifyStudent;
        this.docente = notifyDocente;
        this.admins = notifyAdmins;
        this.recipientUser = notifyRecipientUser;
    }

    /**
     * Resolves the policy of an event type.
     *
     * @param eventType event type from the envelope.
     * @return the policy; {@link #STUDENT} when the type has no specific one.
     */
    public static RecipientPolicy forEventType(final String eventType) {
        return BY_EVENT_TYPE.getOrDefault(eventType, STUDENT);
    }

    /**
     * Whether the student is notified.
     *
     * @return true when the student receives it.
     */
    public boolean notifiesStudent() {
        return student;
    }

    /**
     * Whether the docente is notified.
     *
     * @return true when the docente receives it.
     */
    public boolean notifiesDocente() {
        return docente;
    }

    /**
     * Whether the configured admins are notified.
     *
     * @return true when the admins receive it.
     */
    public boolean notifiesAdmins() {
        return admins;
    }

    /**
     * Whether the user in {@code payload.recipient_user_id} is notified.
     *
     * @return true when the explicit recipient receives it.
     */
    public boolean notifiesRecipientUser() {
        return recipientUser;
    }
}
