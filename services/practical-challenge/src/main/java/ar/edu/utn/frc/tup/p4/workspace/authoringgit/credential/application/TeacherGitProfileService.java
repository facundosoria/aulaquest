package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.services.ChallengeAccessPolicy;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.TeacherGitAccessMode;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityAction;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityChange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityOutcome;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitAuthorizationJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitBootstrapJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialActivityRecorder;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialGroupEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialGroupJpaRepository;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitProfileQueryDao;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Personal, organization-scoped management of teacher Git credentials:
 * listing, summary, detail, metadata edits, access reduction, individual and
 * bulk revocation. Every database query is scoped by the persisted owner and
 * the authoritative challenge organization; a foreign id is the same generic
 * 404 as an absent one.
 */
@Service
// Supresión puntual: contrato de dominio, sin cambiar la conducta.
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize", "PMD.GodClass", "PMD.UnnecessaryFullyQualifiedName"})
public class TeacherGitProfileService {

    /** Field path of the access mode. */
    private static final String FIELD_ACCESS_MODE = "access_mode";

    /** Maximum accepted length of a device label. */
    private static final int MAX_DEVICE_LABEL_LENGTH = 255;

    /** Maximum accepted length of a search literal. */
    private static final int MAX_SEARCH_LENGTH = 100;

    /** Maximum explicit ids of a selected revocation. */
    private static final int MAX_SELECTED_IDS = 100;

    /** Allowed page sizes. */
    private static final int MAX_PAGE_SIZE = 100;

    /** Credentials and their group/status read model. */
    private final TeacherGitAuthorizationJpaRepository authorizations;

    /** Pending bootstraps, cancelled by bulk revocation. */
    private final TeacherGitBootstrapJpaRepository bootstraps;

    /** Private groups. */
    private final TeacherGitCredentialGroupJpaRepository groups;

    /** Challenges, source of the organization and of the current access. */
    private final PracticalChallengeJpaRepository challenges;

    /** Engine data, source of the current challenge title. */
    private final EngineStubDataResolver engineData;

    /** Immutable history. */
    private final TeacherGitCredentialActivityRecorder activity;

    /** Bounded serializable mutations. */
    private final TeacherGitSerializableTransactions transactions;

    /** Trusted person organization. */
    private final OrganizationAccess organizationAccess;

    /** Current challenge access rule, navigation advice and title visibility. */
    private final ChallengeAccessPolicy accessPolicy;

    /** Database-side paged credential search. */
    private final TeacherGitProfileQueryDao profileQueries;

    /** Time source. */
    private final Clock clock;

    /**
     * Creates the profile service.
     * @param dependencies persistence collaborators
     * @param activityRecorder history
     * @param serializableTransactions serializable mutations
     * @param organizationGuard trusted organization guard
     * @param challengeAccessPolicy current challenge access
     * @param engineDataSource Engine title source
     * @param timeSource time source
     */
    public TeacherGitProfileService(TeacherGitProfileDependencies dependencies,
            TeacherGitCredentialActivityRecorder activityRecorder,
            TeacherGitSerializableTransactions serializableTransactions, OrganizationAccess organizationGuard,
            ChallengeAccessPolicy challengeAccessPolicy, EngineStubDataResolver engineDataSource, Clock timeSource) {
        this.authorizations = dependencies.authorizations();
        this.bootstraps = dependencies.bootstraps();
        this.groups = dependencies.groups();
        this.challenges = dependencies.challenges();
        this.profileQueries = dependencies.profileQueries();
        this.engineData = engineDataSource;
        this.activity = activityRecorder;
        this.transactions = serializableTransactions;
        this.organizationAccess = organizationGuard;
        this.accessPolicy = challengeAccessPolicy;
        this.clock = timeSource;
    }

    /**
     * Pages the credentials of the caller in the current organization.
     * @param callerId the authenticated professor
     * @param filter the validated filters
     * @return the page with its exact total
     */
    @Transactional(readOnly = true)
    public TeacherGitPage<TeacherGitCredentialView> list(String callerId, TeacherGitCredentialFilter filter) {
        int page = requirePage(filter.page());
        int pageSize = requirePageSize(filter.pageSize());
        String status = requireStatus(filter.status());
        String accessMode = requireAccessMode(filter.accessMode());
        String sortKey = requireSort(filter.sort());
        String pattern = requireSearch(filter.q());
        UUID organizationId = organizationAccess.currentPersonOrganization();
        List<String> visibleChallenges = visibleChallengeIds(callerId, organizationId);
        Instant now = clock.instant();
        TeacherGitProfileQueryDao.TeacherGitProfilePage found = profileQueries.page(organizationId, callerId,
                new TeacherGitCredentialFilter(filter.q(), status, accessMode, filter.challengeId(), filter.groupId(),
                        filter.ungrouped(), sortKey, page, pageSize), pattern, visibleChallenges, now);
        List<TeacherGitAuthorizationEntity> ordered = ordered(authorizations.findAllById(found.ids()), found.ids());
        return new TeacherGitPage<>(toViews(ordered, callerId, now), found.total(), page, pageSize);
    }

