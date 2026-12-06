package com.utn.socialnotifications.notifications.externalgroup;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/**
 * Telegram group and Discord channel configured for one course.
 */
@Entity
@Table(name = "course_external_group")
public class CourseExternalGroup {

    /** Invite URL column length. */
    public static final int URL_LENGTH = 1024;

    /** Telegram chat id column length. */
    public static final int CHAT_ID_LENGTH = 32;

    /** Thread identifier column length. */
    public static final int THREAD_ID_LENGTH = 64;

    /** Thread name column length. */
    public static final int THREAD_NAME_LENGTH = 120;

    /** Status column length. */
    public static final int STATUS_LENGTH = 24;

    /** Course this row belongs to. */
    @Id
    @Column(name = "course_id", nullable = false, updatable = false)
    private UUID courseId;

    /** Group chat the bot posts into. Null until a bind code is confirmed. */
    @Column(name = "telegram_chat_id", length = CHAT_ID_LENGTH)
    private String telegramChatId;

    /** Telegram forum topic/thread identifier. */
    @Column(name = "telegram_thread_id")
    private Long telegramThreadId;

    /** Invite students open to join the Telegram group. */
    @Column(name = "telegram_invite_url", length = URL_LENGTH)
    private String telegramInviteUrl;

    /** Discord guild the faculty bot was invited to. */
    @Column(name = "discord_guild_id", length = THREAD_ID_LENGTH)
    private String discordGuildId;

    /** Discord text channel the faculty bot posts into. */
    @Column(name = "discord_channel_id", length = THREAD_ID_LENGTH)
    private String discordChannelId;

    /** Invite students open to join the Discord server. */
    @Column(name = "discord_invite_url", length = URL_LENGTH)
    private String discordInviteUrl;

    /** Discord forum or channel thread identifier. */
    @Column(name = "discord_thread_id", length = THREAD_ID_LENGTH)
    private String discordThreadId;

    /** Discord thread name. */
    @Column(name = "discord_thread_name", length = THREAD_NAME_LENGTH)
    private String discordThreadName;

    /** External group status (e.g. ACTIVE, CLOSED). */
    @Column(name = "status", nullable = false, length = STATUS_LENGTH)
    private String status = "ACTIVE";

    /** Timestamp when the group was closed/archived. */
    @Column(name = "closed_at")
    private Instant closedAt;

    /** User who closed/archived the group. */
    @Column(name = "closed_by")
    private UUID closedBy;

    /** Last change timestamp. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Professor who last changed the row. */
    @Column(name = "updated_by", nullable = false)
    private UUID updatedBy;

    /**
     * Required by JPA.
     */
    protected CourseExternalGroup() {
        // Required by JPA.
    }

    /**
     * Creates an empty configuration for a course.
     *
     * @param course course identifier.
     * @param professor professor applying the change.
     * @param when change timestamp.
     */
    public CourseExternalGroup(final UUID course, final UUID professor, final Instant when) {
        this.courseId = course;
        this.updatedBy = professor;
        this.updatedAt = when;
    }

    /**
     * Gets the course this row belongs to.
     *
     * @return course identifier.
     */
    public UUID getCourseId() {
        return courseId;
    }

    /**
     * Gets the bound Telegram chat id.
     *
     * @return chat id, or null until the bot is added.
     */
    public String getTelegramChatId() {
        return telegramChatId;
    }

    /**
     * Stores the group the bot will post into.
     *
     * @param chatId Telegram chat id.
     */
    public void setTelegramChatId(final String chatId) {
        this.telegramChatId = chatId;
    }

    /**
     * Gets the Telegram invite shown to students.
     *
     * @return invite URL, or null.
     */
    public String getTelegramInviteUrl() {
        return telegramInviteUrl;
    }

    /**
     * Stores or clears the Telegram invite.
     *
     * @param inviteUrl invite URL, or null to clear it.
     */
    public void setTelegramInviteUrl(final String inviteUrl) {
        this.telegramInviteUrl = inviteUrl;
    }

    /**
     * Gets the Discord guild the bot was invited to.
     *
     * @return guild snowflake, or null.
     */
    public String getDiscordGuildId() {
        return discordGuildId;
    }

