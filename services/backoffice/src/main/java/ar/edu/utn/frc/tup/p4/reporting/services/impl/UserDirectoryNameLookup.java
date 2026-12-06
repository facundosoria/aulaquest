package ar.edu.utn.frc.tup.p4.reporting.services.impl;

import ar.edu.utn.frc.tup.p4.common.integration.ServiceTokenException;
import ar.edu.utn.frc.tup.p4.configs.OrganizationContext;
import ar.edu.utn.frc.tup.p4.reporting.configs.names.ExportNameClients;
import ar.edu.utn.frc.tup.p4.reporting.configs.names.ExportNamesProperties;
import ar.edu.utn.frc.tup.p4.reporting.dtos.names.T01UserByIdDto;
import ar.edu.utn.frc.tup.p4.reporting.dtos.names.T01UserIdsRequestDto;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Names of students and authors from users-service (T01), with
 * POST /api/users/by-ids?organization_id= in batches of up to 200 (#254).
 * The route is tenant-scoped: each call carries a token that asserts the
 * organization of the export. A failed batch stops the lookup and leaves the
 * neutral labels.
 */
@Slf4j
@RequiredArgsConstructor
final class UserDirectoryNameLookup {

    /** Rows of the batch lookup. */
    private static final ParameterizedTypeReference<List<T01UserByIdDto>> USER_ROWS =
            new ParameterizedTypeReference<>() {
            };

    /** Client of users-service, its token audience and the token provider. */
    private final ExportNameClients clients;

    /** Path, scope and batch size of the lookup. */
    private final ExportNamesProperties properties;

    /**
     * Names of the users, keyed by the id as the caller wrote it.
     *
     * @param userIds identifiers; those that are not canonical UUIDs are skipped
     * @param organizationId organization of the export; without one nothing is asked
     * @return the known names; an unknown or nameless user is absent
     */
    Map<String, String> namesOf(final Collection<String> userIds, final UUID organizationId) {
        if (organizationId == null) {
            // The route asks for an organization.
            return Map.of();
        }
        final Map<UUID, String> requested = canonicalIds(userIds);
        final List<UUID> ids = new ArrayList<>(requested.keySet());
        final Map<String, String> names = new HashMap<>();
        final int size = properties.getUsersBatchSize();
        for (int from = 0; from < ids.size(); from += size) {
            final Optional<List<T01UserByIdDto>> rows =
                    lookUp(ids.subList(from, Math.min(ids.size(), from + size)), organizationId);
            if (rows.isEmpty()) {
                // Users answered with an error: the next batches would fail the same way.
                break;
            }
            collect(rows.get(), requested, names);
        }
        return names;
    }

    // Distinct canonical UUIDs, each with the text the caller sent.
    private static Map<UUID, String> canonicalIds(final Collection<String> ids) {
        final Map<UUID, String> canonical = new LinkedHashMap<>();
        if (ids != null) {
            for (String id : ids) {
                if (CanonicalUuids.isCanonical(id)) {
                    canonical.putIfAbsent(UUID.fromString(id), id);
                }
            }
        }
        return canonical;
    }

    private Optional<List<T01UserByIdDto>> lookUp(final List<UUID> batch, final UUID organizationId) {
        final String scope = properties.getUsersDirectoryScope();
        try {
            final String token = clients.tokens().tokenForOrganization(clients.usersAudience(), scope,
                    organizationId);
            final List<T01UserByIdDto> rows = clients.users().post()
                    .uri(builder -> builder.path(properties.getUsersDirectoryPath())
                            .queryParam(OrganizationContext.ORGANIZATION_QUERY_PARAM, organizationId)
                            .build())
                    .headers(headers -> headers.setBearerAuth(token))
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(new T01UserIdsRequestDto(List.copyOf(batch)))
                    .retrieve()
                    .body(USER_ROWS);
            return Optional.of(rows != null ? rows : List.of());
        } catch (HttpClientErrorException rejected) {
            if (rejected.getStatusCode().isSameCodeAs(HttpStatus.UNAUTHORIZED)) {
                // A rejected token is not reused for the next export of this organization.
                clients.tokens().invalidateForOrganization(clients.usersAudience(), scope, organizationId);
            }
            log.warn("Users rejected the name lookup of {} ids with {} (scope {}): neutral labels stay",
                    batch.size(), rejected.getStatusCode().value(), scope);
        } catch (RestClientException unavailable) {
            log.warn("Users is unavailable for the name lookup of {} ids: neutral labels stay: {}",
                    batch.size(), unavailable.getClass().getSimpleName());
        } catch (ServiceTokenException noToken) {
            log.warn("No service token for the name lookup in Users: neutral labels stay");
        }
        return Optional.empty();
    }

    private static void collect(final List<T01UserByIdDto> rows, final Map<UUID, String> requested,
                                final Map<String, String> names) {
        for (T01UserByIdDto row : rows) {
            if (row == null || !row.isFound() || !CanonicalUuids.isCanonical(row.getUserId())) {
                continue;
            }
            final String asked = requested.get(UUID.fromString(row.getUserId()));
            final String name = fullName(row.getFirstNames(), row.getLastNames());
            if (asked != null && name != null) {
                names.put(asked, name);
            }
        }
    }

    private static String fullName(final String firstNames, final String lastNames) {
        final String first = firstNames == null ? "" : firstNames.trim();
        final String last = lastNames == null ? "" : lastNames.trim();
        final String name = (first + " " + last).trim();
        return name.isEmpty() ? null : name;
    }
}
