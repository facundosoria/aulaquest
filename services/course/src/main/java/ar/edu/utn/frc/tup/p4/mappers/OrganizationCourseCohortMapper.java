package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.CalibrationStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.OrganizationCourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.OrganizationCourseCohortPageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

/**
 * Maps the cohorts of an organization for service callers, without staff,
 * students or invitation codes.
 */
@Component
@NoArgsConstructor
public class OrganizationCourseCohortMapper {

    /**
     * Maps a page of an organization's cohorts.
     *
     * @param page the domain cohorts page
     * @return mapped paginated response DTO
     */
    public OrganizationCourseCohortPageResponseDto toPageResponse(Page<CourseCohort> page) {
        return new OrganizationCourseCohortPageResponseDto()
                .content(page.getContent().stream().map(this::toItem).toList())
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages());
    }

    /**
     * Maps a Course Cohort to the item an organization listing returns.
     *
     * @param cohort the domain cohort
     * @return the mapped item
     */
    public OrganizationCourseCohortItemResponseDto toItem(CourseCohort cohort) {
        CourseBase base = cohort.getCourseBase();
        return new OrganizationCourseCohortItemResponseDto()
                .id(cohort.getId())
                .organizationId(base != null ? base.getOrganizationId() : null)
                .courseBaseName(base != null ? base.getName() : null)
                .status(cohort.getStatus() != null
                        ? CohortStatusDto.fromValue(cohort.getStatus().name())
                        : null)
                .startDate(cohort.getStartDate())
                .endDate(cohort.getEndDate())
                .settings(cohort.getSettings() == null ? null
                        : WireKeys.toWire(WireKeys.toDocument(cohort.getSettings())))
                .aiEnabled(cohort.isAiEnabled())
                .authoringEnabled(cohort.isAuthoringEnabled())
                .calibrationStatus(cohort.getCalibrationStatus() != null
                        ? CalibrationStatusDto.fromValue(cohort.getCalibrationStatus().name())
                        : null);
    }
}
