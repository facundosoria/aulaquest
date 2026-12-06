package ar.edu.utn.frc.tup.p4.services.restrictions;

import ar.edu.utn.frc.tup.p4.dtos.ActivityRestrictionsDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortRestrictionsDto;
import ar.edu.utn.frc.tup.p4.dtos.EffectiveSectionRestrictionsDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionRestrictionConfigurationDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionRestrictionsDto;
import ar.edu.utn.frc.tup.p4.entities.ContentRestrictionSet;
import ar.edu.utn.frc.tup.p4.mappers.SectionRestrictionMapper;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * Builds the responses of the section and activity restriction endpoints so
 * the controller never handles entities. Each call keeps the transaction of
 * {@link SectionRestrictionService}.
 */
@Service
public class SectionRestrictionResponseService {

    /** Restriction business operations. */
    private final SectionRestrictionService restrictionService;

    /** Maps restriction sets and requests. */
    private final SectionRestrictionMapper restrictionMapper;

    /**
     * @param service restriction business operations
     * @param mapper restriction mapper
     */
    public SectionRestrictionResponseService(SectionRestrictionService service,
                                             SectionRestrictionMapper mapper) {
        this.restrictionService = service;
        this.restrictionMapper = mapper;
    }

    /**
     * @param courseSectionId section identifier
     * @return the restrictions of the section
     */
    public SectionRestrictionConfigurationDto get(UUID courseSectionId) {
        return restrictionMapper.mapToDto(restrictionService.get(courseSectionId));
    }

    /**
     * @param courseActivityId activity identifier
     * @return the restrictions of the activity
     */
    public SectionRestrictionConfigurationDto getForActivity(UUID courseActivityId) {
        return restrictionMapper.mapToDto(restrictionService.getForActivity(courseActivityId));
    }

    /**
     * @param courseSectionId section identifier
     * @param request new restrictions
     * @return the stored restrictions
     */
    public SectionRestrictionConfigurationDto replace(UUID courseSectionId,
                                                      SectionRestrictionConfigurationDto request) {
        return restrictionMapper.mapToDto(
                restrictionService.replace(courseSectionId, restrictionMapper.mapToCommand(request)));
    }

    /**
     * @param courseActivityId activity identifier
     * @param request new restrictions
     * @return the stored restrictions
     */
    public SectionRestrictionConfigurationDto replaceForActivity(UUID courseActivityId,
                                                                 SectionRestrictionConfigurationDto request) {
        return restrictionMapper.mapToDto(
                restrictionService.replaceForActivity(courseActivityId, restrictionMapper.mapToCommand(request)));
    }

    /**
     * @param courseSectionId section identifier
     * @return every level of restrictions that applies to the section
     */
    public EffectiveSectionRestrictionsDto getEffective(UUID courseSectionId) {
        List<SectionRestrictionsDto> levels = restrictionService.getEffective(courseSectionId).stream()
                .map(this::sectionRestrictions)
                .toList();
        return new EffectiveSectionRestrictionsDto()
                .courseSectionId(courseSectionId)
                .levels(levels);
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @return the restrictions of every section and activity of the cohort
     */
    public CohortRestrictionsDto getAllForCohort(UUID courseCohortId) {
        List<ContentRestrictionSet> sets = restrictionService.getAllForCohort(courseCohortId);
        List<SectionRestrictionsDto> sections = sets.stream()
                .filter(set -> set.getCourseSection() != null)
                .map(this::sectionRestrictions)
                .toList();
        List<ActivityRestrictionsDto> activities = sets.stream()
                .filter(set -> set.getCourseActivity() != null)
                .map(set -> new ActivityRestrictionsDto()
                        .courseActivityId(set.getCourseActivity().getId())
                        .restriction(restrictionMapper.mapToDto(set)))
                .toList();
        return new CohortRestrictionsDto()
                .courseCohortId(courseCohortId)
                .sections(sections)
                .activities(activities);
    }

    private SectionRestrictionsDto sectionRestrictions(ContentRestrictionSet set) {
        return new SectionRestrictionsDto()
                .courseSectionId(set.getCourseSection().getId())
                .restriction(restrictionMapper.mapToDto(set));
    }
}