    /**
     * Computes the unfiltered summary of the caller.
     * @param callerId the authenticated professor
     * @return the summary counts
     */
    @Transactional(readOnly = true)
    public TeacherGitProfileSummary summary(String callerId) {
        UUID organizationId = organizationAccess.currentPersonOrganization();
        Instant now = clock.instant();
        long total = authorizations.countOwned(organizationId, callerId);
        long revoked = authorizations.countRevoked(organizationId, callerId);
        long expired = authorizations.countExpired(organizationId, callerId, now);
        long active = total - revoked - expired;
        long groupCount = groups.countByOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(organizationId, callerId);
        long pending = bootstraps.countPendingOwned(callerId, organizationId, now);
        return new TeacherGitProfileSummary(total, active, expired, revoked, groupCount, pending);
    }

    /**
     * Returns one credential of the caller.
     * @param callerId the authenticated professor
     * @param authorizationId the credential id
     * @return the credential metadata
     */
    @Transactional(readOnly = true)
    public TeacherGitCredentialView get(String callerId, UUID authorizationId) {
        UUID organizationId = organizationAccess.currentPersonOrganization();
        TeacherGitAuthorizationEntity authorization = requireOwned(authorizationId, callerId, organizationId);
        return toViews(List.of(authorization), callerId, clock.instant()).get(0);
    }

    /**
     * Changes the device label and/or the group of a credential. Expiration is
     * immutable and any unknown member is an atomic 400.
     * @param callerId the authenticated professor
     * @param authorizationId the credential id
     * @param deviceLabel new label, or {@code null} when omitted
     * @param labelPresent whether the label was present
     * @param groupId new group, or {@code null} to ungroup
     * @param groupPresent whether the group was present
     * @param unknownMembers members outside the editable metadata
     * @return the updated credential
     */
    public TeacherGitCredentialView updateMetadata(String callerId, UUID authorizationId, String deviceLabel,
            boolean labelPresent, UUID groupId, boolean groupPresent, Map<String, Object> unknownMembers) {
        if (!unknownMembers.isEmpty()) {
            throw new TeacherGitProfileValidationException(unknownMembers.keySet().iterator().next(),
                    "this member cannot be changed");
        }
        if (!labelPresent && !groupPresent) {
            throw new TeacherGitProfileValidationException(null, "no editable member was provided");
        }
        String cleanLabel = labelPresent ? requireDeviceLabel(deviceLabel) : null;
        UUID organizationId = organizationAccess.currentPersonOrganization();
        return transactions.execute(() -> {
            TeacherGitAuthorizationEntity authorization = requireOwned(authorizationId, callerId, organizationId);
            Instant now = clock.instant();
            List<TeacherGitActivityChange> changes = new ArrayList<>();
            if (labelPresent && !cleanLabel.equals(authorization.getDeviceLabel())) {
                changes.add(new TeacherGitActivityChange("device_label", authorization.getDeviceLabel(), cleanLabel));
                authorization.changeDeviceLabel(cleanLabel);
                activity.recordCredential(authorization, TeacherGitActivityAction.RENAMED,
                        TeacherGitActivityOutcome.SUCCEEDED, null, changes, now);
            }
            if (groupPresent) {
                UUID previousGroup = authorization.getGroupId();
                if (!java.util.Objects.equals(previousGroup, groupId)) {
                    UUID liveGroup = requireLiveGroup(groupId, organizationId, callerId);
                    String previousName = groupName(previousGroup);
                    authorization.changeGroup(liveGroup);
                    activity.recordCredential(authorization, TeacherGitActivityAction.GROUP_CHANGED,
                            TeacherGitActivityOutcome.SUCCEEDED, null,
                            List.of(new TeacherGitActivityChange("group", previousName, groupName(liveGroup))), now);
                }
            }
            authorizations.save(authorization);
            return toViews(List.of(authorization), callerId, now).get(0);
        });
    }

