package com.utn.socialnotifications.notifications.useraccount;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Persists a user's 1:1 external channel links and category preferences.
 */
@Entity
@Table(name = "user_external_account")
public class UserExternalAccount {

    /** Maximum Telegram chat id length. */
    public static final int CHAT_ID_LENGTH = 32;

    /** Maximum Discord snowflake length. */
    public static final int SNOWFLAKE_LENGTH = 64;

    /** Maximum categories CSV length. */
    public static final int CATEGORIES_LENGTH = 256;

    /** Owner user identifier (from users microservice). */
    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    /** Telegram private chat identifier. */
    @Column(name = "telegram_chat_id", length = CHAT_ID_LENGTH)
    private String telegramChatId;

    /** Discord user snowflake from OAuth identify. */
    @Column(name = "discord_user_id", length = SNOWFLAKE_LENGTH, unique = true)
    private String discordUserId;

    /** Cached DM channel snowflake. Optional; created on first 1:1 send. */
    @Column(name = "discord_dm_channel_id", length = SNOWFLAKE_LENGTH)
    private String discordDmChannelId;

    /** Timestamp when Discord last refused a 1:1 DM with 403 (for example, no mutual server). */
    @Column(name = "discord_dm_refused_at")
    private Instant discordDmRefusedAt;

    /** Comma-separated categories enabled for Telegram. */
    @Column(name = "telegram_categories", length = CATEGORIES_LENGTH)
    private String telegramCategories;

    /** Comma-separated categories enabled for Discord. */
    @Column(name = "discord_categories", length = CATEGORIES_LENGTH)
    private String discordCategories;

    /** First link timestamp. */
    @Column(name = "linked_at", nullable = false)
    private Instant linkedAt;

    /** Last update timestamp. */
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Required by JPA.
     */
    protected UserExternalAccount() {
        // Required by JPA.
    }

    /**
     * Creates a new user external account.
     *
     * @param ownerId owner user identifier.
     * @param creationTime creation timestamp.
     */
    public UserExternalAccount(final UUID ownerId, final Instant creationTime) {
        this.userId = Objects.requireNonNull(ownerId, "ownerId is required");
        this.linkedAt = Objects.requireNonNull(creationTime, "creationTime is required");
        this.updatedAt = creationTime;
    }

    /**
     * Returns the user identifier.
     *
     * @return user id.
     */
    public UUID getUserId() {
        return userId;
    }

    /**
     * Returns the Telegram chat id.
     *
     * @return chat id or null.
     */
    public String getTelegramChatId() {
        return telegramChatId;
    }

    /**
     * Sets the Telegram chat id.
     *
     * @param chatId Telegram chat id.
     */
    public void setTelegramChatId(final String chatId) {
        this.telegramChatId = chatId;
    }

    /**
     * Returns the Discord user snowflake.
     *
     * @return user id or null.
     */
    public String getDiscordUserId() {
        return discordUserId;
    }

    /**
     * Sets the Discord user snowflake.
     *
     * @param userSnowflake Discord user id.
     */
    public void setDiscordUserId(final String userSnowflake) {
        this.discordUserId = userSnowflake;
    }

    /**
     * Returns the cached Discord DM channel snowflake.
     *
     * @return channel id or null.
     */
    public String getDiscordDmChannelId() {
        return discordDmChannelId;
    }

    /**
     * Sets the cached Discord DM channel snowflake.
     *
     * @param channelSnowflake Discord DM channel id.
     */
    public void setDiscordDmChannelId(final String channelSnowflake) {
        this.discordDmChannelId = channelSnowflake;
    }

    /**
     * Returns the timestamp when Discord last refused a DM (403 Forbidden).
     *
     * @return timestamp or null.
     */
    public Instant getDiscordDmRefusedAt() {
        return discordDmRefusedAt;
    }

    /**
     * Sets the timestamp when Discord last refused a DM.
     *
     * @param refusedAt timestamp or null when reachable.
     */
    public void setDiscordDmRefusedAt(final Instant refusedAt) {
        this.discordDmRefusedAt = refusedAt;
    }

    /**
     * Returns the raw Telegram categories CSV.
     *
     * @return categories CSV or null.
     */
    public String getTelegramCategories() {
        return telegramCategories;
    }

    /**
     * Sets the raw Telegram categories CSV.
     *
     * @param categories categories CSV.
     */
    public void setTelegramCategories(final String categories) {
        this.telegramCategories = categories;
    }

    /**
     * Returns the raw Discord categories CSV.
     *
     * @return categories CSV or null.
     */
    public String getDiscordCategories() {
        return discordCategories;
    }

    /**
     * Sets the raw Discord categories CSV.
     *
     * @param categories categories CSV.
     */
    public void setDiscordCategories(final String categories) {
        this.discordCategories = categories;
    }

    /**
     * Returns the link timestamp.
     *
     * @return linkedAt.
     */
    public Instant getLinkedAt() {
        return linkedAt;
    }

    /**
     * Returns the update timestamp.
     *
     * @return updatedAt.
     */
    public Instant getUpdatedAt() {
        return updatedAt;
    }

    /**
     * Updates the last modification timestamp.
     *
     * @param moment updated timestamp.
     */
    public void setUpdatedAt(final Instant moment) {
        this.updatedAt = moment;
    }

    /**
     * Reports whether Telegram is currently linked.
     *
     * @return true when chat id is present.
     */
    public boolean isTelegramLinked() {
        return telegramChatId != null && !telegramChatId.isBlank();
    }

    /**
     * Reports whether Discord is currently linked.
     *
     * @return true when an OAuth Discord user id is present.
     */
    public boolean isDiscordLinked() {
        return discordUserId != null && !discordUserId.isBlank();
    }

    /**
     * Returns the enabled Telegram categories as a set of strings.
     *
     * @return set of category names.
     */
    public Set<String> getTelegramCategoriesSet() {
        return parseCategories(telegramCategories);
    }

    /**
     * Returns the enabled Discord categories as a set of strings.
     *
     * @return set of category names.
     */
    public Set<String> getDiscordCategoriesSet() {
        return parseCategories(discordCategories);
    }

    /**
     * Checks if Telegram is enabled for a given category.
     *
     * @param category category to check.
     * @return true when Telegram is linked and category is enabled.
     */
    public boolean isTelegramEnabledFor(final NotificationCategory category) {
        return isTelegramLinked() && category != null && getTelegramCategoriesSet().contains(category.name());
    }

    /**
     * Checks if Discord is enabled for a given category.
     *
     * @param category category to check.
     * @return true when Discord is linked and category is enabled.
     */
    public boolean isDiscordEnabledFor(final NotificationCategory category) {
        return isDiscordLinked() && category != null && getDiscordCategoriesSet().contains(category.name());
    }

    private static Set<String> parseCategories(final String csv) {
        if (csv == null || csv.isBlank()) {
            return Collections.emptySet();
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toCollection(TreeSet::new));
    }
}
