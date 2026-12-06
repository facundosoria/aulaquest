package com.utn.socialnotifications.notifications.useraccount;

import com.utn.socialnotifications.notifications.channels.discord.DiscordChannel;
import com.utn.socialnotifications.notifications.channels.telegram.TelegramChannel;
import com.utn.socialnotifications.notifications.dto.UserNotificationDTO;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.preference.model.NotificationChannel;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.stream.NotificationStreamEventType;
import com.utn.socialnotifications.notifications.stream.UserNotificationStreamSignal;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Listens to committed in-app notification signals and dispatches 1:1 notifications to
 * the user's personal Telegram and/or Discord channels according to their category preferences.
 */
@Component
public class UserExternalAccountFanOutListener {

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(UserExternalAccountFanOutListener.class);

    /** User external accounts repository. */
    private final UserExternalAccountRepository accountRepository;

    /** In-app notifications repository. */
    private final UserNotificationRepository notificationRepository;

    /** Telegram channel delivery. */
    private final TelegramChannel telegramChannel;

    /** Discord channel delivery. */
    private final DiscordChannel discordChannel;

    /** PAL category × channel matrix. Null keeps the 1:1 account prefs as the only gate. */
    private final NotificationPreferenceService preferenceService;

    /**
     * Creates the fan-out listener.
     *
     * @param userAccounts user external accounts repository.
     * @param notifications user notifications repository.
     * @param telegram Telegram channel delivery.
     * @param discord Discord channel delivery.
     */
    public UserExternalAccountFanOutListener(final UserExternalAccountRepository userAccounts,
                                             final UserNotificationRepository notifications,
                                             final TelegramChannel telegram,
                                             final DiscordChannel discord) {
        this(userAccounts, notifications, telegram, discord, null);
    }

    /**
     * Creates the fan-out listener with the PAL matrix.
     *
     * @param userAccounts user external accounts repository.
     * @param notifications user notifications repository.
     * @param telegram Telegram channel delivery.
     * @param discord Discord channel delivery.
     * @param preferences PAL category × channel matrix, or {@code null}.
     */
    @Autowired
    public UserExternalAccountFanOutListener(final UserExternalAccountRepository userAccounts,
                                             final UserNotificationRepository notifications,
                                             final TelegramChannel telegram,
                                             final DiscordChannel discord,
                                             @Autowired(required = false)
                                             final NotificationPreferenceService preferences) {
        this.accountRepository = Objects.requireNonNull(userAccounts, "userAccounts is required");
        this.notificationRepository = Objects.requireNonNull(notifications, "notifications is required");
        this.telegramChannel = Objects.requireNonNull(telegram, "telegram is required");
        this.discordChannel = Objects.requireNonNull(discord, "discord is required");
        this.preferenceService = preferences;
    }

    /**
     * Dispatches the notification to personal external channels after the transaction commits.
     *
     * @param signal in-process notification signal.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onNotificationCommitted(final UserNotificationStreamSignal signal) {
        if (signal == null || signal.userId() == null || signal.event() == null) {
            return;
        }
        if (signal.event().type() != NotificationStreamEventType.NOTIFICATION_RECEIVED
                || signal.event().notification() == null) {
            return;
        }
        try {
            dispatch(new NotificationOwner(signal.userId(), signal.organizationId()), signal.event().notification());
        } catch (RuntimeException ex) {
            LOGGER.error("Failed to dispatch 1:1 external notification for userId={}", signal.userId(), ex);
        }
    }

    /** Explicit SYSTEM event types allowed for external 1:1 notification dispatch. */
    private static final Set<String> ALLOWED_SYSTEM_TYPES = Set.of(
            "EXPORT_READY",
            "DATA_RETENTION_EXPIRING",
            "PREAVISO_90D_CONSERVACION",
            "VENCIMIENTO_5A_CONSERVACION",
            "DRAFT_COURSE_CALIBRATION_MISSING",
            "MANUAL_STUDENT_NOTICE_REQUESTED",
            "PASSWORD_CHANGED",
            "COURSE_COHORT_ACTIVATED"
    );

    /**
     * Community event types sent 1:1: those about the person's own posts.
     * Reminders and moderator or teacher notices stay in the bell.
     */
    private static final Set<String> ALLOWED_COMMUNITY_TYPES = Set.of(
            "COMMUNITY_ANSWER_RECEIVED",
            "COMMUNITY_COMMENT_RECEIVED",
            "COMMUNITY_ANSWER_ACCEPTED",
            "COMMUNITY_CONTENT_MODERATED"
    );

