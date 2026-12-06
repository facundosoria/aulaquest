package com.utn.socialnotifications.notifications.externalgroup;

import com.utn.socialnotifications.notifications.channels.telegram.TelegramChannel;
import com.utn.socialnotifications.notifications.useraccount.PersonalBindOutcome;
import com.utn.socialnotifications.notifications.useraccount.UserExternalAccountService;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Reads Telegram updates and binds groups or personal user accounts when the start code is valid.
 * A Redis lock keeps a single getUpdates consumer: Telegram allows one per bot.
 */
@Component
public class TelegramBindPoller {

    /** Message sent upon successful 1:1 personal binding. */
    public static final String PERSONAL_BIND_CONFIRMATION =
            "¡Cuenta vinculada con éxito a tu usuario institucional! "
                    + "A partir de ahora recibirás aquí tus notificaciones y alertas personales.";

    /** Reply to /start without a code in a private chat. */
    public static final String NEEDS_LINK_MESSAGE =
            "Hola. Para recibir tus avisos acá, entrá a la plataforma, abrí tu perfil, "
                    + "tocá «Vincular Telegram» y usá el enlace que te da. Yo no puedo vincularte desde acá.";

    /** Reply when a personal code is unknown, expired or used. */
    public static final String INVALID_PERSONAL_CODE_MESSAGE =
            "Ese enlace venció o ya se usó. Volvé a la plataforma y generá uno nuevo.";

    /** Reply when the Telegram account already belongs to another platform user. */
    public static final String TELEGRAM_IN_USE_MESSAGE =
            "Este Telegram ya está vinculado a otro usuario de la plataforma. "
                    + "Esa persona tiene que desvincularlo primero desde su perfil.";

    /** Reply in a group when the code does not bind it. */
    public static final String INVALID_GROUP_CODE_MESSAGE =
            "No pude vincular este grupo: el enlace venció o ya se usó. "
                    + "Generá uno nuevo desde la configuración del curso en la plataforma.";

    /** Only one instance may call getUpdates. Telegram allows a single consumer per bot. */
    static final String LOCK_KEY = "telegram:bind:lock";

    /** Next update id, shared so a new leader does not reread a confirmed batch. */
    static final String OFFSET_KEY = "telegram:bind:offset";

    /** Longer than one poll, so a slow tick is not taken by the other instance. */
    private static final Duration LOCK_TTL = Duration.ofSeconds(30);

    /** Logger. The token and the chat id are not written. */
    private static final Logger LOGGER = LoggerFactory.getLogger(TelegramBindPoller.class);

    /** Next update id, used only when Redis is absent. */
    private final AtomicLong offset = new AtomicLong();

    /** Distinguishes this process when releasing the lock. */
    private final String instanceId = UUID.randomUUID().toString();

    /** Bot API. */
    private final TelegramChannel telegram;

    /** Bind codes and course rows. */
    private final CourseExternalGroupService groups;

    /** Personal 1:1 user accounts service. */
    private final UserExternalAccountService userAccounts;

    /** Shared lock and offset. Null in tests that build the poller by hand. */
    private final StringRedisTemplate redis;

    /**
     * Creates the poller without a personal user accounts service (for testing group binds).
     *
     * @param telegramChannel bot API.
     * @param groupService bind codes and course rows.
     */
    public TelegramBindPoller(final TelegramChannel telegramChannel,
                              final CourseExternalGroupService groupService) {
        this(telegramChannel, groupService, null, null);
    }

    /**
     * Creates the poller without a shared lock.
     *
     * @param telegramChannel bot API.
     * @param groupService bind codes and course rows.
     * @param userAccountService personal user account service.
     */
    public TelegramBindPoller(final TelegramChannel telegramChannel,
                              final CourseExternalGroupService groupService,
                              final UserExternalAccountService userAccountService) {
        this(telegramChannel, groupService, userAccountService, null);
    }

