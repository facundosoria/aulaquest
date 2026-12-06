package com.utn.socialnotifications.notifications.repository;

import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.filter.NotificationTypeCount;
import com.utn.socialnotifications.notifications.model.UserNotification;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Persistence for per-user in-app notifications (bell, badge and history).
 *
 * <p>Query methods use an explicit {@code @Query} where the entity property ({@code read}) does not
 * match the requested method name ({@code IsRead}), so the exact method names required by the API
 * contract stay stable regardless of the underlying field name.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
public interface UserNotificationRepository extends JpaRepository<UserNotification, UUID>,
        JpaSpecificationExecutor<UserNotification> {

    /**
     * JPQL condition, on alias {@code n}, for a row the bell shows and counts. Chat messages and
     * mentions are stored only for the personal Telegram copy: the chat button counts them. Keep the
     * list equal to {@link UserNotification#CHAT_ONLY_TYPES}.
     */
    String BELL_ROW = "(n.notificationType IS NULL"
            + " OR n.notificationType NOT IN ('CHAT_MESSAGE_SENT', 'CHAT_MENTION'))";

    /**
     * Counts the active notifications of a user per stored type, for the bell filter list.
     *
     * @param userId owner.
     * @return one row per distinct type, {@code null} included.
     */
    @Query("""
            SELECT new com.utn.socialnotifications.notifications.filter.NotificationTypeCount(
                       n.notificationType, COUNT(n), SUM(CASE WHEN n.read = false THEN 1L ELSE 0L END))
            FROM UserNotification n
            WHERE n.userId = :userId
              AND n.archived = false
              AND """ + BELL_ROW + """
            GROUP BY n.notificationType
            """)
    List<NotificationTypeCount> countByType(@Param("userId") UUID userId);

    /**
     * Counts a user's active notifications per type within one organization.
     *
     * @param userId owner.
     * @param organizationId organization identifier.
     * @return one row per distinct type, {@code null} included.
     */
    @Query("""
            SELECT new com.utn.socialnotifications.notifications.filter.NotificationTypeCount(
                       n.notificationType, COUNT(n), SUM(CASE WHEN n.read = false THEN 1L ELSE 0L END))
            FROM UserNotification n
            WHERE n.userId = :userId
              AND n.organizationId = :organizationId
              AND n.archived = false
              AND """ + BELL_ROW + """
            GROUP BY n.notificationType
            """)
    List<NotificationTypeCount> countByType(@Param("userId") UUID userId,
                                            @Param("organizationId") UUID organizationId);

    /**
     * Counts unread notifications for a user. Backed by the {@code idx_user_notifications_unread} index.
     *
     * @param userId owner user identifier.
     * @return unread notification count.
     */
    @Query("SELECT COUNT(n) FROM UserNotification n WHERE n.userId = :userId AND n.read = false AND n.archived = false"
            + " AND " + BELL_ROW)
    long countByUserIdAndIsReadFalse(@Param("userId") UUID userId);

    /**
     * Counts unread notifications scoped to a user and organization.
     *
     * @param userId owner user identifier.
     * @param organizationId owner organization identifier.
     * @return unread notification count within the organization.
     */
    @Query("SELECT COUNT(n) FROM UserNotification n WHERE n.userId = :userId "
            + "AND n.organizationId = :organizationId AND n.read = false AND n.archived = false AND " + BELL_ROW)
    long countByUserIdAndOrganizationIdAndIsReadFalse(@Param("userId") UUID userId,
                                                      @Param("organizationId") UUID organizationId);

    /**
     * Counts every notification (read and unread) owned by a user.
     *
     * @param userId owner user identifier.
     * @return total notification count for that user.
     */
    @Query("SELECT COUNT(n) FROM UserNotification n WHERE n.userId = :userId AND n.archived = false")
    long countByUserId(@Param("userId") UUID userId);

    /**
     * Counts every active notification for a user in one organization.
     *
     * @param userId owner user identifier.
     * @param organizationId owner organization identifier.
     * @return total active notification count within the organization.
     */
    @Query("SELECT COUNT(n) FROM UserNotification n WHERE n.userId = :userId "
            + "AND n.organizationId = :organizationId AND n.archived = false")
    long countByUserIdAndOrganizationId(@Param("userId") UUID userId,
                                        @Param("organizationId") UUID organizationId);

    /**
     * Lists one page of a user's notifications, newest first.
     *
     * <p>Returning {@link Page} makes Spring Data run the count query once, together with the
     * page select, so callers do not issue a second count.
     *
     * @param userId owner user identifier.
     * @param pageable page index and size. Sort is newest first with {@code id} as tie-breaker, the
     *                 same order the filtered query uses.
     * @return the requested page, including total count and navigation flags.
     */
    @Query("""
            SELECT n FROM UserNotification n
            WHERE n.userId = :userId
              AND n.archived = false
              AND """ + BELL_ROW + """
            ORDER BY n.createdAt DESC, n.id DESC
            """)
    Page<UserNotification> findByUserIdOrderByCreatedAtDesc(@Param("userId") UUID userId, Pageable pageable);

    /**
     * Lists a user's active notification page within one organization.
     *
     * @param userId owner user identifier.
     * @param organizationId owner organization identifier.
     * @param pageable page index and size.
     * @return the requested page, including total count and navigation flags.
     */
    @Query("""
            SELECT n FROM UserNotification n
            WHERE n.userId = :userId
              AND n.organizationId = :organizationId
              AND n.archived = false
              AND """ + BELL_ROW + """
            ORDER BY n.createdAt DESC, n.id DESC
            """)
    Page<UserNotification> findByUserIdAndOrganizationIdOrderByCreatedAtDesc(
            @Param("userId") UUID userId, @Param("organizationId") UUID organizationId, Pageable pageable);

    /**
     * Lists active marketplace notifications for a user.
     *
     * @param userId owner user identifier.
     * @param notificationTypes allowed marketplace notification types.
     * @param unreadOnly true to include only unread rows.
     * @param pageable page index and size.
     * @return requested page.
     */
    @Query("""
            SELECT n FROM UserNotification n
            WHERE n.userId = :userId
              AND n.archived = false
              AND n.notificationType IN :notificationTypes
              AND (:unreadOnly = false OR n.read = false)
            ORDER BY n.createdAt DESC
            """)
    Page<UserNotification> findActiveTrades(@Param("userId") UUID userId,
                                            @Param("notificationTypes") Collection<String> notificationTypes,
                                            @Param("unreadOnly") boolean unreadOnly,
                                            Pageable pageable);

    /**
     * Lists active marketplace notifications for one user in one organization.
     *
     * @param userId owner user identifier.
     * @param organizationId owner organization identifier.
     * @param notificationTypes allowed marketplace notification types.
     * @param unreadOnly true to include only unread rows.
     * @param pageable page index and size.
     * @return requested page.
     */
    @Query("""
            SELECT n FROM UserNotification n
            WHERE n.userId = :userId
              AND n.organizationId = :organizationId
              AND n.archived = false
              AND n.notificationType IN :notificationTypes
              AND (:unreadOnly = false OR n.read = false)
            ORDER BY n.createdAt DESC
            """)
    Page<UserNotification> findActiveTrades(@Param("userId") UUID userId,
                                            @Param("organizationId") UUID organizationId,
                                            @Param("notificationTypes") Collection<String> notificationTypes,
                                            @Param("unreadOnly") boolean unreadOnly,
                                            Pageable pageable);

    /**
     * Finds a single notification, scoped to its owner so a user cannot read another user's row.
     *
     * @param id notification identifier.
     * @param userId owner user identifier.
     * @return the notification when it exists and belongs to the user.
     */
    @Query("""
            SELECT n FROM UserNotification n
            WHERE n.id = :id
              AND n.userId = :userId
              AND n.archived = false
            """)
    Optional<UserNotification> findByIdAndUserId(@Param("id") UUID id, @Param("userId") UUID userId);

    /**
     * Finds a row only when both the user and organization match.
     *
     * @param id notification identifier.
     * @param userId owner user identifier.
     * @param organizationId owner organization identifier.
     * @return the notification when it exists and both scopes match.
     */
    @Query("""
            SELECT n FROM UserNotification n
            WHERE n.id = :id
              AND n.userId = :userId
              AND n.organizationId = :organizationId
              AND n.archived = false
            """)
    Optional<UserNotification> findByIdAndUserIdAndOrganizationId(@Param("id") UUID id,
                                                                  @Param("userId") UUID userId,
                                                                  @Param("organizationId") UUID organizationId);

    /**
     * Finds the unread notice of a grouped type for one user and reference, so a new event updates it
     * instead of adding another. A partial unique index keeps it to one row.
     *
     * @param userId recipient.
     * @param organizationId organization owning the notice.
     * @param notificationType notification type.
     * @param referenceKey domain key that groups the notice, such as a challenge id.
     * @return the unread notice, when there is one.
     */
    @Query("""
            SELECT n FROM UserNotification n
            WHERE n.userId = :userId
              AND n.organizationId = :organizationId
              AND n.notificationType = :notificationType
              AND n.referenceKey = :referenceKey
              AND n.read = false
              AND n.archived = false
            """)
    Optional<UserNotification> findUnreadByReference(@Param("userId") UUID userId,
                                                     @Param("organizationId") UUID organizationId,
                                                     @Param("notificationType") String notificationType,
                                                     @Param("referenceKey") String referenceKey);

    /**
     * Finds users whose active auction alerts expired before the supplied time.
     *
     * @param notificationType auction notification type.
     * @param now current timestamp.
     * @return affected user ids.
     */
    @Query("""
            SELECT DISTINCT n.userId FROM UserNotification n
            WHERE n.notificationType = :notificationType
              AND n.archived = false
              AND n.auctionEndsAt IS NOT NULL
              AND n.auctionEndsAt <= :now
            """)
    List<UUID> findUsersWithExpiredAuctionAlerts(@Param("notificationType") String notificationType,
                                                 @Param("now") Instant now);

    /**
     * Finds cache owners with expired alerts, retaining each row's organization scope.
     *
     * @param notificationType auction notification type.
     * @param now current timestamp.
     * @return distinct user and organization pairs affected by the expired alerts.
     */
    @Query("""
            SELECT DISTINCT new com.utn.socialnotifications.notifications.model.NotificationOwner(
                    n.userId, n.organizationId)
            FROM UserNotification n
            WHERE n.notificationType = :notificationType
              AND n.archived = false
              AND n.auctionEndsAt IS NOT NULL
              AND n.auctionEndsAt <= :now
            """)
    List<NotificationOwner> findNotificationOwnersWithExpiredAuctionAlerts(
            @Param("notificationType") String notificationType, @Param("now") Instant now);

    /**
     * Archives active auction alerts whose end timestamp has passed.
     *
     * @param notificationType auction notification type.
     * @param now current timestamp.
     * @return number of archived rows.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE UserNotification n SET n.archived = true
            WHERE n.notificationType = :notificationType
              AND n.archived = false
              AND n.auctionEndsAt IS NOT NULL
              AND n.auctionEndsAt <= :now
            """)
    int archiveExpiredAuctionAlerts(@Param("notificationType") String notificationType,
                                    @Param("now") Instant now);

    /**
     * Finds users with active auction alerts for one market trade item.
     *
     * @param notificationType auction notification type.
     * @param tradeItemId marketplace trade item identifier.
     * @return affected user ids.
     */
    @Query("""
            SELECT DISTINCT n.userId FROM UserNotification n
            WHERE n.notificationType = :notificationType
              AND n.archived = false
              AND n.tradeItemId = :tradeItemId
            """)
    List<UUID> findUsersWithAuctionAlertsForTradeItem(@Param("notificationType") String notificationType,
                                                      @Param("tradeItemId") String tradeItemId);

    /**
     * Finds cache owners with alerts for one trade item in one organization.
     *
     * @param notificationType auction notification type.
     * @param tradeItemId marketplace trade item identifier.
     * @param organizationId organization owning the trade item.
     * @return distinct user and organization pairs affected by the alerts.
     */
    @Query("""
            SELECT DISTINCT new com.utn.socialnotifications.notifications.model.NotificationOwner(
                    n.userId, n.organizationId)
            FROM UserNotification n
            WHERE n.notificationType = :notificationType
              AND n.organizationId = :organizationId
              AND n.archived = false
              AND n.tradeItemId = :tradeItemId
            """)
    List<NotificationOwner> findNotificationOwnersWithAuctionAlertsForTradeItem(
            @Param("notificationType") String notificationType, @Param("tradeItemId") String tradeItemId,
            @Param("organizationId") UUID organizationId);

    /**
     * Archives active auction alerts for one market trade item.
     *
     * @param notificationType auction notification type.
     * @param tradeItemId marketplace trade item identifier.
     * @return number of archived rows.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE UserNotification n SET n.archived = true
            WHERE n.notificationType = :notificationType
              AND n.archived = false
              AND n.tradeItemId = :tradeItemId
            """)
    int archiveAuctionAlertsForTradeItem(@Param("notificationType") String notificationType,
                                         @Param("tradeItemId") String tradeItemId);

    /**
     * Archives active auction alerts for one trade item within one organization.
     *
     * @param notificationType auction notification type.
     * @param tradeItemId marketplace trade item identifier.
     * @param organizationId organization owning the trade item.
     * @return number of archived rows.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE UserNotification n SET n.archived = true
            WHERE n.notificationType = :notificationType
              AND n.organizationId = :organizationId
              AND n.archived = false
              AND n.tradeItemId = :tradeItemId
            """)
    int archiveAuctionAlertsForTradeItemAndOrganizationId(@Param("notificationType") String notificationType,
                                                           @Param("tradeItemId") String tradeItemId,
                                                           @Param("organizationId") UUID organizationId);

    /**
     * Marks every unread notification of a user as read in a single bulk statement.
     *
     * <p>{@code clearAutomatically} detaches the persistence context after the update: a bulk
     * JPQL statement writes directly to the database and does not touch already-loaded managed
     * entities, so without this any {@code UserNotification} fetched earlier in the same
     * transaction (or by id right after this call) would keep returning its stale, pre-update
     * {@code read} flag from the first-level cache instead of the row just written.
     *
     * @param userId owner user identifier.
     */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE UserNotification n SET n.read = true WHERE n.userId = :userId AND n.read = false AND n.archived = false")
    void markAllAsReadByUserId(@Param("userId") UUID userId);

    /**
     * Marks unread notifications as read for one user in one organization.
     *
     * @param userId owner user identifier.
     * @param organizationId owner organization identifier.
     */
    @Modifying(clearAutomatically = true)
    @Query("UPDATE UserNotification n SET n.read = true WHERE n.userId = :userId "
            + "AND n.organizationId = :organizationId AND n.read = false AND n.archived = false")
    void markAllAsReadByUserIdAndOrganizationId(@Param("userId") UUID userId,
                                                @Param("organizationId") UUID organizationId);

    /**
     * Returns which of the given users already got a notification from this event.
     * Used to make a paged fan-out safe to retry.
     *
     * @param sourceEventId event that produced the notifications.
     * @param userIds candidate recipients.
     * @param organizationId organization owning the fan-out.
     * @return the candidates that already have it.
     */
    @Query("""
            SELECT n.userId FROM UserNotification n
            WHERE n.sourceEventId = :sourceEventId
              AND n.userId IN :userIds
              AND n.organizationId = :organizationId
            """)
    List<UUID> findUserIdsNotifiedBy(@Param("sourceEventId") UUID sourceEventId,
                                     @Param("userIds") Collection<UUID> userIds,
                                     @Param("organizationId") UUID organizationId);

    /**
     * Tells whether this user already has a notification of one of these types for this reference.
     *
     * @param userId recipient.
     * @param organizationId organization owning the notice.
     * @param referenceKey domain key, such as a manual grant id.
     * @param notificationTypes accepted notification types.
     * @return {@code true} when such a notification exists.
     */
    boolean existsByUserIdAndOrganizationIdAndReferenceKeyAndNotificationTypeIn(
            UUID userId, UUID organizationId, String referenceKey, Collection<String> notificationTypes);

    /**
     * Finds the users with an active notification of this type for this reference.
     *
     * @param notificationType notification type.
     * @param referenceKey domain key, such as a terms version code.
     * @param organizationId organization owning the notice.
     * @return affected user ids.
     */
    @Query("""
            SELECT DISTINCT n.userId FROM UserNotification n
            WHERE n.notificationType = :notificationType
              AND n.referenceKey = :referenceKey
              AND n.organizationId = :organizationId
              AND n.archived = false
            """)
    List<UUID> findUsersWithActiveReference(@Param("notificationType") String notificationType,
                                            @Param("referenceKey") String referenceKey,
                                            @Param("organizationId") UUID organizationId);

    /**
     * Archives the active notifications of this type for this reference.
     *
     * @param notificationType notification type.
     * @param referenceKey domain key, such as a terms version code.
     * @param organizationId organization owning the notices.
     * @return number of archived rows.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE UserNotification n SET n.archived = true
            WHERE n.notificationType = :notificationType
              AND n.referenceKey = :referenceKey
              AND n.organizationId = :organizationId
              AND n.archived = false
            """)
    int archiveByReference(@Param("notificationType") String notificationType,
                           @Param("referenceKey") String referenceKey,
                           @Param("organizationId") UUID organizationId);

    /**
     * Deletes read notifications created before a cutoff timestamp.
     *
     * @param cutoff oldest allowed creation moment for read notifications.
     * @return count of deleted rows.
     */
    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM UserNotification n WHERE n.read = true AND n.createdAt < :cutoff")
    int deleteReadOlderThan(@Param("cutoff") Instant cutoff);

    /**
     * Deletes all archived notifications created before a cutoff timestamp.
     *
     * @param cutoff oldest allowed creation moment for archived notifications.
     * @return count of deleted rows.
     */
    @Modifying(clearAutomatically = true)
    @Query("DELETE FROM UserNotification n WHERE n.archived = true AND n.createdAt < :cutoff")
    int deleteArchivedOlderThan(@Param("cutoff") Instant cutoff);
}
