package com.utn.socialnotifications.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.authz.DecisionLogger;
import ar.edu.utn.frc.tup.p4.authz.LegacyAuthorization;
import ar.edu.utn.frc.tup.p4.authz.PermissionCache;
import ar.edu.utn.frc.tup.p4.authz.PermissionEvaluator;
import ar.edu.utn.frc.tup.p4.authz.PermissionSnapshot;
import ar.edu.utn.frc.tup.p4.authz.PermissionSource;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Permission checks inside services use the starter's evaluator and never inspect role strings themselves. */
class NotificationPermissionCheckerTest {

    private static final UUID ORGANIZATION_ID = UUID.fromString("0a000000-0000-4000-8000-00000000000a");
    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-4000-8000-000000000010");
    private static final UUID PROFESSOR_ID = UUID.fromString("00000000-0000-4000-8000-000000000011");
    private static final UUID TEACHER_ID = UUID.fromString("00000000-0000-4000-8000-000000000012");
    private static final UUID STUDENT_ID = UUID.fromString("00000000-0000-4000-8000-000000000013");

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void retainedHistoryPermissionAllowsAdminAndDeniesGestorInLegacyMode() {
        final NotificationPermissionChecker checker = checker(AuthzProperties.Mode.OFF, ignored -> {
            throw new AssertionError("legacy mode must not load the permission source");
        });

        assertThat(checkerFor(checker, ADMIN_ID, "ADMIN")
                .hasPermission("notifications.retention.read", "ADMIN")).isTrue();
        assertThat(checkerFor(checker, STUDENT_ID, "GESTOR")
                .hasPermission("notifications.retention.read", "ADMIN")).isFalse();
    }

    @Test
    void pollVoterPermissionMatchesTheDevelopStaffRoles() {
        final NotificationPermissionChecker checker = checker(AuthzProperties.Mode.OFF, ignored -> {
            throw new AssertionError("legacy mode must not load the permission source");
        });

        assertThat(checkerFor(checker, ADMIN_ID, "ADMIN")
                .hasPermission("notifications.poll-voters.read", "ADMIN", "PROFESSOR", "TEACHER")).isTrue();
        assertThat(checkerFor(checker, PROFESSOR_ID, "PROFESSOR")
                .hasPermission("notifications.poll-voters.read", "ADMIN", "PROFESSOR", "TEACHER")).isTrue();
        assertThat(checkerFor(checker, TEACHER_ID, "TEACHER")
                .hasPermission("notifications.poll-voters.read", "ADMIN", "PROFESSOR", "TEACHER")).isTrue();
        assertThat(checkerFor(checker, STUDENT_ID, "STUDENT")
                .hasPermission("notifications.poll-voters.read", "ADMIN", "PROFESSOR", "TEACHER")).isFalse();
    }

    @Test
    void permissionModeRequiresTheAssignedCodeEvenForAnAdminRole() {
        final NotificationPermissionChecker checker = checker(AuthzProperties.Mode.ON, userId ->
                new PermissionSnapshot(userId, ORGANIZATION_ID, 1L,
                        userId.equals(ADMIN_ID) ? Set.of("notifications.retention.read") : Set.of()));

        assertThat(checkerFor(checker, ADMIN_ID, "ADMIN")
                .hasPermission("notifications.retention.read", "ADMIN")).isTrue();
        assertThat(checkerFor(checker, STUDENT_ID, "ADMIN")
                .hasPermission("notifications.retention.read", "ADMIN")).isFalse();
    }

    private static NotificationPermissionChecker checker(final AuthzProperties.Mode mode,
                                                         final PermissionSource source) {
        final AuthzProperties properties = new AuthzProperties();
        properties.setMode(mode);
        properties.getCache().setStaleGrace(java.time.Duration.ZERO);
        final PermissionCache cache = new PermissionCache(source, Clock.systemUTC(), properties.getCache());
        final PermissionEvaluator evaluator = new PermissionEvaluator(properties, cache,
                LegacyAuthorization.headerRoles(), new DecisionLogger());
        return new NotificationPermissionChecker(evaluator, properties);
    }

    private static NotificationPermissionChecker checkerFor(final NotificationPermissionChecker checker,
                                                             final UUID userId,
                                                             final String roles) {
        final MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("X-Principal-Type", "user");
        request.addHeader("X-User-Id", userId.toString());
        request.addHeader("X-Organization-Id", ORGANIZATION_ID.toString());
        request.addHeader("X-User-Roles", roles);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        return checker;
    }
}
