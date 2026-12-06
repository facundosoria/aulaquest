package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.configs.T01ClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t01.T01OrganizationClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.configs.t01.T01UsersClientProperties;
import ar.edu.utn.frc.tup.p4.reporting.dtos.organization.OrganizationReportProfile;
import ar.edu.utn.frc.tup.p4.reporting.dtos.organization.T01OrganizationDto;
import ar.edu.utn.frc.tup.p4.reporting.services.OrganizationNamePort;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Organization metadata and logo resolver backed by users-service (T01)
 * via the platform Gateway.
 */
@Slf4j
@Primary
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        name = "reporting.access.t01-organization-name-enabled",
        havingValue = "true")
public class T01OrganizationNameAdapter implements OrganizationNamePort {

    /**
     * Maximum raw {@code logo_url} length retained in memory; covers a 512 KB
     * base64 data URL without retaining multi-megabyte unvalidated payloads.
     */
    private static final int MAX_RAW_LOGO_URL_LENGTH = 700_000;

    /** Client to T01 with base path {@code /api/users}, injected by name. */
    private final RestClient t01OrganizationRestClient;

    /** Source of the service tokens, one per organization. */
    private final ServiceTokenProvider tokenProvider;

    /** Route, scope and cache times of the lookup. */
    private final T01OrganizationClientProperties properties;

    /** Base path and token audience of users-service. */
    private final T01UsersClientProperties users;

    /** Gateway configuration used to validate same-origin absolute logo URLs. */
    private final T01ClientProperties gateway;

    /** Source of the instant, so the cache can be tested. */
    private final Clock clock;

