package com.utn.socialnotifications.chat.service;

import com.utn.socialnotifications.common.text.HtmlSanitizer;
import com.utn.socialnotifications.common.text.TargetUrlNormalizer;
import com.utn.socialnotifications.common.text.TextLimiter;
import com.utn.socialnotifications.chat.repository.ChatChannelMemberRepository;
import com.utn.socialnotifications.notifications.model.NotificationOwner;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes one bell row per person. The title is {@code chat:{place}:{actorId}} so the webapp
 * shows the actor's name and the place, without a role label.
 */
@SuppressWarnings("PMD.CommentSize")
@Service
public class ChatBellNotifier {

    /** Place token for a direct conversation. */
    public static final String PLACE_DIRECT = "direct";

    /** Place token for the course group room. */
    public static final String PLACE_GROUP = "group";

    /** Type stored on the bell row that tells someone they were mentioned (HU3/16). */
    public static final String MENTION_TYPE = "CHAT_MENTION";

    /** What follows the author's name in the title of a mention. The course name is not known here. */
    public static final String MENTION_TITLE_SUFFIX = " te mencionó en el chat grupal";

    /** Stands for the author when Users cannot name them. */
    public static final String UNKNOWN_AUTHOR = "Alguien";

    /** Detail of a mention: none. The title says it all, and the message stays for members only. */
    public static final String MENTION_BODY = "";

    /** Event type of a message request, the category filter's key. */
    public static final String MESSAGE_REQUEST_TYPE = "CHAT_MESSAGE_REQUEST";

    /** Title of a message request, after the requester's name. */
    public static final String MESSAGE_REQUEST_TITLE_SUFFIX = " quiere enviarte un mensaje";

    /** Body of a message request: the bell never carries what was written. */
    public static final String MESSAGE_REQUEST_BODY = "Nuevo mensaje";

    /** Where the bell sends the recipient of a message request. */
    public static final String MESSAGE_REQUESTS_URL = "/chat/requests";

    /** Event type of a declined message request, the category filter's key. */
    public static final String MESSAGE_REQUEST_DECLINED_TYPE = "CHAT_MESSAGE_REQUEST_DECLINED";

    /** Title of a declined message request, after the recipient's name. */
    public static final String MESSAGE_REQUEST_DECLINED_TITLE_SUFFIX = " rechazó tu solicitud";

    /** Body of a declined message request. */
    public static final String MESSAGE_REQUEST_DECLINED_BODY = "Podés volver a escribir más adelante";

    /** Where the bell sends the requester of a declined message request. */
    public static final String CHAT_URL = "/chat";

    /** Event type of an invitation to a friend group (HU-06 T03), the category filter's key. */
    public static final String GROUP_INVITATION_TYPE = "CHAT_GROUP_INVITATION";

    /** What sits between the inviter's name and the group's name in the title of an invitation. */
    public static final String GROUP_INVITATION_TITLE_INFIX = " te invitó al grupo ";

    /** Body of an invitation: what the person can do with it. */
    public static final String GROUP_INVITATION_BODY = "Aceptá o rechazá la invitación desde el chat";

    /** Where the bell sends the person invited: their pending invitations. */
    public static final String GROUP_INVITATIONS_URL = "/chat/invitations";

    /** Logger. */
    private static final Logger LOGGER = LoggerFactory.getLogger(ChatBellNotifier.class);

    /** Course memberships. */
    private final ChatChannelMemberRepository memberRepository;

    /** Bell rows. */
    private final UserNotificationRepository userNotificationRepository;

    /** Live badge and SSE. */
    private final UserNotificationService userNotificationService;

    /** Plain-text sanitizer. */
    private final HtmlSanitizer htmlSanitizer;

    /** A new transaction for each mention row and each of its pushes. */
    private final TransactionTemplate requiresNew;

    /** In-app category preferences. */
    private final NotificationPreferenceService preferenceService;

