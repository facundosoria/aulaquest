package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.SectionPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionAccessStateDto;
import ar.edu.utn.frc.tup.p4.dtos.SectionCompletionPrerequisiteDto;
import ar.edu.utn.frc.tup.p4.entities.CourseSection;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Mapper component to convert {@link CourseSection} entities into response DTOs.
 */
@Component
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class CourseSectionMapper {

    /**
     * Maps a {@link CourseSection} entity to a {@link SectionResponseDto}.
     *
     * @param section the domain entity to map
     * @param activeActivityCount number of active activities in the section
     * @return the mapped response DTO, or null if the entity is null
     */
    public SectionResponseDto mapToDto(CourseSection section, long activeActivityCount) {
        return mapToDto(section, activeActivityCount, SectionAccessStateDto.AVAILABLE, false);
    }

    /**
     * Maps a section and the effective state the current viewer may render.
     * @param section domain entity
     * @param activeActivityCount number of active activities
     * @param accessState effective student availability
     * @return response representation
     */
    public SectionResponseDto mapToDto(CourseSection section, long activeActivityCount,
                                       SectionAccessStateDto accessState) {
        return mapToDto(section, activeActivityCount, accessState, false);
    }

    /**
     * Maps a section including its current student's manual completion state.
     * @param section domain section
     * @param activeActivityCount active activity count
     * @param accessState effective access state
     * @param completed whether the current student completed it manually
     * @return mapped section response
     */
    public SectionResponseDto mapToDto(CourseSection section, long activeActivityCount,
                                       SectionAccessStateDto accessState, boolean completed) {
        return mapToDto(section, activeActivityCount, accessState, completed, false, List.of());
    }

    /**
     * Maps a section with its student-visible completion and lock metadata.
     * @param section domain section
     * @param activeActivityCount active activity count
     * @param accessState effective access state
     * @param completed manual completion state for the current student
     * @param completionPrerequisite whether another visible section requires it
     * @param blockedBy visible prerequisites explaining a completion-based lock
     * @return mapped section response
     */
    public SectionResponseDto mapToDto(CourseSection section, long activeActivityCount,
                                       SectionAccessStateDto accessState, boolean completed,
                                       boolean completionPrerequisite,
                                       List<SectionCompletionPrerequisiteDto> blockedBy) {
        if (section == null) {
            return null;
        }

        LocalDateTime created = section.getCreatedDatetime() != null
                ? section.getCreatedDatetime()
                : LocalDateTime.now();
        LocalDateTime updated = section.getLastUpdatedDatetime() != null
                ? section.getLastUpdatedDatetime()
                : created;

        return new SectionResponseDto()
                .isCompleted(completed)
                .accessState(accessState)
                .isCompletionPrerequisite(completionPrerequisite)
                .blockedBy(blockedBy == null ? List.of() : blockedBy)
                .settings(SectionSettingsMapper.toResponse(section))
                .id(section.getId())
                .courseCohortId(section.getCourseCohort() != null
                        ? section.getCourseCohort().getId() : null)
                .parentSectionId(section.getParentSection() != null
                        ? section.getParentSection().getId() : null)
                .title(section.getTitle())
                .description(section.getDescription())
                .orderIndex(section.getOrderIndex())
                .isVisible(section.isVisible())
                .isActive(section.isActive())
                .activeActivityCount(activeActivityCount)
                .createdAt(created.atOffset(ZoneOffset.UTC))
                .updatedAt(updated.atOffset(ZoneOffset.UTC));
    }

    /**
     * Maps a page of sections to a page response DTO, attaching the active
     * activity count of each section from the supplied counts map.
     *
     * @param page the domain entities page
     * @param activityCounts active activity count keyed by section id
     * @return mapped paginated response DTO
     */
    public SectionPageResponseDto mapToPageResponse(Page<CourseSection> page,
                                                    Map<UUID, Long> activityCounts) {
        return mapToPageResponse(page, activityCounts, Map.of());
    }

    /**
     * Maps a page using the effective student state supplied for each section.
     * @param page source page
     * @param activityCounts counts keyed by section id
     * @param accessStates availability keyed by section id
     * @return mapped response page
     */
    public SectionPageResponseDto mapToPageResponse(Page<CourseSection> page,
                                                    Map<UUID, Long> activityCounts,
                                                    Map<UUID, SectionAccessStateDto> accessStates) {
        return mapToPageResponse(page, activityCounts, accessStates, Map.of());
    }

    /**
     * Maps a page with effective availability and student completion state.
     * @param page source page
     * @param activityCounts counts keyed by section identifier
     * @param accessStates access states keyed by section identifier
     * @param completedStates completion states keyed by section identifier
     * @return mapped section page
     */
    public SectionPageResponseDto mapToPageResponse(Page<CourseSection> page,
                                                    Map<UUID, Long> activityCounts,
                                                    Map<UUID, SectionAccessStateDto> accessStates,
                                                    Map<UUID, Boolean> completedStates) {
        return mapToPageResponse(page, activityCounts, accessStates, completedStates,
                Map.of(), Map.of());
    }

    /**
     * Maps a student page including completion controls and safe lock details.
     * @param page source page
     * @param activityCounts counts keyed by section identifier
     * @param accessStates access states keyed by section identifier
     * @param completedStates completion states keyed by section identifier
     * @param completionPrerequisites prerequisite flags keyed by section identifier
     * @param blockedBy visible unmet prerequisites keyed by dependent section identifier
     * @return mapped section page
     */
    public SectionPageResponseDto mapToPageResponse(Page<CourseSection> page,
                                                    Map<UUID, Long> activityCounts,
                                                    Map<UUID, SectionAccessStateDto> accessStates,
                                                    Map<UUID, Boolean> completedStates,
                                                    Map<UUID, Boolean> completionPrerequisites,
                                                    Map<UUID, List<SectionCompletionPrerequisiteDto>> blockedBy) {
        if (page == null) {
            return emptyPage();
        }
        List<SectionResponseDto> items = page.getContent().stream()
                .map(section -> mapToDto(section, countFor(activityCounts, section),
                        stateFor(accessStates, section), completedFor(completedStates, section),
                        prerequisiteFor(completionPrerequisites, section),
                        blockedByFor(blockedBy, section)))
                .toList();
        return new SectionPageResponseDto()
                .content(items)
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages());
    }

    /**
     * Maps an ordered list of sections to a single-page response DTO. Used by
     * the reorder operation, which returns the whole cohort ordering at once.
     *
     * @param sections the ordered domain entities
     * @param activityCounts active activity count keyed by section id
     * @return mapped response DTO wrapping the full list as one page
     */
    public SectionPageResponseDto mapToPageResponse(List<CourseSection> sections,
                                                    Map<UUID, Long> activityCounts) {
        if (sections == null || sections.isEmpty()) {
            return emptyPage();
        }
        List<SectionResponseDto> items = sections.stream()
                .map(section -> mapToDto(section, countFor(activityCounts, section)))
                .toList();
        return new SectionPageResponseDto()
                .content(items)
                .page(0)
                .size(items.size())
                .totalElements((long) items.size())
                .totalPages(1);
    }

    private long countFor(Map<UUID, Long> activityCounts, CourseSection section) {
        if (activityCounts == null) {
            return 0L;
        }
        return activityCounts.getOrDefault(section.getId(), 0L);
    }

    private SectionAccessStateDto stateFor(Map<UUID, SectionAccessStateDto> accessStates,
                                           CourseSection section) {
        if (accessStates == null) {
            return SectionAccessStateDto.AVAILABLE;
        }
        return accessStates.getOrDefault(section.getId(), SectionAccessStateDto.AVAILABLE);
    }

    private boolean completedFor(Map<UUID, Boolean> completedStates, CourseSection section) {
        return completedStates != null && Boolean.TRUE.equals(completedStates.get(section.getId()));
    }

    private boolean prerequisiteFor(Map<UUID, Boolean> prerequisites, CourseSection section) {
        return prerequisites != null && Boolean.TRUE.equals(prerequisites.get(section.getId()));
    }

    private List<SectionCompletionPrerequisiteDto> blockedByFor(
            Map<UUID, List<SectionCompletionPrerequisiteDto>> blockedBy, CourseSection section) {
        if (blockedBy == null) {
            return List.of();
        }
        return blockedBy.getOrDefault(section.getId(), List.of());
    }

    private SectionPageResponseDto emptyPage() {
        return new SectionPageResponseDto()
                .content(List.of())
                .page(0)
                .size(0)
                .totalElements(0L)
                .totalPages(0);
    }
}
