package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.security.OrganizationScope;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.external.UserBatchRosterResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.external.UserRosterByIdDto;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Helper component to enrich participant DTOs with external user profiles.
 */
@Component
@SuppressWarnings("PMD.GodClass")
public class CohortParticipantProfileEnricher {

    /** Logger instance for profile enricher. */
    private static final Logger LOGGER = LoggerFactory.getLogger(CohortParticipantProfileEnricher.class);

    /** Adapter extracting fields from raw map responses. */
    private final UserProfileMapAdapter mapAdapter;

    /**
     * Default constructor for spring and testing.
     */
    public CohortParticipantProfileEnricher() {
        this(new UserProfileMapAdapter());
    }

    /**
     * Constructs the profile enricher with map adapter.
     *
     * @param adapter map adapter
     */
    public CohortParticipantProfileEnricher(UserProfileMapAdapter adapter) {
        this.mapAdapter = adapter != null ? adapter : new UserProfileMapAdapter();
    }

    /**
     * Enriches a list of participant DTOs using batch user lookup by emails.
     * Fallback to single profile lookup by userId is performed when email is absent.
     *
     * @param dtos list of participant DTOs
     * @param client external profile client
     */
    public void enrichParticipantsBatch(List<CohortParticipantDto> dtos, UsersProfileClient client) {
        enrichParticipantsBatch(dtos, client, OrganizationScope.current());
    }

    /**
     * Enriches participants using the cohort's organization.
     * @param dtos participant DTOs to enrich
     * @param client external profile client
     * @param organizationId organization used for the lookup
     */
    public void enrichParticipantsBatch(List<CohortParticipantDto> dtos, UsersProfileClient client,
                                        UUID organizationId) {
        Set<String> resolved = enrichFromBatch(dtos, client, organizationId);
        enrichUnresolved(dtos, resolved, client, organizationId);
    }

    /** Enriches participants from a batch lookup.
     * @param dtos participants to update
     * @param client Users profile client
     * @param organizationId owning organization
     * @return email keys resolved by the batch */
    public Set<String> enrichFromBatch(List<CohortParticipantDto> dtos, UsersProfileClient client,
                                       UUID organizationId) {
        if (client == null || dtos == null || dtos.isEmpty()) {
            return Set.of();
        }
        fillMissingEmails(dtos, client, organizationId);
        List<String> emails = extractEmails(dtos);
        Map<String, UserBatchRosterResponseDto> batchProfiles = emails.isEmpty()
                ? Map.of()
                : fetchBatchProfiles(emails, client, organizationId);
        for (CohortParticipantDto dto : dtos) {
            String key = emailKey(dto);
            UserBatchRosterResponseDto batchUser = key != null ? batchProfiles.get(key) : null;
            if (batchUser != null) {
                enrichFromBatch(dto, batchUser);
            }
        }
        return batchProfiles.keySet();
    }

    /**
     * Looks up, one by one, the participants the batch did not answer and that
     * have an account. One call each: meant for a page, not for a whole cohort.
     * @param dtos participant DTOs to enrich
     * @param resolved lowercase emails the batch already answered
     * @param client external profile client
     * @param organizationId organization used for the lookup
     */
    public void enrichUnresolved(List<CohortParticipantDto> dtos, Set<String> resolved,
                                 UsersProfileClient client, UUID organizationId) {
        if (client == null || dtos == null) {
            return;
        }
        for (CohortParticipantDto dto : dtos) {
            String key = emailKey(dto);
            if (dto.getUserId() != null && (key == null || !resolved.contains(key))) {
                enrichWithUserProfile(dto, dto.getUserId(), client, organizationId);
            }
        }
    }

    // Users can recover missing email and name data from the account id.
    private void fillMissingEmails(List<CohortParticipantDto> dtos, UsersProfileClient client,
                                   UUID organizationId) {
        List<UUID> ids = dtos.stream()
                .filter(dto -> dto.getUserId() != null && emailKey(dto) == null)
                .map(CohortParticipantDto::getUserId)
                .distinct()
                .toList();
        if (ids.isEmpty()) {
            return;
        }
        Map<UUID, UserRosterByIdDto> rows = new HashMap<>();
        try {
            for (UserRosterByIdDto row : client.fetchRosterByIds(ids, organizationId)) {
                if (row != null && row.found() && row.userId() != null) {
                    rows.put(row.userId(), row);
                }
            }
        } catch (RuntimeException ex) {
            LOGGER.debug("Error during roster lookup by ids: {}", ex.getMessage());
            return;
        }
        for (CohortParticipantDto dto : dtos) {
            UserRosterByIdDto row = dto.getUserId() != null && emailKey(dto) == null
                    ? rows.get(dto.getUserId())
                    : null;
            if (row != null) {
                applyRosterRow(dto, row);
            }
        }
    }