    /**
     * The notification as the signal described it, for one that is not stored (yet).
     *
     * @param owner recipient and organization.
     * @param dto notification of the signal.
     * @return an unsaved notification.
     */
    private static UserNotification unsaved(final NotificationOwner owner, final UserNotificationDTO dto) {
        return UserNotification.forEventScoped(
                dto.id(),
                owner,
                dto.title() != null ? dto.title() : "",
                dto.body() != null ? dto.body() : "",
                dto.targetUrl(),
                dto.createdAt() != null ? dto.createdAt() : Instant.now(),
                null);
    }

    /**
     * Text of the external message: the category, the title and the body.
     *
     * @param category category of the notification.
     * @param notification notification to send.
     * @return message text.
     */
    private static String externalText(final NotificationCategory category, final UserNotification notification) {
        String title = notification.getTitle() != null ? notification.getTitle() : "";
        String body = notification.getBody() != null ? notification.getBody() : "";
        return "🔔 [" + category.name() + "] " + title + "\n" + body;
    }

    private void dispatch(final NotificationOwner owner, final UserNotificationDTO dto) {
        final UUID userId = owner.userId();
        Optional<UserExternalAccount> accountOpt = accountRepository.findById(userId);
        if (accountOpt.isEmpty()) {
            return;
        }
        UserExternalAccount account = accountOpt.get();
        if (!account.isTelegramLinked() && !account.isDiscordLinked()) {
            return;
        }

        UserNotification notification = notificationRepository.findById(dto.id())
                .orElseGet(() -> {
                    LOGGER.debug("notification {} was deleted before fan-out, dispatching from DTO signal", dto.id());
                    return unsaved(owner, dto);
                });

        NotificationCategory category = NotificationClassifier.classify(notification);
        if (!isEligibleForExternalDispatch(category, notification)) {
            return;
        }

        String text = externalText(category, notification);

        if (account.getTelegramChatId() != null
                && account.isTelegramEnabledFor(category)
                && matrixAllows(userId, category, NotificationChannel.TELEGRAM)) {
            telegramChannel.sendDirect(account.getTelegramChatId(), text);
        }
        if (account.isDiscordEnabledFor(category)
                && matrixAllows(userId, category, NotificationChannel.DISCORD)) {
            sendDiscordDirect(account, text);
        }
    }

    private void sendDiscordDirect(final UserExternalAccount account, final String text) {
        String channelId = account.getDiscordDmChannelId();
        if (!DiscordChannel.isSnowflake(channelId)) {
            Optional<String> created = discordChannel.createDm(account.getDiscordUserId());
            if (created.isEmpty()) {
                LOGGER.warn("Discord 1:1 DM was refused for userId={}", account.getUserId());
                if (account.getDiscordDmRefusedAt() == null) {
                    account.setDiscordDmRefusedAt(Instant.now());
                    accountRepository.save(account);
                }
                return;
            }
            channelId = created.get();
            account.setDiscordDmChannelId(channelId);
            if (account.getDiscordDmRefusedAt() != null) {
                account.setDiscordDmRefusedAt(null);
            }
            accountRepository.save(account);
        }
        var outcome = discordChannel.sendToChannel(channelId, text);
        if (outcome != null) {
            if (outcome.kind() == com.utn.socialnotifications.notifications.channels.ChannelPost.Kind.DELIVERED) {
                if (account.getDiscordDmRefusedAt() != null) {
                    account.setDiscordDmRefusedAt(null);
                    accountRepository.save(account);
                }
            } else if (outcome.kind() == com.utn.socialnotifications.notifications.channels.ChannelPost.Kind.FAILED) {
                LOGGER.warn("Discord 1:1 DM delivery failed for userId={}, marking as unreachable", account.getUserId());
                if (account.getDiscordDmRefusedAt() == null) {
                    account.setDiscordDmRefusedAt(Instant.now());
                }
                account.setDiscordDmChannelId(null);
                accountRepository.save(account);
            }
        }
    }

    private boolean matrixAllows(final UUID userId, final NotificationCategory category,
                                 final NotificationChannel channel) {
        return preferenceService == null
                || preferenceService.isChannelEnabled(userId, category.palCode(), channel);
    }

    private boolean isEligibleForExternalDispatch(final NotificationCategory category,
                                                  final UserNotification notification) {
        if (category == null || notification == null) {
            return false;
        }
        String type = notification.getNotificationType();
        return switch (category) {
            case SYSTEM -> type != null && !type.isBlank() && ALLOWED_SYSTEM_TYPES.contains(type);
            case COMMUNITY -> type != null && ALLOWED_COMMUNITY_TYPES.contains(type);
            default -> true;
        };
    }
}