    /**
     * Reduces the access of an active credential to read-only. Increasing or
     * repeating on an already read-only credential is refused or ignored as the
     * contract requires.
     * @param callerId the authenticated professor
     * @param authorizationId the credential id
     * @param requestedMode the requested mode
     * @return the updated credential
     */
    public TeacherGitCredentialView reduceAccess(String callerId, UUID authorizationId, String requestedMode) {
        if (requestedMode == null || requestedMode.isBlank()) {
            throw new TeacherGitProfileValidationException(FIELD_ACCESS_MODE, "access_mode is required");
        }
        TeacherGitAccessMode requested;
        try {
            requested = TeacherGitAccessMode.valueOf(requestedMode.trim());
        } catch (IllegalArgumentException unknown) {
            throw new TeacherGitProfileValidationException(FIELD_ACCESS_MODE, "unknown access mode", unknown);
        }
        if (requested == TeacherGitAccessMode.READ_WRITE) {
            throw new TeacherGitAccessUpgradeForbiddenException();
        }
        UUID organizationId = organizationAccess.currentPersonOrganization();
        return transactions.execute(() -> {
            TeacherGitAuthorizationEntity authorization = requireOwned(authorizationId, callerId, organizationId);
            Instant now = clock.instant();
            if (TeacherGitCredentialStatus.of(authorization, now) != TeacherGitCredentialStatus.ACTIVE) {
                throw new TeacherGitCredentialInactiveException();
            }
            if (authorization.getAccessMode() == TeacherGitAccessMode.READ_ONLY) {
                return toViews(List.of(authorization), callerId, now).get(0);
            }
            authorization.reduceToReadOnly();
            authorizations.save(authorization);
            activity.recordCredential(authorization, TeacherGitActivityAction.ACCESS_REDUCED,
                    TeacherGitActivityOutcome.SUCCEEDED, null,
                    List.of(new TeacherGitActivityChange("access_mode",
                            TeacherGitAccessMode.READ_WRITE.name(), TeacherGitAccessMode.READ_ONLY.name())), now);
            return toViews(List.of(authorization), callerId, now).get(0);
        });
    }

    /**
     * Revokes one credential of the caller and cancels its pending bootstraps.
     * @param callerId the authenticated professor
     * @param authorizationId the credential id
     */
    public void revoke(String callerId, UUID authorizationId) {
        UUID organizationId = organizationAccess.currentPersonOrganization();
        transactions.execute(() -> {
            TeacherGitAuthorizationEntity authorization = requireOwned(authorizationId, callerId, organizationId);
            Instant now = clock.instant();
            if (authorization.getRevokedAt() == null) {
                authorization.revoke(now);
                authorizations.save(authorization);
                activity.recordCredential(authorization, TeacherGitActivityAction.REVOKED,
                        TeacherGitActivityOutcome.SUCCEEDED, null, List.of(), now);
            }
            bootstraps.cancelPending(callerId, authorization.getChallengeId(), authorization.getGroupId(), now);
            return null;
        });
    }

    /**
     * Applies a bulk revocation selector atomically.
     * @param callerId the authenticated professor
     * @param scope one of {@code SELECTED}, {@code GROUP}, {@code ALL}
     * @param selectedIds explicit ids of {@code SELECTED}
     * @param groupId live group of {@code GROUP}
     * @return the actual counts
     */
    public TeacherGitRevocationResult revokeBulk(String callerId, String scope, List<UUID> selectedIds, UUID groupId) {
        UUID organizationId = organizationAccess.currentPersonOrganization();
        return transactions.execute(() -> switch (requireScope(scope)) {
            case "SELECTED" -> revokeSelected(callerId, organizationId, selectedIds);
            case "GROUP" -> revokeGroup(callerId, organizationId, groupId);
            default -> revokeAll(callerId, organizationId);
        });
    }

    private TeacherGitRevocationResult revokeSelected(String callerId, UUID organizationId, List<UUID> selectedIds) {
        if (selectedIds == null || selectedIds.isEmpty() || selectedIds.size() > MAX_SELECTED_IDS
                || selectedIds.stream().anyMatch(Objects::isNull)) {
            throw new TeacherGitProfileValidationException("authorization_ids",
                    "authorization_ids must have 1 to 100 distinct ids");
        }
        List<UUID> distinct = List.copyOf(new LinkedHashSet<>(selectedIds));
        if (distinct.size() != selectedIds.size()) {
            throw new TeacherGitProfileValidationException("authorization_ids", "authorization_ids must be distinct");
        }
        if (authorizations.countOwnedSelection(organizationId, callerId, distinct) != distinct.size()) {
            throw new TeacherGitAuthorizationNotFoundException();
        }
        Instant now = clock.instant();
        List<UUID> revocable = authorizations.findRevocableSelection(distinct, organizationId, callerId);
        revokeAll(revocable, now);
        return new TeacherGitRevocationResult(revocable.size(), 0);
    }

