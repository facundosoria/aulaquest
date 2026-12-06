package com.utn.socialnotifications.notifications.terms;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.notifications.cache.UnreadCountCacheService;
import com.utn.socialnotifications.notifications.model.UserNotification;
import com.utn.socialnotifications.notifications.preference.service.NotificationPreferenceService;
import com.utn.socialnotifications.notifications.repository.UserNotificationRepository;
import com.utn.socialnotifications.notifications.service.UserNotificationService;
import com.utn.socialnotifications.notifications.terms.TermsFanOutWriter.TermsNotice;
import com.utn.socialnotifications.support.Organizations;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class TermsFanOutWriterTest {

    private static final UUID EVENT_ID = UUID.fromString("7f6e5d4c-3b2a-4190-8d7c-6b5a4f3e2d1c");
    private static final UUID USER_A = UUID.fromString("3fa85f64-5717-4562-b3fc-2c963f66afa6");
    private static final UUID USER_B = UUID.fromString("c7d8e9f0-4444-4a1b-8c2d-000000000030");
    private static final TermsNotice NOTICE = new TermsNotice(EVENT_ID, "TERMS_VERSION_SCHEDULED", "v2",
            "Nuevos Términos y Condiciones en camino", "body", "/profile");

    private final UserNotificationRepository repository = mock(UserNotificationRepository.class);
    private final UserNotificationService bell = mock(UserNotificationService.class);
    private final UnreadCountCacheService unreadCounters = mock(UnreadCountCacheService.class);
    private final TermsFanOutWriter writer = new TermsFanOutWriter(repository, bell, unreadCounters);

    @Test
    @SuppressWarnings("unchecked")
    void writesOneRowPerNewUserAndSkipsUsersAlreadyNotifiedByTheSameEvent() {
        when(repository.findUserIdsNotifiedBy(eq(EVENT_ID), any(), eq(Organizations.ORG_B))).thenReturn(List.of(USER_B));

        int written = writer.writePage(List.of(USER_A, USER_B, USER_A), Organizations.ORG_B, NOTICE);

        assertEquals(1, written);
        ArgumentCaptor<List<UserNotification>> rows = ArgumentCaptor.forClass(List.class);
        verify(repository).saveAll(rows.capture());
        UserNotification row = rows.getValue().get(0);
        assertEquals(USER_A, row.getUserId());
        assertEquals(Organizations.ORG_B, row.getOrganizationId());
        assertEquals("TERMS_VERSION_SCHEDULED", row.getNotificationType());
        assertEquals("v2", row.getReferenceKey());
        assertEquals(EVENT_ID, row.getSourceEventId());
        assertEquals("/profile", row.getTargetUrl());
        verify(bell, times(1)).publishReceived(any(UserNotification.class));
    }

    @Test
    void emptyPageWritesNothing() {
        assertEquals(0, writer.writePage(List.of(), Organizations.ORG_B, NOTICE));

        verify(repository, never()).saveAll(any());
    }

    @Test
    void skipsUsersWhoDisabledSistema() {
        NotificationPreferenceService preferences = mock(NotificationPreferenceService.class);
        TermsFanOutWriter gated = new TermsFanOutWriter(repository, bell, unreadCounters, preferences);
        when(repository.findUserIdsNotifiedBy(eq(EVENT_ID), any(), eq(Organizations.ORG_B))).thenReturn(List.of());
        when(preferences.isCategoryEnabled(USER_A, "TERMS_VERSION_SCHEDULED")).thenReturn(false);
        when(preferences.isCategoryEnabled(USER_B, "TERMS_VERSION_SCHEDULED")).thenReturn(true);

        int written = gated.writePage(List.of(USER_A, USER_B), Organizations.ORG_B, NOTICE);

        assertEquals(1, written);
        verify(bell, times(1)).publishReceived(any(UserNotification.class));
    }

    @Test
    void archiveHidesTheNoticesAndResetsTheAffectedCounters() {
        when(repository.findUsersWithActiveReference("TERMS_VERSION_SCHEDULED", "v2", Organizations.ORG_B))
                .thenReturn(List.of(USER_A, USER_B));
        when(repository.archiveByReference("TERMS_VERSION_SCHEDULED", "v2", Organizations.ORG_B)).thenReturn(2);

        assertEquals(2, writer.archive("TERMS_VERSION_SCHEDULED", "v2", Organizations.ORG_B));

        verify(unreadCounters).reset(Organizations.ORG_B, USER_A);
        verify(unreadCounters).reset(Organizations.ORG_B, USER_B);
    }
}
