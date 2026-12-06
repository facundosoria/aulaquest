package com.utn.tpi.roadmap.clients.users;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenProvider;
import com.utn.tpi.roadmap.clients.auth.TechnicalTokenUnavailableException;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/** Tenant-scoped, bounded mini-profile batches for ranking enrichment. */
@Slf4j
final class BatchUserProfilesClient {

    /** Users mini-profile endpoint defined by the shared HTTP contract. */
    private static final String BATCH_PATH = "/api/users/profile/mini/by-ids";

    /** Users ByIdsRequest.MAX_IDS. */
    private static final int MAX_IDS = 200;
    /** Configured gateway client. */
    private final RestClient client;
    /** Endpoint, token, timeout and cache settings. */
    private final UserProfilesProperties properties;
    /** Organization-aware technical tokens. */
    private final TechnicalTokenProvider tokens;
    /** Monotonic clock for the per-lookup budget. */
    private final Ticker clock;
    /** Successful profiles, isolated by organization. */
    private final Cache<ProfileKey, UserProfile> found;
    /** Explicit missing or incomplete profiles with a shorter lifetime. */
    private final Cache<ProfileKey, Boolean> missing;
    /** Per-organization backoff; transient failures never become missing profiles. */
    private final Cache<UUID, Boolean> failures;

    /** Creates the batch reader without changing individual full-profile lookups.
     * @param restClient gateway client
     * @param settings external configuration
     * @param tokenProvider technical token provider
     * @param ticker monotonic clock
     */
    BatchUserProfilesClient(RestClient restClient, UserProfilesProperties settings,
                           TechnicalTokenProvider tokenProvider, Ticker ticker) {
        client = restClient;
        properties = settings;
        tokens = tokenProvider;
        clock = ticker;
        found = Caffeine.newBuilder().maximumSize(settings.cache().maxSize())
                .expireAfterWrite(settings.cache().ttl()).ticker(ticker).build();
        missing = Caffeine.newBuilder().maximumSize(settings.cache().maxSize())
                .expireAfterWrite(settings.cache().missingTtl()).ticker(ticker).build();
        failures = Caffeine.newBuilder().maximumSize(settings.cache().maxSize())
                .expireAfterWrite(settings.cache().failureTtl()).ticker(ticker).build();
    }

    /** Returns profiles, preserving completed batches on failure.
     * @param ids requested accounts
     * @return available requested profiles; downstream failure returns partial data
     */
    Map<UUID, UserProfile> profilesOf(List<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Optional<UUID> organization = OrganizationContext.current();
        if (organization.isEmpty()) {
            return Map.of();
        }
        UUID organizationId = organization.orElseThrow();
        List<UUID> distinct = List.copyOf(new LinkedHashSet<>(ids));
        Map<UUID, UserProfile> result = new HashMap<>();
        List<UUID> pending = distinct.stream().filter(id -> {
            ProfileKey key = new ProfileKey(organizationId, id);
            UserProfile profile = found.getIfPresent(key);
            if (profile != null) {
                result.put(id, profile);
            }
            return profile == null && missing.getIfPresent(key) == null;
        }).toList();
        long deadline = clock.read() + properties.cache().loadBudget().toNanos();
        for (int offset = 0; offset < pending.size() && clock.read() - deadline < 0; offset += MAX_IDS) {
            if (failures.getIfPresent(organizationId) != null) {
                break;
            }
            List<UUID> batch = pending.subList(offset, Math.min(offset + MAX_IDS, pending.size()));
            try {
                readBatch(organizationId, batch, result);
            } catch (RestClientException | TechnicalTokenUnavailableException | UserProfilesUnavailableException error) {
                failures.put(organizationId, Boolean.TRUE);
                log.warn("Users mini-profile batch unavailable; backing off for {}", properties.cache().failureTtl());
                break;
            }
        }
        return result;
    }

    private void readBatch(UUID organizationId, List<UUID> ids, Map<UUID, UserProfile> result) {
        String token = tokens.requireToken(properties.token().audience(), properties.token().miniScope());
        MiniProfile[] rows = client.post()
                .uri(properties.baseUrl() + BATCH_PATH + "?organization_id={organizationId}", organizationId)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .headers(headers -> headers.setBearerAuth(token))
                .body(new ByIds(ids))
                .retrieve().body(MiniProfile[].class);
        validateRows(ids, rows);
        for (MiniProfile row : rows) {
            cacheRow(organizationId, row, result);
        }
    }

    private void cacheRow(UUID organizationId, MiniProfile row, Map<UUID, UserProfile> result) {
        ProfileKey key = new ProfileKey(organizationId, row.id());
        if (Boolean.TRUE.equals(row.found()) && !isBlank(row.firstNames()) && !isBlank(row.lastNames())) {
            UserProfile profile = new UserProfile(row.id(), row.firstNames(), row.lastNames(), null, row.avatarUrl());
            found.put(key, profile);
            result.put(row.id(), profile);
        } else {
            missing.put(key, Boolean.TRUE);
        }
    }

    private static void validateRows(List<UUID> ids, MiniProfile... rows) {
        if (rows == null || rows.length != ids.size()) {
            throw new UserProfilesUnavailableException("Invalid mini-profile batch size", null);
        }
        Set<UUID> remaining = new LinkedHashSet<>(ids);
        for (MiniProfile row : rows) {
            if (row == null || row.found() == null || !remaining.remove(row.id())) {
                throw new UserProfilesUnavailableException("Invalid mini-profile batch identity", null);
            }
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** Cache identity includes the organization even for the same account id.
     * @param organizationId trusted organization
     * @param userId requested account
     */
    private record ProfileKey(UUID organizationId, UUID userId) { }

    /** Snake-case Users request.
     * @param userIds distinct accounts, at most 200
     */
    private record ByIds(@JsonProperty("user_ids") List<UUID> userIds) { }

    /** Only the mini-profile fields consumed by Roadmap; legajo is deliberately absent.
     * @param id account id
     * @param found explicit presence flag
     * @param firstNames given names
     * @param lastNames family names
     * @param avatarUrl signed avatar URL
     */
    private record MiniProfile(@JsonProperty("id") UUID id, @JsonProperty("found") Boolean found,
                               @JsonProperty("first_names") String firstNames,
                               @JsonProperty("last_names") String lastNames,
                               @JsonProperty("avatar_url") String avatarUrl) { }
}