    private TeacherGitRevocationResult revokeGroup(String callerId, UUID organizationId, UUID groupId) {
        if (groupId == null) {
            throw new TeacherGitProfileValidationException("group_id", "group_id is required");
        }
        groups.findByIdAndOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(groupId, organizationId, callerId)
                .orElseThrow(TeacherGitCredentialGroupNotFoundException::new);
        Instant now = clock.instant();
        List<UUID> revocable = authorizations.findRevocableGroupIds(groupId, organizationId, callerId);
        revokeAll(revocable, now);
        int cancelled = bootstraps.cancelPendingOfGroup(callerId, groupId, now);
        return new TeacherGitRevocationResult(revocable.size(), cancelled);
    }

    private TeacherGitRevocationResult revokeAll(String callerId, UUID organizationId) {
        Instant now = clock.instant();
        List<UUID> revocable = authorizations.findRevocableOwnedIds(organizationId, callerId);
        revokeAll(revocable, now);
        int cancelled = bootstraps.cancelPendingOwned(callerId, organizationId, now);
        return new TeacherGitRevocationResult(revocable.size(), cancelled);
    }

    private void revokeAll(List<UUID> ids, Instant now) {
        if (ids.isEmpty()) {
            return;
        }
        List<TeacherGitAuthorizationEntity> found = authorizations.findAllById(ids);
        for (TeacherGitAuthorizationEntity authorization : found) {
            if (authorization.getRevokedAt() == null) {
                authorization.revoke(now);
                activity.recordCredential(authorization, TeacherGitActivityAction.REVOKED,
                        TeacherGitActivityOutcome.SUCCEEDED, null, List.of(), now);
            }
        }
        authorizations.saveAll(found);
    }

    private TeacherGitAuthorizationEntity requireOwned(UUID authorizationId, String callerId, UUID organizationId) {
        return authorizations.findOwnedInOrganization(authorizationId, organizationId, callerId)
                .orElseThrow(TeacherGitAuthorizationNotFoundException::new);
    }

    private List<String> visibleChallengeIds(String callerId, UUID organizationId) {
        List<String> ids = authorizations.findOwnedChallengeIds(organizationId, callerId);
        if (ids.isEmpty()) {
            return List.of("__none__");
        }
        Set<String> visible = new LinkedHashSet<>();
        for (PracticalChallengeEntity challenge : challenges.findAllById(ids)) {
            if (accessPolicy.canView(challenge, callerId)) {
                visible.add(challenge.getId());
            }
        }
        return visible.isEmpty() ? List.of("__none__") : List.copyOf(visible);
    }

    private List<TeacherGitCredentialView> toViews(List<TeacherGitAuthorizationEntity> page, String callerId,
            Instant now) {
        if (page.isEmpty()) {
            return List.of();
        }
        Set<String> challengeIds = new LinkedHashSet<>();
        Set<UUID> groupIds = new LinkedHashSet<>();
        for (TeacherGitAuthorizationEntity authorization : page) {
            challengeIds.add(authorization.getChallengeId());
            if (authorization.getGroupId() != null) {
                groupIds.add(authorization.getGroupId());
            }
        }
        Map<String, PracticalChallengeEntity> challengeById = new HashMap<>();
        Set<String> motorChallengeIds = new LinkedHashSet<>();
        for (PracticalChallengeEntity challenge : challenges.findAllById(challengeIds)) {
            challengeById.put(challenge.getId(), challenge);
            motorChallengeIds.add(challenge.motorChallengeId());
        }
        Map<String, StubEngineChallengeEntity> engineById = engineData.resolveBatch(motorChallengeIds);
        Map<UUID, TeacherGitCredentialGroupEntity> groupById = new HashMap<>();
        for (TeacherGitCredentialGroupEntity group : groups.findAllById(groupIds)) {
            groupById.put(group.getId(), group);
        }
        return page.stream().map(authorization -> {
            PracticalChallengeEntity challenge = challengeById.get(authorization.getChallengeId());
            TeacherGitCredentialGroupEntity group = authorization.getGroupId() == null ? null
                    : groupById.get(authorization.getGroupId());
            boolean accessible = challenge != null && accessPolicy.canView(challenge, callerId);
            return new TeacherGitCredentialView(authorization.getId(), authorization.getDeviceLabel(),
                    authorization.getTokenPrefix(), authorization.getChallengeId(),
                    accessible ? title(engineById, challenge) : null, accessible, authorization.getGroupId(),
                    group == null ? null : group.getName(), group != null && group.getDeletedAt() != null,
                    authorization.getAccessMode(), TeacherGitCredentialStatus.of(authorization, now),
                    authorization.getCreatedAt(), authorization.getLastUsedAt(), authorization.getExpiresAt(),
                    authorization.getRevokedAt(), authorization.isHistoryComplete());
        }).toList();
    }

