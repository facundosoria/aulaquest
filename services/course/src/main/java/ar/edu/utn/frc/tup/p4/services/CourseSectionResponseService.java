package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.CreateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionAccessStateDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsRequestDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionSettingsResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.UpdateSectionRequestDto;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import ar.edu.utn.frc.tup.p4.mappers.CourseSectionMapper;
import ar.edu.utn.frc.tup.p4.mappers.SectionSettingsMapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Builds the responses of the Course Section endpoints (activity counts,
 * access states and completion included) so the controller never handles
 * entities. Each call keeps the transactions of the services it uses.
 */
@Service
public class CourseSectionResponseService {

    /** Section business operations. */
    private final CourseSectionService courseSectionService;

    /** Maps sections into their responses. */
    private final CourseSectionMapper courseSectionMapper;

    /** Student-side section completion. */
    private final StudentSectionCompletionService sectionCompletionService;

    /** Prerequisite and blocking metadata of the student listing. */
    private final StudentSectionAccessMetadataService accessMetadataService;

    /**
     * @param service section business operations
     * @param mapper section response mapper
     * @param completionService student-side section completion
     * @param metadataService student listing access metadata
     */
    public CourseSectionResponseService(CourseSectionService service,
                                        CourseSectionMapper mapper,
                                        StudentSectionCompletionService completionService,
                                        StudentSectionAccessMetadataService metadataService) {
        this.courseSectionService = service;
        this.courseSectionMapper = mapper;
        this.sectionCompletionService = completionService;
        this.accessMetadataService = metadataService;
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param request creation request
     * @return the created section, with no activities yet
     */
    public SectionResponseDto create(UUID courseCohortId, CreateSectionRequestDto request) {
        return courseSectionMapper.mapToDto(courseSectionService.create(courseCohortId, request), 0L);
    }

    /**
     * @param courseSectionId section identifier
     * @return the section with its active activity count
     */
    public SectionResponseDto getById(UUID courseSectionId) {
        CourseSection section = courseSectionService.getById(courseSectionId);
        return courseSectionMapper.mapToDto(section, activityCount(section));
    }

    /**
     * @param courseSectionId section identifier
     * @return the section settings with their revision
     */
    public SectionSettingsResponseDto getSettings(UUID courseSectionId) {
        return SectionSettingsMapper.toResponse(courseSectionService.getById(courseSectionId));
    }

    /**
     * @param courseSectionId section identifier
     * @param request new settings
     * @param ifMatch revision the caller read
     * @param merge true to patch, false to replace
     * @return the stored settings with their new revision
     */
    public SectionSettingsResponseDto writeSettings(UUID courseSectionId, SectionSettingsRequestDto request,
                                                    String ifMatch, boolean merge) {
        return SectionSettingsMapper.toResponse(
                courseSectionService.writeSettings(courseSectionId, request, ifMatch, merge));
    }

    /**
     * Lists the sections; a service reader gets them without user access state.
     * @param courseCohortId Course Cohort identifier
     * @param pageable requested page
     * @param serviceReader whether the caller is a service with the read scope
     * @return the page of sections
     */
    public SectionPageResponseDto list(UUID courseCohortId, Pageable pageable, boolean serviceReader) {
        Page<CourseSection> result = serviceReader
                ? courseSectionService.listForService(courseCohortId, pageable)
                : courseSectionService.list(courseCohortId, pageable);
        Map<UUID, Long> counts = courseSectionService.activeActivityCounts(
                result.getContent().stream().map(CourseSection::getId).toList());
        Map<UUID, SectionAccessStateDto> accessStates = serviceReader ? Map.of()
                : result.getContent().stream().collect(Collectors.toMap(
                        CourseSection::getId, courseSectionService::accessStateForCurrentUser,
                        (first, ignored) -> first));
        Map<UUID, Boolean> completedStates = serviceReader ? Map.of()
                : sectionCompletionService.completedStates(result.getContent());
        StudentSectionAccessMetadataService.StudentSectionAccessMetadata metadata = serviceReader
                ? StudentSectionAccessMetadataService.StudentSectionAccessMetadata.empty()
                : accessMetadataService.forSections(result.getContent(), accessStates);
        return courseSectionMapper.mapToPageResponse(
                result, counts, accessStates, completedStates,
                metadata.completionPrerequisites(), metadata.blockedBy());
    }

    /**
     * @param courseSectionId section identifier
     * @return the section, completed by the current student
     */
    public SectionResponseDto completeForCurrentStudent(UUID courseSectionId) {
        CourseSection section = courseSectionService.getById(courseSectionId);
        sectionCompletionService.complete(section);
        return courseSectionMapper.mapToDto(
                section, activityCount(section), SectionAccessStateDto.AVAILABLE, true);
    }

    /**
     * @param courseSectionId section identifier
     */
    public void clearCompletionForCurrentStudent(UUID courseSectionId) {
        sectionCompletionService.clear(courseSectionService.getById(courseSectionId));
    }

    /**
     * @param courseSectionId section identifier
     * @param request update request
     * @return the updated section with its active activity count
     */
    public SectionResponseDto update(UUID courseSectionId, UpdateSectionRequestDto request) {
        CourseSection updated = courseSectionService.update(courseSectionId, request);
        return courseSectionMapper.mapToDto(updated, activityCount(updated));
    }

    /**
     * @param courseSectionId section identifier
     */
    public void delete(UUID courseSectionId) {
        courseSectionService.delete(courseSectionId);
    }

    /**
     * @param courseCohortId Course Cohort identifier
     * @param orderedIds section identifiers in their new order
     * @return the reordered sections
     */
    public SectionPageResponseDto reorder(UUID courseCohortId, List<UUID> orderedIds) {
        List<CourseSection> reordered = courseSectionService.reorder(courseCohortId, orderedIds);
        Map<UUID, Long> counts = courseSectionService.activeActivityCounts(
                reordered.stream().map(CourseSection::getId).toList());
        return courseSectionMapper.mapToPageResponse(reordered, counts);
    }

    private long activityCount(CourseSection section) {
        return courseSectionService.activeActivityCounts(List.of(section.getId()))
                .getOrDefault(section.getId(), 0L);
    }
}
