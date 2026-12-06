package ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.activity.TeacherGitActivityChange;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitActivityQueryDao;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialActivityEntity;
import ar.edu.utn.frc.tup.p4.workspace.authoringgit.credential.infrastructure.TeacherGitCredentialActivityJpaRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Read-only history of the caller's credentials and groups inside the current
 * organization. Foreign ids simply select nothing; they never disclose that the
 * row exists elsewhere.
 */
@Service
public class TeacherGitActivityQueryService {

    /** Maximum page size of the profile collections. */
    private static final int MAX_PAGE_SIZE = 100;

    /** Serializer of the stored change snapshots. */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /** Type of a stored change array. */
    private static final TypeReference<List<TeacherGitActivityChange>> CHANGES =
            new TypeReference<>() { };

    /** Activity rows. */
    private final TeacherGitCredentialActivityJpaRepository activities;

    /** Database-side paged history search. */
    private final TeacherGitActivityQueryDao queries;

    /** Trusted person organization. */
    private final OrganizationAccess organizationAccess;

    /**
     * Creates the query service.
     * @param activityRepository activity rows
     * @param queryDao database-side paged search
     * @param organizationGuard trusted organization guard
     */
    public TeacherGitActivityQueryService(TeacherGitCredentialActivityJpaRepository activityRepository,
            TeacherGitActivityQueryDao queryDao, OrganizationAccess organizationGuard) {
        this.activities = activityRepository;
        this.queries = queryDao;
        this.organizationAccess = organizationGuard;
    }

    /**
     * Pages the history of the caller.
     * @param callerId the authenticated professor
     * @param filter validated filters
     * @return the page of events
     */
    @Transactional(readOnly = true)
    public TeacherGitPage<TeacherGitActivityView> list(String callerId, TeacherGitActivityFilter filter) {
        int page = filter.page() < 0 ? rejectPage() : filter.page();
        int pageSize = filter.pageSize() < 1 || filter.pageSize() > MAX_PAGE_SIZE
                ? rejectPageSize() : filter.pageSize();
        UUID organizationId = organizationAccess.currentPersonOrganization();
        TeacherGitActivityQueryDao.TeacherGitActivityPage found = queries.page(organizationId, callerId,
                new TeacherGitActivityFilter(filter.authorizationId(), filter.groupId(), filter.action(),
                        filter.outcome(), filter.fromTime(), filter.toTime(), page, pageSize));
        return new TeacherGitPage<>(ordered(activities.findAllById(found.ids()), found.ids()).stream()
                .map(TeacherGitActivityQueryService::toView).toList(), found.total(), page, pageSize);
    }

    private static List<TeacherGitCredentialActivityEntity> ordered(
            List<TeacherGitCredentialActivityEntity> found, List<UUID> ids) {
        Map<UUID, TeacherGitCredentialActivityEntity> byId = new HashMap<>();
        for (TeacherGitCredentialActivityEntity event : found) {
            byId.put(event.getEventId(), event);
        }
        List<TeacherGitCredentialActivityEntity> result = new ArrayList<>(ids.size());
        for (UUID id : ids) {
            TeacherGitCredentialActivityEntity event = byId.get(id);
            if (event != null) {
                result.add(event);
            }
        }
        return result;
    }

    private static TeacherGitActivityView toView(TeacherGitCredentialActivityEntity entity) {
        return new TeacherGitActivityView(entity.getEventId(), entity.getOccurredAt(),
                entity.getAuthorizationId(), entity.getDeviceLabel(), entity.getChallengeId(), entity.getGroupId(),
                entity.getGroupName(), entity.getAction(), entity.getOutcome(), entity.getReasonCode(),
                MAPPER.readValue(entity.getChanges(), CHANGES));
    }

    private static int rejectPage() {
        throw new TeacherGitProfileValidationException("page", "page must not be negative");
    }

    private static int rejectPageSize() {
        throw new TeacherGitProfileValidationException("page_size", "page_size must be between 1 and 100");
    }
}