    /**
     * Creates the notifier.
     *
     * @param members course memberships.
     * @param notifications bell rows.
     * @param notificationsService live badge and SSE.
     * @param sanitizer plain-text sanitizer.
     * @param transactionManager transactions for the mentions told after the send committed.
     */
    public ChatBellNotifier(final ChatChannelMemberRepository members,
                            final UserNotificationRepository notifications,
                            final UserNotificationService notificationsService,
                            final HtmlSanitizer sanitizer,
                            final PlatformTransactionManager transactionManager) {
        this(members, notifications, notificationsService, sanitizer, transactionManager, null);
    }

    /**
     * Creates the notifier with preference checks.
     *
     * @param members course memberships.
     * @param notifications bell rows.
     * @param notificationsService live badge and SSE.
     * @param sanitizer plain-text sanitizer.
     * @param transactionManager transactions for the mentions told after the send committed.
     * @param preferences in-app category preferences, optional.
     */
    @Autowired
    public ChatBellNotifier(final ChatChannelMemberRepository members,
                            final UserNotificationRepository notifications,
                            final UserNotificationService notificationsService,
                            final HtmlSanitizer sanitizer,
                            final PlatformTransactionManager transactionManager,
                            final NotificationPreferenceService preferences) {
        this.memberRepository = Objects.requireNonNull(members, "members must not be null");
        this.userNotificationRepository = Objects.requireNonNull(notifications, "notifications must not be null");
        this.userNotificationService = Objects.requireNonNull(
                notificationsService, "notificationsService must not be null");
        this.htmlSanitizer = Objects.requireNonNull(sanitizer, "sanitizer must not be null");
        this.requiresNew = new TransactionTemplate(
                Objects.requireNonNull(transactionManager, "transactionManager must not be null"));
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.preferenceService = preferences;
    }

    /**
     * Stores one unread bell row and pushes it on the stream.
     *
     * @param organizationId organization the bell row belongs to.
     * @param recipientId person who should see it.
     * @param actorId person the title names.
     * @param place {@code direct}, {@code group} or {@code appeals}.
     * @param body detail shown under the title.
     * @param targetUrl path opened when the row is clicked.
     * @param notificationType event type stored on the row, used by the category filter.
     */
    public void notify(final UUID organizationId, final UUID recipientId, final UUID actorId, final String place,
                       final String body, final String targetUrl, final String notificationType) {
        if (recipientId == null || actorId == null || recipientId.equals(actorId)) {
            return;
        }
        String plain = htmlSanitizer.stripToPlainText(body == null ? "" : body);
        if (plain == null || plain.isBlank()) {
            plain = ".";
        }
        store(organizationId, recipientId, "chat:" + place + ":" + actorId,
                TextLimiter.truncate(plain, UserNotification.BODY_LENGTH), targetUrl, notificationType);
    }

    /**
     * Tells someone a group message mentioned them (HU3/16). The row says where, never what: the
     * message stays in the room, and the link opens the room on it. Mentioning oneself tells nobody.
     *
     * <p>A mention is told after the send committed, where the finished transaction is still bound to
     * the thread and would swallow a plain write. So the row is stored in a transaction of its own and
     * the live push in another: a push that fails (Redis down) leaves the row in the bell, and neither
     * failure reaches the caller, so one person never stops the next.</p>
     *
     * @param organizationId organization the bell row belongs to.
     * @param recipientId person mentioned.
     * @param actorId person who wrote the message.
     * @param actorName display name of the author, or null when Users could not give it.
     * @param targetUrl path that opens the room on the message.
     */
    public void notifyMention(final UUID organizationId, final UUID recipientId, final UUID actorId,
                              final String actorName, final String targetUrl) {
        if (recipientId == null || actorId == null || recipientId.equals(actorId)
                || !allows(recipientId, MENTION_TYPE)) {
            return;
        }
        final String author = actorName == null || actorName.isBlank() ? UNKNOWN_AUTHOR : actorName.trim();
        final String title = TextLimiter.truncate(author + MENTION_TITLE_SUFFIX, UserNotification.TITLE_LENGTH);
        UserNotification notification = row(organizationId, recipientId, title, MENTION_BODY, targetUrl,
                MENTION_TYPE);
        try {
            requiresNew.executeWithoutResult(status -> userNotificationRepository.save(notification));
        } catch (RuntimeException ex) {
            LOGGER.warn("Mention of {} was not stored", recipientId, ex);
            return;
        }
        try {
            requiresNew.executeWithoutResult(status -> userNotificationService.publishReceived(notification));
        } catch (RuntimeException ex) {
            LOGGER.warn("Mention of {} is in the bell but was not pushed live", recipientId, ex);
        }
    }

