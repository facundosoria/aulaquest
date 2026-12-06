package ar.edu.utn.frc.tup.p4.community.integration.users;

import ar.edu.utn.frc.tup.p4.authz.ServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.community.shared.exceptions.CommunityException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

/**
 * Micro-to-micro client towards users-service. Every call goes through the
 * gateway with an organization-scoped token from the shared authz-starter
 * provider. Tokens are never logged.
 */
@Component
public class UsersClient {

    /** Audience (target serviceId) the catalog associates with the profile scope. */
    static final String AUDIENCE = "users-service";

    /** Catalog scope that allows reading a user profile, the mini profile included. */
    static final String PROFILE_SCOPE = "users.profile.read";

    /** Catalog scope that allows resolving names in batch. */
    static final String BY_IDS_SCOPE = "users.directory.by-ids";

    /** Catalog scope that allows reading mini profiles in batch. */
    static final String MINI_BATCH_SCOPE = "users.profile.mini.read";

    /** Query parameter used to scope a service-token call to an organization. */
    static final String ORGANIZATION_PARAM = "organization_id";

    /** Most ids users-service accepts in one batch name lookup. */
    public static final int BY_IDS_MAX_IDS = 200;

    /** Response type of the batch name lookup. */
    private static final ParameterizedTypeReference<List<UserByIdResponse>> BY_IDS_TYPE =
            new ParameterizedTypeReference<>() { };

    /** Response type of the batch mini profile lookup. */
    private static final ParameterizedTypeReference<List<MiniProfileByIdRow>> MINI_BATCH_TYPE =
            new ParameterizedTypeReference<>() { };

    /** Gateway client (base URL = gateway, propagates the trace). */
    private final RestClient http;

    /** Shared starter provider for organization-scoped Users requests. */
    private final ServiceTokenProvider serviceTokenProvider;

    /**
     * Creates the client.
     * @param gatewayRestClient client whose base URL is the gateway
     * @param pServiceTokenProvider shared provider of organization-scoped tokens
     */
    public UsersClient(final RestClient gatewayRestClient,
            final ServiceTokenProvider pServiceTokenProvider) {
        this.http = gatewayRestClient;
        this.serviceTokenProvider = Objects.requireNonNull(pServiceTokenProvider, "serviceTokenProvider");
    }

    /**
     * Fetches the mini profile of a user through the gateway
     * ({@code GET /api/users/profile/{id}/mini}).
     * @param userId id of the user
     * @param organizationId organization the account must belong to (P9)
     * @return the profile, or empty when users-service answers 404
     */
    public Optional<UserMiniProfile> miniProfile(final UUID userId, final UUID organizationId) {
        final UUID resolvedOrganizationId = requireOrganization(organizationId);
        final UserMiniProfile profile;
        try {
            profile = http.get()
                    .uri("/api/users/profile/{id}/mini?" + ORGANIZATION_PARAM + "={org}",
                            userId, resolvedOrganizationId)
                    .header(HttpHeaders.AUTHORIZATION, bearer(PROFILE_SCOPE, resolvedOrganizationId))
                    .retrieve()
                    .body(UserMiniProfile.class);
        } catch (HttpClientErrorException.NotFound notFound) {
            // users-service answers 404 alike for a missing, deactivated
            // or not yet active account.
            return Optional.empty();
        }
        if (profile == null) {
            throw new IllegalStateException("The mini profile response carries no body");
        }
        return Optional.of(profile);
    }

    /**
     * Resolves a batch of users through the gateway ({@code POST /api/users/by-ids}).
     * @param userIds between 1 and {@link #BY_IDS_MAX_IDS} ids
     * @param organizationId organization the ids are resolved in (P9); ids of
     *        another organization come back with {@code found=false}
     * @return one row per distinct id, with {@code found}
     */
    public List<UserByIdResponse> usersByIds(final List<UUID> userIds, final UUID organizationId) {
        final UUID resolvedOrganizationId = requireOrganization(organizationId);
        final List<UserByIdResponse> rows = http.post()
                .uri("/api/users/by-ids?" + ORGANIZATION_PARAM + "={org}", resolvedOrganizationId)
                .header(HttpHeaders.AUTHORIZATION, bearer(BY_IDS_SCOPE, resolvedOrganizationId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("user_ids", userIds))
                .retrieve()
                .body(BY_IDS_TYPE);
        return rows == null ? List.of() : rows;
    }

    /**
     * Resolves a batch of mini profiles through the gateway
     * ({@code POST /api/users/profile/mini/by-ids}).
     * @param userIds between 1 and {@link #BY_IDS_MAX_IDS} ids
     * @param organizationId organization the ids are resolved in (P9); ids of
     *        another organization come back with {@code found=false}
     * @return one row per distinct id; only ACTIVE accounts are found
     */
    public List<MiniProfileByIdRow> miniProfilesByIds(final List<UUID> userIds, final UUID organizationId) {
        final UUID resolvedOrganizationId = requireOrganization(organizationId);
        final List<MiniProfileByIdRow> rows = http.post()
                .uri("/api/users/profile/mini/by-ids?" + ORGANIZATION_PARAM + "={org}", resolvedOrganizationId)
                .header(HttpHeaders.AUTHORIZATION, bearer(MINI_BATCH_SCOPE, resolvedOrganizationId))
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of("user_ids", userIds))
                .retrieve()
                .body(MINI_BATCH_TYPE);
        return rows == null ? List.of() : rows;
    }

    private String bearer(final String scope, final UUID organizationId) {
        try {
            final String token = serviceTokenProvider.token(AUDIENCE, List.of(scope), null, organizationId);
            if (token == null || token.isBlank()) {
                throw new IllegalStateException("The shared Users service token is blank");
            }
            return "Bearer " + token;
        } catch (final RuntimeException exception) {
            throw new IllegalStateException("The shared Users service token is unavailable", exception);
        }
    }

    // Same generic 404 as OrganizationPolicy.require: no organization detail leaks.
    private static UUID requireOrganization(final UUID organizationId) {
        if (organizationId == null) {
            throw CommunityException.notFound("Resource not found");
        }
        return organizationId;
    }
}
