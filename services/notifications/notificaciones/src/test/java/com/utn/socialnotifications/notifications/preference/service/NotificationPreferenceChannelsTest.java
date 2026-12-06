package com.utn.socialnotifications.notifications.preference.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.preference.dto.NotificationPreferencesResponse;
import com.utn.socialnotifications.notifications.preference.dto.UpdateNotificationPreferencesRequest;
import com.utn.socialnotifications.notifications.preference.model.NotificationChannel;
import com.utn.socialnotifications.notifications.preference.model.NotificationChannelPreference;
import com.utn.socialnotifications.notifications.preference.model.NotificationPreference;
import com.utn.socialnotifications.notifications.preference.repository.NotificationChannelPreferenceRepository;
import com.utn.socialnotifications.notifications.preference.repository.NotificationPreferenceRepository;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Per-channel preferences: what is stored, what is ignored and what is refused. */
class NotificationPreferenceChannelsTest {

    private static final Instant AT = Instant.parse("2026-10-30T12:00:00Z");

    private final NotificationPreferenceRepository legacy = mock(NotificationPreferenceRepository.class);
    private final NotificationChannelPreferenceRepository cells = mock(NotificationChannelPreferenceRepository.class);
    private final NotificationPreferenceService service = new NotificationPreferenceService(legacy, cells, null);
    private final UUID user = UUID.randomUUID();

    @Test
    void aChannelCellOverridesTheDefaultAndInAppFollowsTheCategory() {
        when(legacy.findByUserId(user)).thenReturn(List.of(
                new NotificationPreference(user, "UNKNOWN", false, true, AT),
                new NotificationPreference(user, "MENSAJES", false, false, AT)));
        when(cells.findByUserId(user)).thenReturn(List.of(
                new NotificationChannelPreference(user, "MENSAJES", "EMAIL", false, AT),
                new NotificationChannelPreference(user, "NOTAS", "IN_APP", false, AT),
                new NotificationChannelPreference(user, "OTRA", "EMAIL", false, AT)));

        final NotificationPreferencesResponse prefs = service.getPreferences(user);

        assertThat(prefs.categories()).containsEntry("MENSAJES", false).containsEntry("NOTAS", false);
        assertThat(prefs.channelPreferences().get("MENSAJES")).containsEntry("EMAIL", false);
        assertThat(prefs.soundEnabled()).isFalse();
        assertThat(service.isSoundEnabled(user)).isFalse();
    }

    @Test
    void anEmptyUpdateAnswersTheCurrentPreferences() {
        assertThat(service.updatePreferences(user, null).categories()).containsEntry("MENSAJES", true);
        verify(legacy, never()).saveAll(anyList());
    }

    @Test
    void unknownCategoriesOrChannelsAreRefused() {
        assertThrows(ApiException.class, () -> service.updatePreferences(user,
                new UpdateNotificationPreferencesRequest(Map.of("NOPE", true), null)));
        assertThrows(ApiException.class, () -> service.updatePreferences(user,
                new UpdateNotificationPreferencesRequest(null, null, Map.of("NOPE", Map.of("EMAIL", true)))));
        assertThrows(ApiException.class, () -> service.updatePreferences(user,
                new UpdateNotificationPreferencesRequest(null, null, Map.of("MENSAJES", Map.of("FAX", true)))));
    }

    @Test
    void anInAppCellAlsoTurnsTheCategoryAndEmptyCellsAreSkipped() {
        final Map<String, Map<String, Boolean>> matrix = new HashMap<>();
        matrix.put("MENSAJES", Map.of("IN_APP", false));
        matrix.put("NOTAS", null);
        when(legacy.findByUserIdAndCategory(any(), any())).thenReturn(Optional.empty());
        when(cells.findByUserIdAndCategoryAndChannel(any(), any(), any())).thenReturn(Optional.empty());

        final NotificationPreferencesResponse prefs = service.updatePreferences(user,
                new UpdateNotificationPreferencesRequest(null, null, matrix));

        assertThat(prefs.categories()).containsEntry("MENSAJES", false);
        verify(cells).saveAll(anyList());
    }

    @Test
    void aStoredCellDecidesItsChannelAndAMissingOneFallsBackToTheCategory() {
        when(cells.findByUserIdAndCategoryAndChannel(user, "MENSAJES", "EMAIL")).thenReturn(Optional.of(
                new NotificationChannelPreference(user, "MENSAJES", "EMAIL", false, AT)));
        when(cells.findByUserIdAndCategoryAndChannel(user, "MENSAJES", "TELEGRAM")).thenReturn(Optional.empty());

        assertThat(service.isChannelEnabled(user, "MENSAJES", NotificationChannel.EMAIL)).isFalse();
        assertThat(service.isChannelEnabled(user, "MENSAJES", NotificationChannel.TELEGRAM)).isTrue();
        assertThat(service.isChannelEnabled(user, "SOMETHING_ELSE", NotificationChannel.EMAIL)).isTrue();
    }
}
