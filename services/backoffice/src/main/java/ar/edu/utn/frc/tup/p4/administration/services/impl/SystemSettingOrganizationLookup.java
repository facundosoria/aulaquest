package ar.edu.utn.frc.tup.p4.administration.services.impl;

import ar.edu.utn.frc.tup.p4.administration.entities.OrganizationSystemSetting;
import ar.edu.utn.frc.tup.p4.administration.entities.SystemSetting;
import ar.edu.utn.frc.tup.p4.administration.repositories.OrganizationSystemSettingRepository;
import ar.edu.utn.frc.tup.p4.administration.repositories.SystemSettingRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;

import java.util.Optional;
import java.util.UUID;

/**
 * Resolves organization setting overrides and catalog fallbacks without adding
 * lookup complexity to {@link SystemSettingServiceImpl}.
 */
@RequiredArgsConstructor
final class SystemSettingOrganizationLookup {

    /** Catalog repository holding default system settings. */
    private final SystemSettingRepository catalogRepository;

    /** Override repository holding per-organization setting values. */
    private final OrganizationSystemSettingRepository organizationRepository;

    /** JSON mapper used when a setting's catalog type is JSON. */
    private final ObjectMapper objectMapper;

    /**
     * Resolves an organization text setting override or catalog fallback.
     *
     * @param settingKey target setting key
     * @param organizationId target organization identifier
     * @return trimmed non-blank value, or empty
     */
    Optional<String> findTextValue(final String settingKey,
                                   final UUID organizationId) {
        if (organizationId == null || settingKey == null
                || settingKey.isBlank()) {
            return Optional.empty();
        }
        final Optional<SystemSetting> catalog =
                catalogRepository.findById(settingKey);
        if (catalog.isEmpty()) {
            return Optional.empty();
        }
        final Optional<OrganizationSystemSetting> override = organizationRepository
                .findByOrganizationIdAndSettingKey(organizationId, settingKey);
        final String raw = override
                .map(OrganizationSystemSetting::getValue)
                .orElse(catalog.get().getValue());
        final Object decoded = decodeValue(catalog.get(), raw, objectMapper);
        return decoded instanceof String text && !text.isBlank()
                ? Optional.of(text.trim()) : Optional.empty();
    }

    /**
     * Decodes a stored system setting value according to its catalog type.
     *
     * @param setting catalog metadata holding {@code valueType}
     * @param rawValue persisted raw value string
     * @param mapper JSON mapper used when type is {@code JSON}
     * @return decoded value or the raw string when JSON parsing fails
     */
    static Object decodeValue(final SystemSetting setting,
                              final String rawValue,
                              final ObjectMapper mapper) {
        if (!SystemSetting.TYPE_JSON.equals(setting.getValueType())) {
            return rawValue;
        }
        try {
            return mapper.readValue(rawValue, Object.class);
        } catch (JsonProcessingException ex) {
            return rawValue;
        }
    }
}
