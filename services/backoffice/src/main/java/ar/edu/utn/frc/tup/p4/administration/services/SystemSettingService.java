package ar.edu.utn.frc.tup.p4.administration.services;

import ar.edu.utn.frc.tup.p4.administration.dtos.settings.SystemSettingResponseDto;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Use case port of the system settings SYS-01..07 (HU19).
 */
public interface SystemSettingService {

    /** Catalog key for the configured organization/platform time zone. */
    String TIME_ZONE_SETTING = "SYS-02";

    /**
     * Lists every system setting in key order.
     *
     * @return the current value and version of each setting, never null
     */
    List<SystemSettingResponseDto> findAll();

    /**
     * Saves and audits a value; unknown key answers 404, broken rule 400.
     *
     * @param key setting key, e.g. SYS-03
     * @param value new value as it arrived on the wire
     * @param actorId identifier of the acting user, injected by the gateway
     * @return the setting with its new version
     */
    SystemSettingResponseDto update(String key, Object value, String actorId);

    /**
     * Reads the report day limits (SYS-05). Falls back to
     * {@link ReportLimits#DEFAULTS} when the setting cannot be read,
     * so a report never fails over it.
     *
     * @return the current limits
     */
    ReportLimits findReportLimits();

    /**
     * Reads the logo of an organization (SYS-07): its own value or the
     * catalog one. It takes the organization as an argument because the
     * exports run in a thread with no request.
     *
     * @param organizationId organization whose logo is asked for
     * @return the logo as a base64 data URL, or empty
     */
    Optional<String> findOrganizationLogo(UUID organizationId);

    /**
     * Reads a string system setting for an explicit organization (override
     * first, then catalog default), safe for background worker threads.
     *
     * @param settingKey     setting key such as {@code SYS-02}
     * @param organizationId target organization identifier
     * @return non-blank resolved setting value, or empty if absent
     */
    default Optional<String> findSettingValueForOrganization(
            final String settingKey, final UUID organizationId) {
        return Optional.empty();
    }
}