    /**
     * Stores or clears the Discord guild.
     *
     * @param guildId guild snowflake, or null to clear it.
     */
    public void setDiscordGuildId(final String guildId) {
        this.discordGuildId = guildId;
    }

    /**
     * Gets the Discord channel the bot posts into.
     *
     * @return channel snowflake, or null.
     */
    public String getDiscordChannelId() {
        return discordChannelId;
    }

    /**
     * Stores or clears the Discord channel.
     *
     * @param channelId channel snowflake, or null to clear it.
     */
    public void setDiscordChannelId(final String channelId) {
        this.discordChannelId = channelId;
    }

    /**
     * Gets the Discord invite shown to students.
     *
     * @return invite URL, or null.
     */
    public String getDiscordInviteUrl() {
        return discordInviteUrl;
    }

    /**
     * Stores or clears the Discord invite.
     *
     * @param inviteUrl invite URL, or null to clear it.
     */
    public void setDiscordInviteUrl(final String inviteUrl) {
        this.discordInviteUrl = inviteUrl;
    }

    /**
     * Gets the Telegram thread identifier.
     *
     * @return thread identifier, or null.
     */
    public Long getTelegramThreadId() {
        return telegramThreadId;
    }

    /**
     * Sets the Telegram thread identifier.
     *
     * @param threadId thread identifier, or null.
     */
    public void setTelegramThreadId(final Long threadId) {
        this.telegramThreadId = threadId;
    }

    /**
     * Gets the Discord thread identifier.
     *
     * @return thread identifier, or null.
     */
    public String getDiscordThreadId() {
        return discordThreadId;
    }

    /**
     * Sets the Discord thread identifier.
     *
     * @param threadId thread identifier, or null.
     */
    public void setDiscordThreadId(final String threadId) {
        this.discordThreadId = threadId;
    }

    /**
     * Gets the Discord thread name.
     *
     * @return thread name, or null.
     */
    public String getDiscordThreadName() {
        return discordThreadName;
    }

    /**
     * Sets the Discord thread name.
     *
     * @param threadName thread name, or null.
     */
    public void setDiscordThreadName(final String threadName) {
        this.discordThreadName = threadName;
    }

    /**
     * Gets the external group lifecycle status.
     *
     * @return lifecycle status (e.g. ACTIVE, CLOSED).
     */
    public String getStatus() {
        return status;
    }

    /**
     * Sets the external group lifecycle status.
     *
     * @param newStatus lifecycle status.
     */
    public void setStatus(final String newStatus) {
        this.status = newStatus;
    }

    /**
     * Gets when the group was closed.
     *
     * @return closure timestamp, or null.
     */
    public Instant getClosedAt() {
        return closedAt;
    }

    /**
     * Sets when the group was closed.
     *
     * @param when closure timestamp, or null.
     */
    public void setClosedAt(final Instant when) {
        this.closedAt = when;
    }

    /**
     * Gets who closed the group.
     *
     * @return user identifier, or null.
     */
    public UUID getClosedBy() {
        return closedBy;
    }

    /**
     * Sets who closed the group.
     *
     * @param who user identifier, or null.
     */
    public void setClosedBy(final UUID who) {
        this.closedBy = who;
    }

    /**
     * Gets the last change timestamp.
     *
     * @return change timestamp.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /**
     * Gets the professor who last changed the row.
     *
     * @return professor identifier.
     */
    public UUID getUpdatedBy() {
        return updatedBy;
    }

    /**
     * Records who changed the row and when.
     *
     * @param professor professor applying the change.
     * @param when change timestamp.
     */
    public void touch(final UUID professor, final Instant when) {
        this.updatedBy = professor;
        this.updatedAt = when;
    }

    /**
     * Reports whether a Telegram group is bound.
     *
     * @return true when a chat id is stored.
     */
    public boolean isTelegramReady() {
        return telegramChatId != null && !telegramChatId.isBlank();
    }

    /**
     * Reports whether the faculty bot has a guild and a channel.
     *
     * @return true when both Discord snowflakes are stored.
     */
    public boolean isDiscordReady() {
        return discordGuildId != null && !discordGuildId.isBlank()
                && discordChannelId != null && !discordChannelId.isBlank();
    }
}
