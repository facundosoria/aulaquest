package com.utn.socialnotifications.notifications.externalgroup;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * What a student answered to the invite of one course group. The answer is bound to the invite
 * link: when the professor publishes another link, it is a new invitation and no answer covers it.
 */
@Entity
@Table(name = "course_external_invitation_decision")
@SuppressWarnings("PMD.CommentSize")
public class ExternalInvitationDecision {

    /** Longest invite the column keeps, the same as the course row. */
    public static final int INVITE_URL_LENGTH = CourseExternalGroup.URL_LENGTH;

    /** Enum column length. */
    private static final int ENUM_LENGTH = 16;

    /** Answer of the student. */
    public enum Decision {
        /** The student opened the invite. */
        ACCEPTED,
        /** The student turned it down. */
        DECLINED
    }

    /** Row identifier. */
    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    /** Student who answered. */
    @Column(name = "user_id", nullable = false, updatable = false)
    private UUID userId;

    /** Course of the group. */
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Group the invite was for. */
    @Enumerated(EnumType.STRING)
    @Column(name = "channel", nullable = false, updatable = false, length = ENUM_LENGTH)
    private ExternalGroupChannel channel;

    /** Invite the answer applies to. */
    @Column(name = "invite_url", nullable = false, updatable = false, length = INVITE_URL_LENGTH)
    private String inviteUrl;

    /** The answer. */
    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, updatable = false, length = ENUM_LENGTH)
    private Decision decision;

    /** When the student answered. */
    @Column(name = "decided_at", nullable = false, updatable = false)
    private Instant decidedAt;

    /**
     * Required by JPA.
     */
    protected ExternalInvitationDecision() {
        // Required by JPA.
    }

    /**
     * Records an answer.
     *
     * @param rowId row identifier.
     * @param student student who answered.
     * @param course course of the group.
     * @param group group the invite was for.
     * @param invite invite the answer applies to.
     * @param answer the answer.
     * @param when moment of the answer.
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public ExternalInvitationDecision(final UUID rowId, final UUID student, final UUID course,
                                      final ExternalGroupChannel group, final String invite,
                                      final Decision answer, final Instant when) {
        this.id = rowId;
        this.userId = student;
        this.courseId = course;
        this.channel = group;
        this.inviteUrl = invite;
        this.decision = answer;
        this.decidedAt = when;
    }

    /**
     * Gets the student who answered.
     *
     * @return user identifier.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Gets the course of the group.
     *
     * @return course identifier.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets the group the invite was for.
     *
     * @return the channel.
     */
    public ExternalGroupChannel getChannel() {
        return channel;
    }

    /**
     * Gets the invite the answer applies to.
     *
     * @return the invite.
     */
    public String getInviteUrl() {
        return inviteUrl;
    }

    /**
     * Gets the answer.
     *
     * @return accepted or declined.
     */
    public Decision getDecision() {
        return decision;
    }

    /**
     * Gets when the student answered.
     *
     * @return the moment.
     */
    public Instant getDecidedAt() {
        return decidedAt;
    }
}