    /**
     * Creates the poller. Redis keeps a single instance on getUpdates and remembers the offset.
     *
     * @param telegramChannel bot API.
     * @param groupService bind codes and course rows.
     * @param userAccountService personal user account service.
     * @param redisTemplate shared lock and offset, or null when Redis is not available.
     */
    @Autowired
    public TelegramBindPoller(final TelegramChannel telegramChannel,
                              final CourseExternalGroupService groupService,
                              final UserExternalAccountService userAccountService,
                              @Autowired(required = false) final StringRedisTemplate redisTemplate) {
        this.telegram = telegramChannel;
        this.groups = groupService;
        this.userAccounts = userAccountService;
        this.redis = redisTemplate;
    }

    /**
     * Polls once. A missing token does nothing.
     */
    @Scheduled(fixedDelayString = "${app.channels.telegram.poll-delay-ms:4000}")
    public void poll() {
        if (!telegram.isConfigured()) {
            return;
        }
        if (redis == null) {
            drain(offset);
            return;
        }
        boolean locked;
        try {
            locked = acquire();
        } catch (DataAccessException ex) {
            LOGGER.warn("Telegram poll skipped because Redis is unavailable", ex);
            return;
        }
        if (!locked) {
            return;
        }
        try {
            AtomicLong shared = new AtomicLong(readOffset());
            drain(shared);
            redis.opsForValue().set(OFFSET_KEY, Long.toString(shared.get()));
        } catch (DataAccessException ex) {
            LOGGER.warn("Telegram poll did not store its offset because Redis failed", ex);
        } finally {
            release();
        }
    }

    private void drain(final AtomicLong cursor) {
        for (TelegramChannel.TelegramUpdate update : telegram.poll(cursor.get())) {
            cursor.set(update.updateId() + 1);
            if (update.migrateToChatId() != null) {
                groups.migrateTelegramChat(update.chatId(), update.migrateToChatId());
            } else if (update.code() != null) {
                handle(update);
            }
        }
    }

    private boolean acquire() {
        Boolean acquired = redis.opsForValue().setIfAbsent(LOCK_KEY, instanceId, LOCK_TTL);
        return Boolean.TRUE.equals(acquired);
    }

    private long readOffset() {
        String raw = redis.opsForValue().get(OFFSET_KEY);
        if (raw == null || raw.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private void release() {
        try {
            if (instanceId.equals(redis.opsForValue().get(LOCK_KEY))) {
                redis.delete(LOCK_KEY);
            }
        } catch (DataAccessException ex) {
            LOGGER.warn("Telegram poll lock left to expire", ex);
        }
    }

    private void handle(final TelegramChannel.TelegramUpdate update) {
        if (CourseExternalGroupService.isGroupChatId(update.chatId())) {
            bindGroup(update);
        } else if (TelegramChannel.isPrivateChatId(update.chatId()) && userAccounts != null) {
            bindPersonal(update);
        }
    }

    private void bindGroup(final TelegramChannel.TelegramUpdate update) {
        groups.confirmBind(update.code(), update.chatId()).ifPresentOrElse(
                courseId -> groups.saveTelegramInvite(courseId,
                        telegram.createJoinRequestInvite(update.chatId())),
                () -> telegram.send(update.chatId(), INVALID_GROUP_CODE_MESSAGE));
    }

    private void bindPersonal(final TelegramChannel.TelegramUpdate update) {
        if (update.code().isEmpty()) {
            telegram.sendDirect(update.chatId(), NEEDS_LINK_MESSAGE);
            return;
        }
        PersonalBindOutcome outcome = userAccounts.confirmPersonalBind(update.code(), update.chatId());
        switch (outcome) {
            case LINKED -> telegram.sendDirect(update.chatId(), PERSONAL_BIND_CONFIRMATION);
            case INVALID_CODE -> telegram.sendDirect(update.chatId(), INVALID_PERSONAL_CODE_MESSAGE);
            case TELEGRAM_IN_USE -> telegram.sendDirect(update.chatId(), TELEGRAM_IN_USE_MESSAGE);
            case IGNORED -> {
                // Nothing to answer.
            }
            default -> throw new IllegalStateException("Unhandled outcome " + outcome);
        }
    }
}
