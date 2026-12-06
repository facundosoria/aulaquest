package com.utn.socialnotifications.notifications.preference.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.category.cache.NotificationCategoryCatalog;
import com.utn.socialnotifications.notifications.preference.dto.NotificationPreferencesResponse;
import com.utn.socialnotifications.notifications.preference.dto.UpdateNotificationPreferencesRequest;
import com.utn.socialnotifications.notifications.preference.model.NotificationChannel;
import com.utn.socialnotifications.notifications.preference.model.NotificationChannelPreference;
import com.utn.socialnotifications.notifications.preference.model.NotificationPreference;
import com.utn.socialnotifications.notifications.preference.repository.NotificationChannelPreferenceRepository;
import com.utn.socialnotifications.notifications.preference.repository.NotificationPreferenceRepository;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("HU-19 — NotificationPreferenceService Unit Tests")
class NotificationPreferenceServiceTest {

    private final NotificationPreferenceRepository repository = mock(NotificationPreferenceRepository.class);
    private final NotificationChannelPreferenceRepository channelRepository =
            mock(NotificationChannelPreferenceRepository.class);
    private final NotificationCategoryCatalog catalog = mock(NotificationCategoryCatalog.class);
    private NotificationPreferenceService service;
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        service = new NotificationPreferenceService(repository, channelRepository, catalog);
        when(channelRepository.findByUserId(userId)).thenReturn(List.of());
        when(channelRepository.findByUserIdAndCategoryAndChannel(any(), any(), any())).thenReturn(Optional.empty());
    }

    @Test
    @DisplayName("CA2: Usuario nuevo sin preferencias obtiene las 5 categorías activas y sonido activo")
    void getPreferencesDefaultsToAllEnabled() {
        when(repository.findByUserId(userId)).thenReturn(List.of());

        NotificationPreferencesResponse response = service.getPreferences(userId);

        assertTrue(response.soundEnabled());
        assertEquals(6, response.categories().size());
        assertTrue(response.categories().get("MENSAJES"));
        assertTrue(response.categories().get("DESAFIOS"));
        assertTrue(response.categories().get("NOTAS"));
        assertTrue(response.categories().get("SUBASTAS"));
        assertTrue(response.categories().get("SISTEMA"));
        assertTrue(response.categories().get("COMUNIDAD"));
    }

    @Test
    @DisplayName("CA1 & CA5: Obtener preferencias refleja los valores guardados en BD")
    void getPreferencesAppliesStoredRows() {
        NotificationPreference subastasDisabled = new NotificationPreference(
                userId, "SUBASTAS", false, false, Instant.now());
        when(repository.findByUserId(userId)).thenReturn(List.of(subastasDisabled));

        NotificationPreferencesResponse response = service.getPreferences(userId);

        assertFalse(response.soundEnabled());
        assertFalse(response.categories().get("SUBASTAS"));
        assertTrue(response.categories().get("DESAFIOS"));
    }

    @Test
    @DisplayName("CA6: Actualizar con categoría desconocida lanza ApiException 400 Bad Request")
    void updatePreferencesRejectsUnknownCategory() {
        UpdateNotificationPreferencesRequest request = new UpdateNotificationPreferencesRequest(
                Map.of("CATEGORIA_INVENTADA", false), true);

        ApiException ex = assertThrows(ApiException.class, () -> service.updatePreferences(userId, request));
        assertEquals(400, ex.getStatus().value());
    }

    @Test
    @DisplayName("CA1 & CA4: Actualizar preferencias guarda los estados en el repositorio")
    void updatePreferencesSavesValidChanges() {
        when(repository.findByUserId(userId)).thenReturn(List.of());
        when(repository.findByUserIdAndCategory(userId, "SUBASTAS")).thenReturn(Optional.empty());

        UpdateNotificationPreferencesRequest request = new UpdateNotificationPreferencesRequest(
                Map.of("SUBASTAS", false), false);

        NotificationPreferencesResponse response = service.updatePreferences(userId, request);

        assertFalse(response.categories().get("SUBASTAS"));
        assertFalse(response.soundEnabled());
        verify(repository).saveAll(any());
    }

    @Test
    @DisplayName("CA3: isCategoryEnabled devuelve false si la categoría fue desactivada")
    void isCategoryEnabledReturnsFalseWhenDisabled() {
        NotificationPreference disabled = new NotificationPreference(
                userId, "SUBASTAS", false, true, Instant.now());
        when(repository.findByUserIdAndCategory(userId, "SUBASTAS")).thenReturn(Optional.of(disabled));

        assertFalse(service.isCategoryEnabled(userId, "SUBASTAS"));
    }

    @Test
    @DisplayName("CA3: isCategoryEnabled resuelve eventType vía catálogo (AUCTION_START -> MARKET -> SUBASTAS)")
    void isCategoryEnabledResolvesViaCatalog() {
        when(catalog.categoryOf("AUCTION_START")).thenReturn("MARKET");
        NotificationPreference disabled = new NotificationPreference(
                userId, "SUBASTAS", false, true, Instant.now());
        when(repository.findByUserIdAndCategory(userId, "SUBASTAS")).thenReturn(Optional.of(disabled));

        assertFalse(service.isCategoryEnabled(userId, "AUCTION_START"));
    }

    @Test
    @DisplayName("CA3: isCategoryEnabled devuelve true si la categoría está activa o no fue configurada")
    void isCategoryEnabledDefaultsToTrue() {
        when(repository.findByUserIdAndCategory(userId, "DESAFIOS")).thenReturn(Optional.empty());

        assertTrue(service.isCategoryEnabled(userId, "DESAFIOS"));
    }

    @Test
    @DisplayName("Security events stay on the in-app bell even when Sistema is off")
    void securityEventsIgnoreSistemaPreference() {
        NotificationPreference disabled = new NotificationPreference(
                userId, "SISTEMA", false, true, Instant.now());
        when(repository.findByUserIdAndCategory(userId, "SISTEMA")).thenReturn(Optional.of(disabled));

        assertTrue(service.isCategoryEnabled(userId, "PASSWORD_CHANGED"));
        assertFalse(service.isCategoryEnabled(userId, "SISTEMA"));
    }

    @Test
    @DisplayName("Unknown legacy category rows do not break getPreferences")
    void getPreferencesSkipsUnknownLegacyCategories() {
        NotificationPreference unknown = new NotificationPreference(
                userId, "LEGACY_OTHER", false, true, Instant.now());
        NotificationPreference mensajes = new NotificationPreference(
                userId, "CHAT", false, true, Instant.now());
        when(repository.findByUserId(userId)).thenReturn(List.of(unknown, mensajes));

        NotificationPreferencesResponse response = service.getPreferences(userId);

        assertFalse(response.categories().get("MENSAJES"));
        assertTrue(response.categories().get("SISTEMA"));
        assertEquals(6, response.categories().size());
    }

    @Test
    @DisplayName("Channel matrix is returned with every category and channel")
    void getPreferencesIncludesChannelMatrix() {
        when(repository.findByUserId(userId)).thenReturn(List.of());
        when(channelRepository.findByUserId(userId)).thenReturn(List.of());

        NotificationPreferencesResponse response = service.getPreferences(userId);

        assertTrue(response.channelPreferences().get("MENSAJES").get("IN_APP"));
        assertTrue(response.channelPreferences().get("MENSAJES").get("TELEGRAM"));
        assertTrue(response.channelPreferences().get("DESAFIOS").get("DISCORD"));
    }

    @Test
    @DisplayName("Updating a channel cell persists the category x channel matrix")
    void updateChannelPreferencesSavesMatrix() {
        when(repository.findByUserId(userId)).thenReturn(List.of());
        when(channelRepository.findByUserId(userId)).thenReturn(List.of());
        when(channelRepository.findByUserIdAndCategoryAndChannel(any(), any(), any())).thenReturn(Optional.empty());

        UpdateNotificationPreferencesRequest request = new UpdateNotificationPreferencesRequest(
                null, null, Map.of("MENSAJES", Map.of("TELEGRAM", false, "DISCORD", true)));

        NotificationPreferencesResponse response = service.updatePreferences(userId, request);

        assertFalse(response.channelPreferences().get("MENSAJES").get("TELEGRAM"));
        assertTrue(response.channelPreferences().get("MENSAJES").get("DISCORD"));
        assertTrue(response.categories().get("MENSAJES"));
        verify(channelRepository).saveAll(any());
    }

    @Test
    @DisplayName("isChannelEnabled reads the stored cell")
    void isChannelEnabledReadsStoredCell() {
        when(catalog.categoryOf("CHAT_MESSAGE_SENT")).thenReturn("CHAT");
        when(channelRepository.findByUserIdAndCategoryAndChannel(userId, "MENSAJES", "TELEGRAM"))
                .thenReturn(Optional.of(new NotificationChannelPreference(
                        userId, "MENSAJES", "TELEGRAM", false, Instant.now())));

        assertFalse(service.isChannelEnabled(userId, "CHAT_MESSAGE_SENT", NotificationChannel.TELEGRAM));
    }

    @Test
    @DisplayName("El sonido del chat es independiente del sonido global")
    void chatSoundIsIndependentFromGlobalSound() {
        NotificationPreference stored = new NotificationPreference(
                userId, "MENSAJES", true, true, false, Instant.now());
        when(repository.findByUserId(userId)).thenReturn(List.of(stored));

        NotificationPreferencesResponse response = service.getPreferences(userId);

        assertTrue(response.soundEnabled());
        assertFalse(response.chatSoundEnabled());
    }

    @Test
    @DisplayName("Actualizar solo el sonido del chat no cambia el sonido global")
    void updatingChatSoundKeepsGlobalSound() {
        when(repository.findByUserId(userId)).thenReturn(List.of());
        when(repository.findByUserIdAndCategory(userId, "MENSAJES")).thenReturn(Optional.empty());

        NotificationPreferencesResponse response = service.updatePreferences(userId,
                new UpdateNotificationPreferencesRequest(null, null, false, null));

        assertTrue(response.soundEnabled());
        assertFalse(response.chatSoundEnabled());
    }

    @Test
    @DisplayName("Silenciar Comunidad frena avisos de comunidad en la campana")
    void silencingComunidadSilencesCommunityEvents() {
        when(catalog.categoryOf("COMMUNITY_ANSWER_RECEIVED")).thenReturn("COMMUNITY");
        NotificationPreference disabled = new NotificationPreference(
                userId, "COMUNIDAD", false, true, Instant.now());
        when(repository.findByUserIdAndCategory(userId, "COMUNIDAD")).thenReturn(Optional.of(disabled));

        assertFalse(service.isCategoryEnabled(userId, "COMMUNITY_ANSWER_RECEIVED"));
    }

    @Test
    @DisplayName("Silenciar Sistema ya no frena avisos de comunidad")
    void silencingSistemaNoLongerSilencesCommunityEvents() {
        when(catalog.categoryOf("COMMUNITY_ANSWER_RECEIVED")).thenReturn("COMMUNITY");
        when(catalog.categoryOf("SYSTEM_ALERT")).thenReturn("SYSTEM");
        NotificationPreference disabled = new NotificationPreference(
                userId, "SISTEMA", false, true, Instant.now());
        when(repository.findByUserIdAndCategory(userId, "SISTEMA")).thenReturn(Optional.of(disabled));

        assertTrue(service.isCategoryEnabled(userId, "COMMUNITY_ANSWER_RECEIVED"));
        assertFalse(service.isCategoryEnabled(userId, "SYSTEM_ALERT"));
    }

    @Test
    @DisplayName("Silenciar Sistema frena avisos de categorías creadas por administradores")
    void silencingSistemaSilencesAdminCreatedCategories() {
        when(catalog.categoryOf("CIRCULAR_DOCENTE")).thenReturn("SECRETARIA");
        NotificationPreference disabled = new NotificationPreference(
                userId, "SISTEMA", false, true, Instant.now());
        when(repository.findByUserIdAndCategory(userId, "SISTEMA")).thenReturn(Optional.of(disabled));

        assertFalse(service.isCategoryEnabled(userId, "CIRCULAR_DOCENTE"));
    }

    @Test
    @DisplayName("Silenciar Notas frena alertas académicas en la campana")
    void silencingNotasSilencesAcademicAlerts() {
        when(catalog.categoryOf("STUDENT_AT_HIGH_RISK")).thenReturn("ALERTS");
        NotificationPreference disabled = new NotificationPreference(
                userId, "NOTAS", false, true, Instant.now());
        when(repository.findByUserIdAndCategory(userId, "NOTAS")).thenReturn(Optional.of(disabled));

        assertFalse(service.isCategoryEnabled(userId, "STUDENT_AT_HIGH_RISK"));
        assertFalse(service.isCategoryEnabled(userId, "ALERTS"));
    }

    @Test
    @DisplayName("Notas habilitado permite alertas académicas en la campana")
    void enablingNotasAllowsAcademicAlerts() {
        when(catalog.categoryOf("STUDENT_AT_HIGH_RISK")).thenReturn("ALERTS");
        NotificationPreference enabled = new NotificationPreference(
                userId, "NOTAS", true, true, Instant.now());
        when(repository.findByUserIdAndCategory(userId, "NOTAS")).thenReturn(Optional.of(enabled));

        assertTrue(service.isCategoryEnabled(userId, "STUDENT_AT_HIGH_RISK"));
    }
}
