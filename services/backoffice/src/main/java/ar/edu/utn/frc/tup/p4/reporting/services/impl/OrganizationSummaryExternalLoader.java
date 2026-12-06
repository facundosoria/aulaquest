package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.administration.dtos.gitintegration.GitIntegrationResponseDto;
import ar.edu.utn.frc.tup.p4.administration.dtos.parameters.ParameterResponseDto;
import ar.edu.utn.frc.tup.p4.administration.services.GitIntegrationService;
import ar.edu.utn.frc.tup.p4.administration.services.GlobalParameterService;
import ar.edu.utn.frc.tup.p4.administration.services.SystemSettingService;
import ar.edu.utn.frc.tup.p4.reporting.dtos.organization.OrganizationReportProfile;
import ar.edu.utn.frc.tup.p4.reporting.services.OrganizationNamePort;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Safely resolves external organization metadata (T01, PAR-26, SYS-02, T05)
 * with fail-soft fallbacks for ORGANIZATION_SUMMARY exports.
 */
@Slf4j
final class OrganizationSummaryExternalLoader {

    private OrganizationSummaryExternalLoader() {
    }

    /** Resolves T01 organization identity profile without throwing.
     * @param port T01 organization name port
     * @param organizationId target organization identifier
     * @return resolved profile, or null when unavailable */
    static OrganizationReportProfile safeProfile(
            final OrganizationNamePort port, final UUID organizationId) {
        try {
            return port.findProfile(organizationId).orElse(null);
        } catch (RuntimeException ex) {
            log.warn("Could not resolve T01 profile for {}: {}",
                    organizationId, ex.getMessage());
            return null;
        }
    }

    /** Resolves PAR-26 institutional domains without throwing.
     * @param paramService global parameter service
     * @param organizationId target organization identifier
     * @return non-empty trimmed domain strings, or empty list */
    static List<String> safeDomains(
            final GlobalParameterService paramService,
            final UUID organizationId) {
        try {
            final ParameterResponseDto param = paramService
                    .findByKeyForOrganization(
                            GlobalParameterService.INSTITUTIONAL_DOMAINS_PARAMETER,
                            organizationId);
            return param == null ? List.of() : extractDomains(param.getValue());
        } catch (RuntimeException ex) {
            log.warn("Could not read PAR-26 domains for {}: {}",
                    organizationId, ex.getMessage());
            return List.of();
        }
    }

    /** Resolves SYS-02 time zone setting without throwing.
     * @param settingService system setting service
     * @param organizationId target organization identifier
     * @return trimmed time zone identifier, or null when missing */
    static String safeTimezone(
            final SystemSettingService settingService,
            final UUID organizationId) {
        try {
            return settingService.findSettingValueForOrganization(
                    SystemSettingService.TIME_ZONE_SETTING, organizationId)
                    .map(String::trim)
                    .filter(val -> !val.isBlank())
                    .orElse(null);
        } catch (RuntimeException ex) {
            log.warn("Could not read SYS-02 time zone for {}: {}",
                    organizationId, ex.getMessage());
            return null;
        }
    }

    /** Resolves T05 Git integration without throwing.
     * @param gitService Git integration service
     * @param organizationId target organization identifier
     * @return Git integration response, or null on failure */
    static GitIntegrationResponseDto safeGitIntegration(
            final GitIntegrationService gitService,
            final UUID organizationId) {
        try {
            return gitService.find(organizationId);
        } catch (RuntimeException ex) {
            log.warn("Could not read T05 Git integration for {}: {}",
                    organizationId, ex.getMessage());
            return null;
        }
    }

    private static List<String> extractDomains(final Object raw) {
        if (raw instanceof Collection<?> items) {
            return items.stream()
                    .filter(Objects::nonNull)
                    .map(String::valueOf)
                    .map(String::trim)
                    .filter(item -> !item.isBlank())
                    .toList();
        }
        if (raw instanceof String text && !text.isBlank()) {
            final String[] parts = text.split(",");
            final List<String> parsed = new ArrayList<>();
            for (final String part : parts) {
                if (!part.isBlank()) {
                    parsed.add(part.trim());
                }
            }
            return List.copyOf(parsed);
        }
        return List.of();
    }
}