    private static String title(Map<String, StubEngineChallengeEntity> engineById,
            PracticalChallengeEntity challenge) {
        StubEngineChallengeEntity engine = engineById.get(challenge.motorChallengeId());
        return engine == null ? null : engine.getTitle();
    }

    private String groupName(UUID groupId) {
        return groupId == null ? null : groups.findById(groupId).map(TeacherGitCredentialGroupEntity::getName)
                .orElse(null);
    }

    private UUID requireLiveGroup(UUID groupId, UUID organizationId, String callerId) {
        if (groupId == null) {
            return null;
        }
        groups.findByIdAndOrganizationIdAndOwnerUserIdAndDeletedAtIsNull(groupId, organizationId, callerId)
                .orElseThrow(TeacherGitCredentialGroupNotFoundException::new);
        return groupId;
    }

    private static List<TeacherGitAuthorizationEntity> ordered(List<TeacherGitAuthorizationEntity> found,
            List<UUID> ids) {
        Map<UUID, TeacherGitAuthorizationEntity> byId = new HashMap<>();
        for (TeacherGitAuthorizationEntity authorization : found) {
            byId.put(authorization.getId(), authorization);
        }
        List<TeacherGitAuthorizationEntity> result = new ArrayList<>(ids.size());
        for (UUID id : ids) {
            TeacherGitAuthorizationEntity authorization = byId.get(id);
            if (authorization != null) {
                result.add(authorization);
            }
        }
        return result;
    }

    private static String requireStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String clean = status.trim();
        try {
            TeacherGitCredentialStatus.valueOf(clean);
            return clean;
        } catch (IllegalArgumentException unknown) {
            throw new TeacherGitProfileValidationException("status", "unknown status", unknown);
        }
    }

    private static String requireAccessMode(String accessMode) {
        if (accessMode == null || accessMode.isBlank()) {
            return null;
        }
        String clean = accessMode.trim();
        try {
            TeacherGitAccessMode.valueOf(clean);
            return clean;
        } catch (IllegalArgumentException unknown) {
            throw new TeacherGitProfileValidationException(FIELD_ACCESS_MODE, "unknown access mode", unknown);
        }
    }

    private static String requireSort(String sort) {
        if (sort == null || sort.isBlank()) {
            return "created_at_desc";
        }
        String clean = sort.trim();
        if (!Set.of("created_at_desc", "created_at_asc", "last_used_at_desc", "expires_at_asc",
                "device_label_asc").contains(clean)) {
            throw new TeacherGitProfileValidationException("sort", "unknown sort");
        }
        return clean;
    }

    private static String requireSearch(String q) {
        if (q == null || q.isBlank()) {
            return null;
        }
        String clean = q.trim();
        if (clean.codePointCount(0, clean.length()) > MAX_SEARCH_LENGTH) {
            throw new TeacherGitProfileValidationException("q", "q must have at most 100 characters");
        }
        return "%" + TeacherGitCredentialGroupService.escapeLike(clean.toLowerCase(java.util.Locale.ROOT)) + "%";
    }

    private static String requireScope(String scope) {
        if (scope == null || scope.isBlank()) {
            throw new TeacherGitProfileValidationException("scope", "scope is required");
        }
        String clean = scope.trim();
        if (!Set.of("SELECTED", "GROUP", "ALL").contains(clean)) {
            throw new TeacherGitProfileValidationException("scope", "unknown scope");
        }
        return clean;
    }

    private static String requireDeviceLabel(String deviceLabel) {
        if (deviceLabel == null || deviceLabel.isBlank()) {
            throw new TeacherGitProfileValidationException("device_label", "device_label is required");
        }
        String clean = deviceLabel.trim();
        if (clean.codePointCount(0, clean.length()) > MAX_DEVICE_LABEL_LENGTH
                || clean.codePoints().anyMatch(Character::isISOControl)) {
            throw new TeacherGitProfileValidationException("device_label", "invalid device_label");
        }
        return clean;
    }

    private static int requirePage(int page) {
        if (page < 0) {
            throw new TeacherGitProfileValidationException("page", "page must not be negative");
        }
        return page;
    }

    private static int requirePageSize(int pageSize) {
        if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
            throw new TeacherGitProfileValidationException("page_size", "page_size must be between 1 and 100");
        }
        return pageSize;
    }
}
