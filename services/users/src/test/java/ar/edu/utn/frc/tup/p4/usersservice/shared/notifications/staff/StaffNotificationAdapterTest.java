package ar.edu.utn.frc.tup.p4.usersservice.shared.notifications.staff;

import ar.edu.utn.frc.tup.p4.usersservice.shared.notifications.EmailType;
import ar.edu.utn.frc.tup.p4.usersservice.shared.notifications.NotificationEventPublisher;
import ar.edu.utn.frc.tup.p4.usersservice.users.entities.NotificationPreference.PreferenceKey;
import ar.edu.utn.frc.tup.p4.usersservice.users.entities.User;
import ar.edu.utn.frc.tup.p4.usersservice.users.enums.Role;
import ar.edu.utn.frc.tup.p4.usersservice.users.enums.RequestStatus;
import ar.edu.utn.frc.tup.p4.usersservice.users.repositories.UserRepository;
import ar.edu.utn.frc.tup.p4.usersservice.users.repositories.UserRepository.ReviewerNotice;
import ar.edu.utn.frc.tup.p4.usersservice.users.services.NotificationPreferenceService;
import ar.edu.utn.frc.tup.p4.usersservice.users.services.StaffNotificationPort;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StaffNotificationAdapterTest {

    @Test
    void lifecyclePreferencesSuppressOnlyOptedOutMail() {
        NotificationEventPublisher mails = mock(NotificationEventPublisher.class);
        UserRepository users = mock(UserRepository.class);
        NotificationPreferenceService preferences = mock(NotificationPreferenceService.class);
        StaffNotificationPort adapter = new StaffNotificationAdapter(mails, users, preferences);
        UUID adminId = UUID.randomUUID();
        UUID managerId = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        UUID sourceOrganizationId = UUID.randomUUID();
        when(users.findActiveReviewersWithPreference(eq(sourceOrganizationId), any(),
                eq(PreferenceKey.STAFF_ACCESS_REQUESTED)))
                .thenReturn(List.of(notice(adminId, "usuario2@example.com", false),
                        notice(managerId, "usuario188@example.com", null)));
        User manager = mock(User.class);
        when(manager.getId()).thenReturn(managerId);
        when(manager.getEmail()).thenReturn("usuario188@example.com");
        when(manager.getFirstNames()).thenReturn("Beto");
        when(users.findByIdAndDeletedAtIsNull(managerId)).thenReturn(Optional.of(manager));
        when(preferences.isEnabled(managerId, PreferenceKey.STAFF_ACCESS_APPROVED)).thenReturn(false);
        when(preferences.isEnabled(managerId, PreferenceKey.STAFF_ACCESS_REJECTED)).thenReturn(true);

        adapter.requestSubmitted(requestId, sourceOrganizationId, "usuario189@example.com", "course request");

        verify(users).findActiveReviewersWithPreference(eq(sourceOrganizationId), any(),
                eq(PreferenceKey.STAFF_ACCESS_REQUESTED));
        verify(mails).send(EmailType.WHITELIST_SUBMISSION, "whitelist", requestId, sourceOrganizationId,
                "usuario188@example.com",
                Map.of("emailSolicitado", "usuario189@example.com", "reason", "course request"));
        verify(mails, never()).send(eq(EmailType.WHITELIST_SUBMISSION), eq("whitelist"), eq(requestId),
                eq(sourceOrganizationId), eq("usuario2@example.com"), any());
        verify(users, never()).findAll();

        adapter.requestResolved(UUID.randomUUID(), "usuario189@example.com", "Prof", RequestStatus.APPROVED,
                "", managerId);
        verify(mails, never()).send(eq(EmailType.WHITELIST_DECISION), eq(managerId),
                eq("usuario188@example.com"), any());

        adapter.requestResolved(UUID.randomUUID(), "usuario189@example.com", "Prof", RequestStatus.REJECTED,
                "not eligible", managerId);
        verify(mails).send(EmailType.WHITELIST_DECISION, managerId, "usuario188@example.com",
                Map.of("firstNames", "Prof", "emailSolicitado", "usuario189@example.com",
                        "resultado", "REJECTED", "reason", "not eligible"));
    }

    @Test
    void missingNamesDoNotFailTheDecisionMail() {
        NotificationEventPublisher mails = mock(NotificationEventPublisher.class);
        UserRepository users = mock(UserRepository.class);
        NotificationPreferenceService preferences = mock(NotificationPreferenceService.class);
        StaffNotificationPort adapter = new StaffNotificationAdapter(mails, users, preferences);
        UUID userId = UUID.randomUUID();
        User user = mock(User.class);
        when(user.getId()).thenReturn(userId);
        when(user.getEmail()).thenReturn("usuario21@example.com");
        when(user.getFirstNames()).thenReturn(null);
        when(users.findByIdAndDeletedAtIsNull(userId)).thenReturn(Optional.of(user));
        when(preferences.isEnabled(userId, PreferenceKey.STAFF_ACCESS_APPROVED)).thenReturn(true);

        assertThatCode(() -> adapter.requestResolved(UUID.randomUUID(), null, null,
                RequestStatus.APPROVED, null, userId)).doesNotThrowAnyException();

        verify(mails).send(EmailType.WHITELIST_DECISION, userId, "usuario21@example.com",
                Map.of("firstNames", "", "emailSolicitado", "",
                        "resultado", "APPROVED", "reason", ""));
    }

    @Test
    void invitationDeliveryIgnoresLifecycleOptOut() {
        NotificationEventPublisher mails = mock(NotificationEventPublisher.class);
        NotificationPreferenceService preferences = mock(NotificationPreferenceService.class);
        StaffNotificationPort adapter = new StaffNotificationAdapter(mails,
                mock(UserRepository.class), preferences);
        UUID invitationId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        String rawLink = "https://front.example/staff-invitation#token=secret-token";

        adapter.staffInvitationIssued(invitationId, organizationId, "usuario187@example.com", Role.GESTOR,
                "Alicia", rawLink, Instant.parse("2026-10-16T12:00:00Z"));

        verify(mails).send(EmailType.STAFF_INVITATION, "whitelist", invitationId,
                organizationId, "usuario187@example.com", Map.of("role", "GESTOR", "firstNames", "Alicia",
                        "enlace", rawLink, "expiresAt", "2026-10-16T12:00:00Z"));
        verify(preferences, never()).isEnabled(any(), any());
        verify(preferences, never()).getPreferences(any());
    }

    private static ReviewerNotice notice(UUID userId, String email, Boolean enabled) {
        return new ReviewerNotice() {
            @Override
            public UUID getUserId() {
                return userId;
            }

            @Override
            public String getEmail() {
                return email;
            }

            @Override
            public Boolean getEnabled() {
                return enabled;
            }
        };
    }
}
