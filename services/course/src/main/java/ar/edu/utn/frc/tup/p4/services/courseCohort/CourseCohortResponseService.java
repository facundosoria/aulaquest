package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.CloneCourseCohortResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CreateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.RosterMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateCourseCohortRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.mappers.CourseCohortMapper;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Builds the responses of the Course Cohort lifecycle endpoints so the
 * controller never handles entities. Each call keeps the transaction of the
 * service it delegates to.
 */
@Service
public class CourseCohortResponseService {

    /** Next step the client follows when AI waits for its calibration. */
    public static final String CALIBRATE_STEP = "calibrate";

    /** Cohort business operations. */
    private final CourseCohortService cohortService;

    /** Cohort configuration changes. */
    private final CourseCohortConfigurationService configurationService;

    /** Cohort archiving. */
    private final CourseCohortArchiveService archiveService;

    /** Maps cohorts and memberships into their responses. */
    private final CourseCohortMapper cohortMapper;

    /**
     * @param service cohort business operations
     * @param configuration cohort configuration changes
     * @param archive cohort archiving
     * @param mapper cohort response mapper
     */
    public CourseCohortResponseService(CourseCohortService service,
                                       CourseCohortConfigurationService configuration,
                                       CourseCohortArchiveService archive,
                                       CourseCohortMapper mapper) {
        this.cohortService = service;
        this.configurationService = configuration;
        this.archiveService = archive;
        this.cohortMapper = mapper;
    }

    /** @return whether the current caller may read any cohort in the organization */
    public boolean canReadAnyCohort() {
        return cohortService.canReadAnyCohort();
    }

    /** @return whether the current caller may manage rosters and groups across cohorts */
    public boolean canManageAnyCohort() {
        return cohortService.canManageAnyCohort();
    }

    /**
     * Updates the configuration; asking for AI that still needs its
     * calibration answers with {@link #CALIBRATE_STEP} as next step.
     * @param courseCohortId Course Cohort identifier
     * @param request configuration changes
     * @return the updated cohort
     */
    public CourseCohortResponseDto update(UUID courseCohortId, UpdateCourseCohortRequestDto request) {
        CourseCohort cohort = configurationService.update(courseCohortId, request);
        CourseCohortResponseDto response = cohortMapper.mapToDto(cohort);
        if (Boolean.TRUE.equals(request.getAiEnabled())
                && !cohort.isAiEnabled() && cohort.getAiRequestedAt() != null) {
            response.nextStep(CALIBRATE_STEP);
        }
        return response;
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @return the cohort
     */
    public CourseCohortResponseDto getById(UUID courseCohortId) {
        return cohortMapper.mapToDto(cohortService.getCohortEntity(courseCohortId));
    }

    /**
     * @param request creation request
     * @return the created cohort
     */
    public CourseCohortResponseDto create(CreateCourseCohortRequestDto request) {
        return cohortMapper.mapToDto(cohortService.create(request));
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param aiEnabled whether to enable AI, or null to keep it
     * @return the activated cohort
     */
    public CourseCohortResponseDto activate(UUID courseCohortId, Boolean aiEnabled) {
        return cohortMapper.mapToDto(cohortService.activateCohort(courseCohortId, aiEnabled));
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @return the archived cohort
     */
    public CourseCohortResponseDto archive(UUID courseCohortId) {
        return cohortMapper.mapToDto(archiveService.archive(courseCohortId));
    }

    /**
     * @param courseCohortId Course Cohort identifier
     */
    public void deactivate(UUID courseCohortId) {
        cohortService.deactivate(courseCohortId);
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param request what to copy into the new cohort
     * @return the new cohort
     */
    public CloneCourseCohortResponseDto cloneCohort(UUID courseCohortId, CloneCourseCohortRequestDto request) {
        CourseCohortCloningService.CloneResult result =
                cohortService.cloneCohortWithMappings(courseCohortId, request);
        CloneCourseCohortResponseDto response = new CloneCourseCohortResponseDto();
        response.setCohort(cohortMapper.mapToDto(result.cohort()));
        response.setSectionIdMap(stringMap(result.sectionIdMap()));
        response.setMaterialIdMap(stringMap(result.materialIdMap()));
        return response;
    }

    private Map<String, String> stringMap(Map<UUID, UUID> mappings) {
        Map<String, String> result = new LinkedHashMap<>();
        mappings.forEach((originId, cloneId) -> result.put(originId.toString(), cloneId.toString()));
        return result;
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @return the cohort with a new random invitation code
     */
    public CourseCohortResponseDto regenerateInvitationCode(UUID courseCohortId) {
        return cohortMapper.mapToDto(cohortService.regenerateInvitationCode(courseCohortId));
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param code invitation code chosen by the caller
     * @return the cohort with that invitation code
     */
    public CourseCohortResponseDto customizeInvitationCode(UUID courseCohortId, String code) {
        return cohortMapper.mapToDto(cohortService.customizeInvitationCode(courseCohortId, code));
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param userId user to resolve; null for the current user
     * @return what that user can do in the cohort
     */
    public CohortMembershipResponseDto membership(UUID courseCohortId, UUID userId) {
        CohortMembership membership = userId == null
                ? cohortService.getMembership(courseCohortId)
                : cohortService.getMembershipForUser(courseCohortId, userId);
        return cohortMapper.mapToMembershipDto(membership);
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @return whether the current user can read the cohort
     */
    public boolean canRead(UUID courseCohortId) {
        return cohortService.getMembership(courseCohortId).isCanRead();
    }

    /**
     * @param invitationCode invitation code of the cohort
     * @param email email that must be in its roster
     * @return the cohort the roster entry belongs to
     */
    public RosterMembershipResponseDto rosterMembership(String invitationCode, String email) {
        CourseCohortService.RosterCohort cohort = cohortService.resolveRosterCohort(invitationCode, email);
        return new RosterMembershipResponseDto()
                .courseCohortId(cohort.courseCohortId())
                .organizationId(cohort.organizationId())
                .email(email.trim())
                .member(true);
    }
}