    /** Cached organization metadata and optional logo by organization id. */
    private final Map<UUID, CachedOrganization> cache = new ConcurrentHashMap<>();

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<String> displayName(final UUID organizationId) {
        if (organizationId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(resolveOrganization(organizationId).getProfile())
                .map(OrganizationReportProfile::getDisplayName);
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<OrganizationReportProfile> findProfile(final UUID organizationId) {
        if (organizationId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(resolveOrganization(organizationId).getProfile());
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<String> logoDataUrl(final UUID organizationId) {
        if (organizationId == null) {
            return Optional.empty();
        }
        final Instant now = clock.instant();
        final CachedOrganization entry = resolveOrganization(organizationId);
        if (entry.isLogoResolved()
                && entry.getLogoExpiresAt() != null
                && entry.getLogoExpiresAt().isAfter(now)) {
            return Optional.ofNullable(entry.getLogoDataUrl());
        }
        if (entry.getProfile() == null
                && !StringUtils.hasText(entry.getSlug())
                && !StringUtils.hasText(entry.getRawLogoUrl())) {
            cache.put(organizationId, entry.withLogo(null, entry.getOrgExpiresAt()));
            return Optional.empty();
        }
        final T01OrganizationLogoSupport logoSupport = new T01OrganizationLogoSupport(
                t01OrganizationRestClient, tokenProvider, properties, users, gateway);
        final String resolvedLogo = logoSupport.resolveLogoDataUrl(
                organizationId, entry.getSlug(), entry.getRawLogoUrl());
        final Duration logoTtl = resolvedLogo != null
                ? properties.getCacheTtl()
                : properties.getFailureTtl();
        cache.put(organizationId, entry.withLogo(resolvedLogo, now.plus(logoTtl)));
        return Optional.ofNullable(resolvedLogo);
    }

    private CachedOrganization resolveOrganization(final UUID organizationId) {
        final Instant now = clock.instant();
        final CachedOrganization cached = cache.get(organizationId);
        if (cached != null && cached.getOrgExpiresAt().isAfter(now)) {
            return cached;
        }
        final Optional<T01OrganizationDto> dto = fetchOrganization(organizationId);
        final OrganizationReportProfile profile = dto
                .flatMap(T01OrganizationNameAdapter::profileOf)
                .orElse(null);
        final String slug = trimOrNull(dto.map(T01OrganizationDto::getSlug).orElse(null));
        final String rawLogoUrl = capRawLogoUrl(
                trimOrNull(dto.map(T01OrganizationDto::getLogoUrl).orElse(null)),
                organizationId);
        final Duration orgTtl = profile != null
                ? properties.getCacheTtl()
                : properties.getFailureTtl();
        final CachedOrganization fresh = new CachedOrganization(
                profile, slug, rawLogoUrl, null, false, now.plus(orgTtl), null);
        cache.values().removeIf(old -> !old.isAnyValidAt(now));
        cache.put(organizationId, fresh);
        return fresh;
    }

    private Optional<T01OrganizationDto> fetchOrganization(final UUID organizationId) {
        try {
            return Optional.ofNullable(askRenewingTheToken(organizationId));
        } catch (HttpClientErrorException rejected) {
            log.warn("T01 rejected lookup of org {} with {}: scope {} route {}{}",
                    organizationId, rejected.getStatusCode().value(),
                    properties.getScope(), users.getBasePath(),
                    properties.getOrganizationPath());
            return Optional.empty();
        } catch (RestClientException unavailable) {
            log.warn("T01 unavailable for org {}: {}",
                    organizationId, unavailable.getMessage());
            return Optional.empty();
        } catch (ServiceTokenException noToken) {
            log.warn("No service token for T01 ({})", noToken.getMessage());
            return Optional.empty();
        }
    }

    private T01OrganizationDto askRenewingTheToken(final UUID organizationId) {
        try {
            return ask(organizationId);
        } catch (HttpClientErrorException.Unauthorized expired) {
            tokenProvider.invalidateForOrganization(users.getAudience(),
                    properties.getScope(), organizationId);
            return ask(organizationId);
        }
    }

    private T01OrganizationDto ask(final UUID organizationId) {
        final String token = tokenProvider.tokenForOrganization(
                users.getAudience(), properties.getScope(), organizationId);
        return t01OrganizationRestClient.get()
                .uri(properties.getOrganizationPath(), organizationId)
                .headers(headers -> headers.setBearerAuth(token))
                .retrieve()
                .body(T01OrganizationDto.class);
    }

    private static Optional<OrganizationReportProfile> profileOf(
            final T01OrganizationDto dto) {
        final Optional<String> resolvedName = nameOf(dto);
        if (resolvedName.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new OrganizationReportProfile(
                resolvedName.get(),
                trimOrNull(dto.getSlug()),
                trimOrNull(dto.getStatus())));
    }

    private static Optional<String> nameOf(final T01OrganizationDto dto) {
        if (dto == null) {
            return Optional.empty();
        }
        final String display = trimOrNull(dto.getDisplayName());
        if (display != null) {
            return Optional.of(display);
        }
        return Optional.ofNullable(trimOrNull(dto.getName()));
    }

    private static String trimOrNull(final String value) {
        return value != null && !value.isBlank() ? value.trim() : null;
    }

    private static String capRawLogoUrl(final String value, final UUID organizationId) {
        if (value == null || value.length() <= MAX_RAW_LOGO_URL_LENGTH) {
            return value;
        }
        log.warn("Discarding oversized T01 logo_url ({} chars) for organization {}",
                value.length(), organizationId);
        return null;
    }

    /** Cached organization profile and lazily resolved logo bytes. */
    @Getter
    private static final class CachedOrganization {

        /** Resolved organization profile metadata. */
        private final OrganizationReportProfile profile;

        /** Organization slug from Tema 01. */
        private final String slug;

        /** Raw logo URI from Tema 01 private lookup. */
        private final String rawLogoUrl;

        /** Normalized PNG data URL, when resolved. */
        private final String logoDataUrl;

        /** Whether logo resolution has already been attempted. */
        private final boolean logoResolved;

        /** Expiration instant for profile metadata. */
        private final Instant orgExpiresAt;

        /** Expiration instant for logo resolution. */
        private final Instant logoExpiresAt;

        private CachedOrganization(
                final OrganizationReportProfile orgProfile,
                final String orgSlug,
                final String orgRawLogoUrl,
                final String resolvedLogoDataUrl,
                final boolean resolvedLogoFlag,
                final Instant orgExpiry,
                final Instant logoExpiry) {
            this.profile = orgProfile;
            this.slug = orgSlug;
            this.rawLogoUrl = orgRawLogoUrl;
            this.logoDataUrl = resolvedLogoDataUrl;
            this.logoResolved = resolvedLogoFlag;
            this.orgExpiresAt = orgExpiry;
            this.logoExpiresAt = logoExpiry;
        }

        private CachedOrganization withLogo(
                final String resolvedLogo, final Instant expiresAt) {
            final String retainedRaw = resolvedLogo != null ? null : rawLogoUrl;
            return new CachedOrganization(
                    profile, slug, retainedRaw, resolvedLogo, true, orgExpiresAt, expiresAt);
        }

        private boolean isAnyValidAt(final Instant now) {
            return orgExpiresAt.isAfter(now)
                    || (logoExpiresAt != null && logoExpiresAt.isAfter(now));
        }
    }
}
