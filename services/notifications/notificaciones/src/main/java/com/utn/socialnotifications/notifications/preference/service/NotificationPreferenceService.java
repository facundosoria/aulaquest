package com.utn.socialnotifications.notifications.preference.service;

import com.utn.socialnotifications.common.web.ApiException;
import com.utn.socialnotifications.notifications.category.cache.NotificationCategoryCatalog;
import com.utn.socialnotifications.notifications.preference.dto.NotificationPreferencesResponse;
import com.utn.socialnotifications.notifications.preference.dto.UpdateNotificationPreferencesRequest;
import com.utn.socialnotifications.notifications.preference.model.NotificationChannel;
import com.utn.socialnotifications.notifications.preference.model.NotificationChannelPreference;
import com.utn.socialnotifications.notifications.preference.model.NotificationPreference;
import com.utn.socialnotifications.notifications.preference.model.NotificationPreferenceCategory;
import com.utn.socialnotifications.notifications.preference.repository.NotificationChannelPreferenceRepository;
import com.utn.socialnotifications.notifications.preference.repository.NotificationPreferenceRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Service managing user notification preferences (HU-19).
 *
 * <p>The category × channel matrix is the in-app source of truth. IN_APP is enforced on the
 * bell. TELEGRAM and DISCORD are also enforced on 1:1 fan-out, together with
 * {@code UserExternalAccount} category sets. EMAIL is stored for the same matrix and is read
 * through {@link #isChannelEnabled}; the mail Kafka pipeline does not share this listener.</p>
 */
@Service
@SuppressWarnings("PMD.CommentSize")
public class NotificationPreferenceService {

    /** Persistence repository for in-app category preferences and sound. */
    private final NotificationPreferenceRepository repository;

    /** Per-channel cells. */
    private final NotificationChannelPreferenceRepository channelRepository;

    /** Category catalog for mapping event types to categories. */
    private final NotificationCategoryCatalog categoryCatalog;

    /**
     * Creates the service.
     *
     * @param prefRepository persistence repository.
     * @param catalog category catalog for event type resolution.
     */
    public NotificationPreferenceService(final NotificationPreferenceRepository prefRepository,
                                         @Autowired(required = false) final NotificationCategoryCatalog catalog) {
        this(prefRepository, null, catalog);
    }

    /**
     * Creates the service with per-channel storage.
     *
     * @param prefRepository persistence repository.
     * @param channelPrefs per-channel cells.
     * @param catalog category catalog for event type resolution.
     */
    @Autowired
    public NotificationPreferenceService(final NotificationPreferenceRepository prefRepository,
                                         @Autowired(required = false)
                                         final NotificationChannelPreferenceRepository channelPrefs,
                                         @Autowired(required = false) final NotificationCategoryCatalog catalog) {
        this.repository = prefRepository;
        this.channelRepository = channelPrefs;
        this.categoryCatalog = catalog;
    }

    /**
     * Gets notification preferences for a user, applying defaults for unset categories and channels.
     *
     * @param userId user identifier.
     * @return current preferences response.
     */
    @Transactional(readOnly = true)
    public NotificationPreferencesResponse getPreferences(final UUID userId) {
        Map<String, Boolean> categories = defaultCategoryMap();
        Map<String, Map<String, Boolean>> channels = defaultChannelMatrix();
        boolean soundEnabled = true;
        boolean chatSoundEnabled = true;

        for (NotificationPreference pref : repository.findByUserId(userId)) {
            String category = NotificationPreferenceCategory.toStandardCategory(pref.getCategory());
            if (category == null) {
                continue;
            }
            Map<String, Boolean> row = channels.get(category);
            if (row == null) {
                continue;
            }
            categories.put(category, pref.isEnabled());
            row.put(NotificationChannel.IN_APP.name(), pref.isEnabled());
            soundEnabled = pref.isSoundEnabled();
            chatSoundEnabled = pref.isChatSoundEnabled();
        }

        if (channelRepository != null) {
            for (NotificationChannelPreference cell : channelRepository.findByUserId(userId)) {
                Map<String, Boolean> row = channels.get(cell.getCategory());
                if (row == null) {
                    continue;
                }
                row.put(cell.getChannel(), cell.isEnabled());
                if (NotificationChannel.IN_APP.name().equals(cell.getChannel())) {
                    categories.put(cell.getCategory(), cell.isEnabled());
                }
            }
        }

        return new NotificationPreferencesResponse(categories, soundEnabled, chatSoundEnabled, channels);
    }

    /**
     * Updates notification preferences for a user.
     *
     * @param userId user identifier.
     * @param request preferences to update.
     * @return updated preferences response.
     */
    @Transactional
    public NotificationPreferencesResponse updatePreferences(final UUID userId,
                                                             final UpdateNotificationPreferencesRequest request) {
        if (request == null) {
            return getPreferences(userId);
        }
        validate(request);

        NotificationPreferencesResponse current = getPreferences(userId);
        boolean sound = request.soundEnabled() != null ? request.soundEnabled() : current.soundEnabled();
        boolean chatSound = request.chatSoundEnabled() != null
                ? request.chatSoundEnabled() : current.chatSoundEnabled();
        Instant now = Instant.now();

        Map<String, Boolean> updatedCategories = new LinkedHashMap<>(current.categories());
        Map<String, Map<String, Boolean>> updatedChannels = copyMatrix(current.channelPreferences());

        if (request.categories() != null) {
            request.categories().forEach((key, value) -> {
                String standardKey = NotificationPreferenceCategory.toStandardCategory(key);
                if (standardKey != null && value != null) {
                    updatedCategories.put(standardKey, value);
                    updatedChannels.get(standardKey).put(NotificationChannel.IN_APP.name(), value);
                }
            });
        }
        if (request.channelPreferences() != null) {
            request.channelPreferences().forEach((rawCategory, cells) -> {
                String standardKey = NotificationPreferenceCategory.toStandardCategory(rawCategory);
                if (standardKey == null || cells == null) {
                    return;
                }
                cells.forEach((rawChannel, enabled) -> {
                    NotificationChannel channel = NotificationChannel.from(rawChannel);
                    if (channel == null || enabled == null) {
                        return;
                    }
                    updatedChannels.get(standardKey).put(channel.name(), enabled);
                    if (channel == NotificationChannel.IN_APP) {
                        updatedCategories.put(standardKey, enabled);
                    }
                });
            });
        }

        persistInApp(userId, updatedCategories, sound, chatSound, now);
        persistChannels(userId, updatedChannels, now);
        return new NotificationPreferencesResponse(updatedCategories, sound, chatSound, updatedChannels);
    }

    /**
     * Checks whether in-app notifications of a given category or event type are enabled.
     *
     * @param userId user identifier.
     * @param eventTypeOrCategory event type or category name.
     * @return true if enabled or if preference is absent.
     */
    @Transactional(readOnly = true)
    public boolean isCategoryEnabled(final UUID userId, final String eventTypeOrCategory) {
        return isChannelEnabled(userId, eventTypeOrCategory, NotificationChannel.IN_APP);
    }

    /**
     * Checks whether a category should be delivered on a channel.
     *
     * @param userId user identifier.
     * @param eventTypeOrCategory event type or category name.
     * @param channel delivery channel.
     * @return true if enabled or if preference is absent.
     */
    @Transactional(readOnly = true)
    public boolean isChannelEnabled(final UUID userId, final String eventTypeOrCategory,
                                    final NotificationChannel channel) {
        if (channel == NotificationChannel.IN_APP
                && NotificationPreferenceCategory.isSecurityEvent(eventTypeOrCategory)) {
            return true;
        }
        String standardCategory = resolveStandardCategory(eventTypeOrCategory);
        if (standardCategory == null) {
            return true;
        }
        if (channelRepository != null) {
            return channelRepository.findByUserIdAndCategoryAndChannel(userId, standardCategory, channel.name())
                    .map(NotificationChannelPreference::isEnabled)
                    .orElseGet(() -> defaultFromLegacy(userId, standardCategory, channel));
        }
        return defaultFromLegacy(userId, standardCategory, channel);
    }

    /**
     * Checks whether sound is enabled for a user.
     *
     * @param userId user identifier.
     * @return true if sound is enabled (default).
     */
    @Transactional(readOnly = true)
    public boolean isSoundEnabled(final UUID userId) {
        return getPreferences(userId).soundEnabled();
    }

    private boolean defaultFromLegacy(final UUID userId, final String standardCategory,
                                      final NotificationChannel channel) {
        if (channel != NotificationChannel.IN_APP) {
            return true;
        }
        return repository.findByUserIdAndCategory(userId, standardCategory)
                .map(NotificationPreference::isEnabled)
                .orElse(true);
    }

    private void persistInApp(final UUID userId, final Map<String, Boolean> updatedCategories,
                              final boolean sound, final boolean chatSound, final Instant now) {
        List<NotificationPreference> toSave = new ArrayList<>();
        for (Map.Entry<String, Boolean> entry : updatedCategories.entrySet()) {
            String category = entry.getKey();
            boolean enabled = entry.getValue();
            NotificationPreference pref = repository.findByUserIdAndCategory(userId, category)
                    .orElseGet(() -> new NotificationPreference(userId, category, enabled, sound,
                            chatSound, now));
            pref.update(enabled, sound, chatSound, now);
            toSave.add(pref);
        }
        repository.saveAll(toSave);
    }

    private void persistChannels(final UUID userId, final Map<String, Map<String, Boolean>> matrix,
                                 final Instant now) {
        if (channelRepository == null) {
            return;
        }
        List<NotificationChannelPreference> toSave = new ArrayList<>();
        matrix.forEach((category, cells) -> cells.forEach((channel, enabled) -> {
            NotificationChannelPreference row = channelRepository
                    .findByUserIdAndCategoryAndChannel(userId, category, channel)
                    .orElseGet(() -> new NotificationChannelPreference(userId, category, channel, enabled, now));
            row.update(enabled, now);
            toSave.add(row);
        }));
        channelRepository.saveAll(toSave);
    }

    private void validate(final UpdateNotificationPreferencesRequest request) {
        if (request.categories() != null) {
            for (String rawCat : request.categories().keySet()) {
                if (!NotificationPreferenceCategory.isValid(rawCat)) {
                    throw ApiException.badRequest("Unknown category '" + rawCat
                            + "'. Permitted categories are: " + NotificationPreferenceCategory.ALL);
                }
            }
        }
        if (request.channelPreferences() != null) {
            request.channelPreferences().forEach((rawCat, cells) -> {
                if (!NotificationPreferenceCategory.isValid(rawCat)) {
                    throw ApiException.badRequest("Unknown category '" + rawCat
                            + "'. Permitted categories are: " + NotificationPreferenceCategory.ALL);
                }
                if (cells == null) {
                    return;
                }
                cells.keySet().forEach(rawChannel -> {
                    if (NotificationChannel.from(rawChannel) == null) {
                        throw ApiException.badRequest("Unknown channel '" + rawChannel
                                + "'. Permitted channels are: " + NotificationChannel.ALL);
                    }
                });
            });
        }
    }

    private String resolveStandardCategory(final String eventTypeOrCategory) {
        if (eventTypeOrCategory == null || eventTypeOrCategory.isBlank()) {
            return NotificationPreferenceCategory.SISTEMA;
        }
        String candidate = eventTypeOrCategory;
        if (categoryCatalog != null) {
            String mappedCategory = categoryCatalog.categoryOf(eventTypeOrCategory);
            if (mappedCategory != null && !"OTHER".equals(mappedCategory)) {
                candidate = mappedCategory;
            }
        }
        if ("ALERTS".equalsIgnoreCase(candidate) || "ALERTAS".equalsIgnoreCase(candidate)) {
            return NotificationPreferenceCategory.NOTAS;
        }
        String standard = NotificationPreferenceCategory.toStandardCategory(candidate);
        if (standard != null) {
            if ("ALERTS".equalsIgnoreCase(standard) || "ALERTAS".equalsIgnoreCase(standard)) {
                return NotificationPreferenceCategory.NOTAS;
            }
            return standard;
        }
        return NotificationPreferenceCategory.toPalCategory(candidate);
    }

    private static Map<String, Boolean> defaultCategoryMap() {
        Map<String, Boolean> categories = new LinkedHashMap<>();
        for (String cat : NotificationPreferenceCategory.ALL) {
            categories.put(cat, true);
        }
        return categories;
    }

    private static Map<String, Map<String, Boolean>> defaultChannelMatrix() {
        Map<String, Map<String, Boolean>> matrix = new LinkedHashMap<>();
        for (String cat : NotificationPreferenceCategory.ALL) {
            Map<String, Boolean> row = new LinkedHashMap<>();
            for (NotificationChannel channel : NotificationChannel.values()) {
                row.put(channel.name(), true);
            }
            matrix.put(cat, row);
        }
        return matrix;
    }

    private static Map<String, Map<String, Boolean>> copyMatrix(final Map<String, Map<String, Boolean>> source) {
        Map<String, Map<String, Boolean>> copy = defaultChannelMatrix();
        if (source == null) {
            return copy;
        }
        source.forEach((category, cells) -> {
            Map<String, Boolean> row = copy.get(category);
            if (row == null || cells == null) {
                return;
            }
            row.putAll(cells);
        });
        return copy;
    }
}