    /**
     * Tells someone that a person wants to write to them: "{Nombre} quiere enviarte un mensaje", with
     * "Nuevo mensaje" as the body, naming the courses the pair shares. The text stays in the chat,
     * encrypted, and never reaches the bell, nor the personal Telegram or Discord copy of it. Only
     * requests of the inbox ring.
     *
     * <p>It runs after the request committed, so the row and the live push each get a transaction of
     * their own, like a mention: a push that fails leaves the row in the bell and never reaches the
     * sender.</p>
     *
     * @param organizationId organization the bell row belongs to.
     * @param recipientId person asked to accept.
     * @param requesterName display name of the requester, or null when unknown.
     * @param sharedCourseNames visible names of the courses they share.
     */
    public void notifyMessageRequest(final UUID organizationId, final UUID recipientId,
                                     final String requesterName, final List<String> sharedCourseNames) {
        if (recipientId == null || !allows(recipientId, MESSAGE_REQUEST_TYPE)) {
            return;
        }
        final String author = requesterName == null || requesterName.isBlank() ? UNKNOWN_AUTHOR : requesterName.trim();
        final String title = TextLimiter.truncate(author + MESSAGE_REQUEST_TITLE_SUFFIX, UserNotification.TITLE_LENGTH);
        UserNotification notification = row(organizationId, recipientId, title, requestBody(sharedCourseNames),
                MESSAGE_REQUESTS_URL, MESSAGE_REQUEST_TYPE);
        try {
            requiresNew.executeWithoutResult(status -> userNotificationRepository.save(notification));
        } catch (RuntimeException ex) {
            LOGGER.warn("Message request for {} was not stored in the bell", recipientId, ex);
            return;
        }
        try {
            requiresNew.executeWithoutResult(status -> userNotificationService.publishReceived(notification));
        } catch (RuntimeException ex) {
            LOGGER.warn("Message request for {} is in the bell but was not pushed live", recipientId, ex);
        }
    }

    /**
     * Tells the requester that their message request was declined: "{Nombre} rechazó tu solicitud".
     * It runs after the decline committed, so the row and the live push each get a transaction of
     * their own, like a message request: a push that fails leaves the row in the bell.
     *
     * @param organizationId organization the bell row belongs to.
     * @param requesterId person whose request was declined.
     * @param recipientName display name of the person who declined, or null when unknown.
     */
    public void notifyMessageRequestDeclined(final UUID organizationId, final UUID requesterId,
                                             final String recipientName) {
        if (requesterId == null || !allows(requesterId, MESSAGE_REQUEST_DECLINED_TYPE)) {
            return;
        }
        final String person = recipientName == null || recipientName.isBlank() ? UNKNOWN_AUTHOR : recipientName.trim();
        final String title = TextLimiter.truncate(person + MESSAGE_REQUEST_DECLINED_TITLE_SUFFIX,
                UserNotification.TITLE_LENGTH);
        UserNotification notification = row(organizationId, requesterId, title, MESSAGE_REQUEST_DECLINED_BODY,
                CHAT_URL, MESSAGE_REQUEST_DECLINED_TYPE);
        try {
            requiresNew.executeWithoutResult(status -> userNotificationRepository.save(notification));
        } catch (RuntimeException ex) {
            LOGGER.warn("Declined request for {} was not stored in the bell", requesterId, ex);
            return;
        }
        try {
            requiresNew.executeWithoutResult(status -> userNotificationService.publishReceived(notification));
        } catch (RuntimeException ex) {
            LOGGER.warn("Declined request for {} is in the bell but was not pushed live", requesterId, ex);
        }
    }