    private void applyRosterRow(CohortParticipantDto dto, UserRosterByIdDto row) {
        if (row.email() != null && !row.email().isBlank()) {
            dto.setEmail(row.email().trim());
        }
        if (dto.getFirstName() == null && row.firstNames() != null) {
            dto.setFirstName(row.firstNames());
        }
        if (dto.getLastName() == null && row.lastNames() != null) {
            dto.setLastName(row.lastNames());
        }
        if (dto.getFullName() == null || dto.getFullName().isBlank()) {
            applyFullName(dto, null);
        }
    }

    private String emailKey(CohortParticipantDto dto) {
        return dto.getEmail() != null ? dto.getEmail().trim().toLowerCase(Locale.ROOT) : null;
    }

    private List<String> extractEmails(List<CohortParticipantDto> dtos) {
        return dtos.stream()
                .map(CohortParticipantDto::getEmail)
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(e -> !e.isEmpty())
                .distinct()
                .toList();
    }

    private Map<String, UserBatchRosterResponseDto> fetchBatchProfiles(List<String> emails, UsersProfileClient client,
                                                                       UUID organizationId) {
        Map<String, UserBatchRosterResponseDto> map = new HashMap<>();
        try {
            List<UserBatchRosterResponseDto> batchList = client.fetchProfilesByEmails(emails, organizationId);
            for (UserBatchRosterResponseDto user : batchList) {
                if (user != null && user.email() != null) {
                    map.put(user.email().toLowerCase(Locale.ROOT), user);
                }
            }
        } catch (Exception ex) {
            LOGGER.debug("Error during batch user lookup: {}", ex.getMessage());
        }
        return map;
    }

    private void enrichFromBatch(CohortParticipantDto dto, UserBatchRosterResponseDto user) {
        if (dto.getUserId() == null && user.userId() != null) {
            dto.setUserId(user.userId());
        }
        if (user.firstName() != null) {
            dto.setFirstName(user.firstName());
        }
        if (user.lastName() != null) {
            dto.setLastName(user.lastName());
        }
        applyFullName(dto, user.fullName());
        if (user.lastConnectionDatetime() != null) {
            dto.setLastConnectionDatetime(user.lastConnectionDatetime().atOffset(ZoneOffset.UTC));
        }
    }

    private void applyFullName(CohortParticipantDto dto, String fullName) {
        if (fullName != null && !fullName.isBlank()) {
            dto.setFullName(fullName);
            return;
        }
        String first = dto.getFirstName() != null ? dto.getFirstName() : "";
        String last = dto.getLastName() != null ? dto.getLastName() : "";
        String full = (first + " " + last).trim();
        dto.setFullName(full.isEmpty() ? null : full);
    }

    /**
     * Enriches a single participant DTO with external profile data by userId.
     *
     * @param dto participant DTO
     * @param userId user identifier
     * @param client external profile client
     */
    public void enrichWithUserProfile(CohortParticipantDto dto, UUID userId, UsersProfileClient client) {
        enrichWithUserProfile(dto, userId, client, OrganizationScope.current());
    }

    /** Enriches a participant in the course resource's organization.
     * @param dto participant DTO
     * @param userId user identifier
     * @param client external profile client
     * @param organizationId organization that owns the course resource
     */
    public void enrichWithUserProfile(CohortParticipantDto dto, UUID userId, UsersProfileClient client,
                                      UUID organizationId) {
        if (client == null || userId == null) {
            return;
        }
        try {
            Object profileObj = client.fetchProfile(userId.toString(), organizationId);
            if (profileObj instanceof Map<?, ?> map) {
                mapAdapter.enrichFromMap(dto, map);
            }
        } catch (Exception ex) {
            LOGGER.debug("Could not fetch external profile for userId {}: {}", userId, ex.getMessage());
        }
    }
}
