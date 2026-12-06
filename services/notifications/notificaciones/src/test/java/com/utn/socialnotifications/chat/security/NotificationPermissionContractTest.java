package com.utn.socialnotifications.chat.security;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import ar.edu.utn.frc.tup.p4.authz.AuthzIdentity;
import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.DecisionLogger;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionDeniedException;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import ar.edu.utn.frc.tup.p4.authz.RequirePermission;
import com.utn.socialnotifications.chat.audio.ChatAudioController;
import com.utn.socialnotifications.chat.broadcast.ChatBroadcastController;
import com.utn.socialnotifications.chat.channel.CourseChannelController;
import com.utn.socialnotifications.chat.channel.CourseRoomReconciliationController;
import com.utn.socialnotifications.chat.controller.ChatController;
import com.utn.socialnotifications.chat.controller.ChatUnreadController;
import com.utn.socialnotifications.chat.controller.ConversationController;
import com.utn.socialnotifications.chat.directory.UserDirectoryController;
import com.utn.socialnotifications.chat.directory.global.GlobalDirectoryController;
import com.utn.socialnotifications.chat.incident.controller.ChatMessageReportController;
import com.utn.socialnotifications.chat.live.ChatPresenceController;
import com.utn.socialnotifications.chat.message.MessageController;
import com.utn.socialnotifications.chat.message.clear.ChatRoomClearController;
import com.utn.socialnotifications.chat.moderation.history.controller.ModerationHistoryController;
import com.utn.socialnotifications.chat.mute.controller.ChatChannelMuteController;
import com.utn.socialnotifications.chat.pin.ChatPinController;
import com.utn.socialnotifications.chat.poll.ChatPollController;
import com.utn.socialnotifications.chat.read.ChatReadStateController;
import com.utn.socialnotifications.chat.retention.controller.ChannelRetentionController;
import com.utn.socialnotifications.chat.teacher.broadcast.TeacherBroadcastController;
import com.utn.socialnotifications.notifications.challenge.ChallengePublishController;
import com.utn.socialnotifications.notifications.externalgroup.CourseExternalGroupController;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The routes require their permission codes; the chat ones leave admins and gestores out. */
class NotificationPermissionContractTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("0a000000-0000-4000-8000-00000000000a");

    /** Roles that use the chat: admins and gestores do not. */
    private static final String[] CHAT_ROLES = {"PROFESSOR", "STUDENT", "TEACHER"};
    private PermissionEvaluator evaluator;

    @BeforeEach
    void setUp() {
        final AuthzProperties properties = new AuthzProperties();
        properties.setMode(AuthzProperties.Mode.OFF);
        final PermissionSource source = userId -> {
            throw new AssertionError("Legacy mode must not load the permission source");
        };
        evaluator = new PermissionEvaluator(properties,
                new PermissionCache(source, Clock.systemUTC(), properties.getCache()),
                LegacyAuthorization.headerRoles(), new DecisionLogger());
    }

    @Test
    void reconciliationIsAdminOnly() throws Exception {
        assertGate(CourseRoomReconciliationController.class, "reconcile",
                "notifications.course-room.reconcile", new String[] {"ADMIN"}, "ADMIN", "GESTOR");
    }

    @Test
    void personalChatClearIsForChatUsersOnly() throws Exception {
        assertGate(ChatRoomClearController.class, "clear", "notifications.chat.clear", CHAT_ROLES, "STUDENT", "ADMIN");
        assertGate(ChatRoomClearController.class, "clear", "notifications.chat.clear", CHAT_ROLES, "TEACHER", "GESTOR");
    }

    @Test
    void moderationHistoryIsAvailableToAdminAndGestorOnly() throws Exception {
        assertGate(ModerationHistoryController.class, "getHistory",
                "notifications.moderation-history.read", new String[] {"ADMIN", "GESTOR"}, "GESTOR", "PROFESSOR");
    }

    @Test
    void channelHistoryIsForChatUsersOnly() throws Exception {
        assertGate(CourseChannelController.class, "history", "notifications.chat-history.read", CHAT_ROLES,
                "STUDENT", "ADMIN");
        assertGate(CourseChannelController.class, "history", "notifications.chat-history.read", CHAT_ROLES,
                "PROFESSOR", "GESTOR");
    }

    @Test
    void everyChatRouteRefusesAdminsAndGestores() throws Exception {
        final String code = "notifications.chat.use";
        final String[] roles = {"STUDENT", "PROFESSOR", "TEACHER"};
        final Object[][] routes = {
            {ChatUnreadController.class, "unread"},
            {ChatUnreadController.class, "markRead"},
            {ChatController.class, "listChannels"},
            {MessageController.class, "send"},
            {ChatAudioController.class, "download"},
            {ChatPresenceController.class, "presenceOf"},
            {ChatChannelMuteController.class, "listMuted"},
            {ChatPinController.class, "list"},
            {ChatPollController.class, "get"},
            {ChatReadStateController.class, "read"},
            {ChatMessageReportController.class, "reportMessage"},
            {ConversationController.class, "open"},
            {ConversationController.class, "list"},
            {ConversationController.class, "directory"},
            {ConversationController.class, "eligibility"},
        };
        for (final Object[] route : routes) {
            assertGate((Class<?>) route[0], (String) route[1], code, roles, "STUDENT", "ADMIN");
            assertGate((Class<?>) route[0], (String) route[1], code, roles, "PROFESSOR", "GESTOR");
        }
    }

    @Test
    void retentionStatusKeepsAdminAndProfessorRolesWithOwnershipCheckedByService() throws Exception {
        assertGate(ChannelRetentionController.class, "getRetentionStatus",
                "notifications.retained-chat.read", new String[] {"ADMIN", "PROFESSOR"}, "PROFESSOR", "STUDENT");
    }

    @Test
    void broadcastPermissionsMatchEachDevelopRoleSet() throws Exception {
        // Administrators and gestores have no chat, so a diffusion (a private message to each person)
        // is for professors alone.
        final String[] broadcastRoles = {"PROFESSOR", "TEACHER"};
        assertGate(ChatBroadcastController.class, "create", "notifications.chat-broadcast.write",
                broadcastRoles, "PROFESSOR", "ADMIN");
        assertGate(ChatBroadcastController.class, "create", "notifications.chat-broadcast.write",
                broadcastRoles, "TEACHER", "GESTOR");
        assertGate(TeacherBroadcastController.class, "broadcast", "notifications.chat-broadcast.write",
                broadcastRoles, "TEACHER", "ADMIN");
        assertGate(CourseExternalGroupController.class, "update", "notifications.broadcast.write",
                new String[] {"PROFESSOR", "ADMIN", "GESTOR"}, "GESTOR", "STUDENT");
        assertGate(ChallengePublishController.class, "publish", "notifications.challenge-publish.write",
                new String[] {"PROFESSOR"}, "PROFESSOR", "ADMIN");
    }

    @Test
    void directoryRolesAreSplitBetweenAllUsersAndChatParticipants() throws Exception {
        assertGate(UserDirectoryController.class, "search", "notifications.chat-directory.read",
                CHAT_ROLES, "PROFESSOR", "ADMIN");
        assertGate(UserDirectoryController.class, "lookup", "notifications.chat-directory.read",
                CHAT_ROLES, "STUDENT", "GESTOR");
        // Naming people is open to every signed-in person, as on develop: the bell and the support
        // chats of administrators and gestores name who wrote. Service accounts (MS) stay out.
        assertGate(GlobalDirectoryController.class, "names", "notifications.chat-directory.read",
                new String[] {"ADMIN", "GESTOR", "PROFESSOR", "STUDENT", "TEACHER"}, "GESTOR", "MS");
        assertGate(GlobalDirectoryController.class, "list", "notifications.participant-directory.read",
                new String[] {"STUDENT", "PROFESSOR"}, "STUDENT", "ADMIN");
        assertGate(GlobalDirectoryController.class, "courses", "notifications.participant-directory.read",
                new String[] {"STUDENT", "PROFESSOR"}, "PROFESSOR", "ADMIN");
    }

    private void assertGate(final Class<?> type, final String method, final String code, final String[] roles,
                            final String allowedRole, final String deniedRole) throws Exception {
        final RequirePermission permission = permission(type, method);
        assertEquals(code, permission.value());
        assertArrayEquals(roles, permission.legacyRoles());
        assertDoesNotThrow(() -> evaluator.require(identity(allowedRole), code, roles));
        assertThrows(PermissionDeniedException.class,
                () -> evaluator.require(identity(deniedRole), code, roles));
    }

    private static RequirePermission permission(final Class<?> type, final String method) throws Exception {
        final java.lang.reflect.Method handler = java.util.Arrays.stream(type.getDeclaredMethods())
                .filter(candidate -> candidate.getName().equals(method))
                .findFirst().orElseThrow();
        final RequirePermission methodPermission = handler.getAnnotation(RequirePermission.class);
        return methodPermission != null ? methodPermission : type.getAnnotation(RequirePermission.class);
    }

    private static AuthzIdentity identity(final String role) {
        return new AuthzIdentity(UUID.randomUUID(), ORGANIZATION_ID, Set.of(role), false, true,
                null, null, null);
    }
}