    /**
     * Tells someone they were invited to a friend group: "{Nombre} te invitó al grupo {Grupo}". The
     * link opens their pending invitations, where they accept or decline it.
     *
     * <p>It runs after the invitation committed, so the row and the live push each get a transaction
     * of their own, like a message request: a push that fails leaves the row in the bell and never
     * reaches the inviter.</p>
     *
     * @param organizationId organization the bell row belongs to.
     * @param inviteeId person invited.
     * @param inviterName display name of the inviter, or null when unknown.
     * @param groupTitle name of the group.
     */
    public void notifyGroupInvitation(final UUID organizationId, final UUID inviteeId, final String inviterName,
                                      final String groupTitle) {
        if (inviteeId == null || !allows(inviteeId, GROUP_INVITATION_TYPE)) {
            return;
        }
        final String inviter = inviterName == null || inviterName.isBlank() ? UNKNOWN_AUTHOR : inviterName.trim();
        final String group = groupTitle == null || groupTitle.isBlank() ? "" : groupTitle.trim();
        final String title = TextLimiter.truncate(inviter + GROUP_INVITATION_TITLE_INFIX + group,
                UserNotification.TITLE_LENGTH);
        UserNotification notification = row(organizationId, inviteeId, title.strip(), GROUP_INVITATION_BODY,
                GROUP_INVITATIONS_URL, GROUP_INVITATION_TYPE);
        try {
            requiresNew.executeWithoutResult(status -> userNotificationRepository.save(notification));
        } catch (RuntimeException ex) {
            LOGGER.warn("Group invitation for {} was not stored in the bell", inviteeId, ex);
            return;
        }
        try {
            requiresNew.executeWithoutResult(status -> userNotificationService.publishReceived(notification));
        } catch (RuntimeException ex) {
            LOGGER.warn("Group invitation for {} is in the bell but was not pushed live", inviteeId, ex);
        }
    }

    private void store(final UUID organizationId, final UUID recipientId, final String title, final String body,
                       final String targetUrl, final String notificationType) {
        if (!allows(recipientId, notificationType)) {
            return;
        }
        UserNotification notification = row(organizationId, recipientId, title, body, targetUrl,
                notificationType);
        userNotificationRepository.save(notification);
        userNotificationService.publishReceived(notification);
    }

    private static String requestBody(final List<String> sharedCourseNames) {
        if (sharedCourseNames == null || sharedCourseNames.isEmpty()) {
            return MESSAGE_REQUEST_BODY;
        }
        final List<String> named = sharedCourseNames.stream()
                .filter(name -> name != null && !name.isBlank())
                .toList();
        if (named.isEmpty()) {
            return MESSAGE_REQUEST_BODY;
        }
        return TextLimiter.truncate("Cursos en común: " + String.join(", ", named),
                UserNotification.BODY_LENGTH);
    }

    private boolean allows(final UUID recipientId, final String notificationType) {
        return preferenceService == null || preferenceService.isCategoryEnabled(recipientId, notificationType);
    }

    private static UserNotification row(final UUID organizationId, final UUID recipientId, final String title,
                                        final String body, final String targetUrl, final String notificationType) {
        return UserNotification.forChatMessageScoped(
                UUID.randomUUID(),
                new NotificationOwner(recipientId, organizationId),
                title,
                body,
                TargetUrlNormalizer.normalize(targetUrl),
                Instant.now(),
                notificationType
        );
    }
}
