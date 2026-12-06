package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.CalibrationStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.MembershipRoleDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Mapper component to convert {@link CourseCohort} entities into response DTOs.
 */
@Component
@NoArgsConstructor
public class CourseCohortMapper {

    /**
     * Maps a {@link CourseCohort} entity to a {@link CourseCohortResponseDto}.
     *
     * @param cohort the domain entity to map
     * @return the mapped response DTO, or null if entity is null
     */
    public CourseCohortResponseDto mapToDto(CourseCohort cohort) {
        if (cohort == null) {
            return null;
        }

        UUID professorId = null;
        try {
            if (cohort.getProfessors() != null && org.hibernate.Hibernate.isInitialized(cohort.getProfessors())) {
                professorId = cohort.getProfessors().stream()
                        .findFirst()
                        .map(CourseCohortProfessor::getProfessorId)
                        .orElse(null);
            }
        } catch (Exception ignored) {
            // Lazy initialization outside session
        }

        UUID courseBaseId = null;
        String courseBaseName = null;
        try {
            if (cohort.getCourseBase() != null) {
                courseBaseId = cohort.getCourseBase().getId();
                if (org.hibernate.Hibernate.isInitialized(cohort.getCourseBase())) {
                    courseBaseName = cohort.getCourseBase().getName();
                }
            }
        } catch (Exception ignored) {
            // Lazy proxy outside session
        }

        UUID originId = null;
        try {
            if (cohort.getOrigin() != null) {
                originId = cohort.getOrigin().getId();
            }
        } catch (Exception ignored) {
            // Lazy proxy outside session
        }

        LocalDateTime createdAt = cohort.getCreatedDatetime() != null
                ? cohort.getCreatedDatetime()
                : LocalDateTime.now();

        return new CourseCohortResponseDto()
                .id(cohort.getId())
                .courseBaseId(courseBaseId)
                .courseBaseName(courseBaseName)
                .professorId(professorId)
                .status(cohort.getStatus() != null
                        ? CohortStatusDto.fromValue(cohort.getStatus().name())
                        : null)
                .invitationCode(cohort.getInvitationCode())
                .isActive(cohort.isActive())
                .courseCohortOriginId(originId)
                .startDate(cohort.getStartDate())
                .endDate(cohort.getEndDate())
                .settings(wireSettings(cohort.getSettings()))
                .aiEnabled(cohort.isAiEnabled())
                .authoringEnabled(cohort.isAuthoringEnabled())
                .calibrationStatus(cohort.getCalibrationStatus() != null
                        ? CalibrationStatusDto.fromValue(cohort.getCalibrationStatus().name())
                        : null)
                .aiRequestedAt(offset(cohort.getAiRequestedAt()))
                .calibrationCheckedAt(offset(cohort.getCalibrationCheckedAt()))
                .calibrationActivationId(cohort.getCalibrationActivationId())
                .createdAt(createdAt.atOffset(ZoneOffset.UTC));
    }

    private OffsetDateTime offset(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    /**
     * Maps a list of {@link CourseCohort} entities to DTOs.
     *
     * @param cohorts the list of domain entities
     * @return list of mapped response DTOs
     */
    public List<CourseCohortResponseDto> mapToDtoList(List<CourseCohort> cohorts) {
        if (cohorts == null) {
            return List.of();
        }
        return cohorts.stream()
                .map(this::mapToDto)
                .toList();
    }

    /**
     * Maps a cohort professor assignment to an item response DTO.
     *
     * @param assignment the domain assignment entity
     * @return mapped item response DTO, or null if assignment is null
     */
    public CourseCohortItemResponseDto mapToItemDto(CourseCohortProfessor assignment) {
        if (assignment == null || assignment.getCourseCohort() == null) {
            return null;
        }

        CourseCohort cohort = assignment.getCourseCohort();
        String courseBaseName = cohort.getCourseBase() != null ? cohort.getCourseBase().getName() : null;
        CohortStatusDto status = cohort.getStatus() != null
                ? CohortStatusDto.fromValue(cohort.getStatus().name())
                : null;
        CohortProfessorRoleDto role = assignment.getRole() != null
                ? CohortProfessorRoleDto.fromValue(assignment.getRole().name())
                : null;

        return new CourseCohortItemResponseDto()
                .id(cohort.getId())
                .courseBaseName(courseBaseName)
                .status(status)
                .startDate(cohort.getStartDate())
                .endDate(cohort.getEndDate())
                .professorRole(role)
                .invitationCode(cohort.getInvitationCode())
                .settings(wireSettings(cohort.getSettings()));
    }

    /**
     * Maps a page of assignments to a page response DTO.
     *
     * @param page the domain entities page
     * @return mapped paginated response DTO
     */
    public CourseCohortPageResponseDto mapToPageResponse(Page<CourseCohortProfessor> page) {
        if (page == null) {
            return emptyPageResponse();
        }
        return toPageResponse(page, page.getContent().stream().map(this::mapToItemDto).toList());
    }

    /**
     * Maps a student's enrollments to the same page response used for professors.
     * The invitation code, settings and professor role stay out: they are of
     * no use to a student and the code is meant to be handed out by staff.
     *
     * @param page the student's enrollments
     * @return mapped paginated response DTO
     */
    public CourseCohortPageResponseDto mapStudentEnrollmentsToPageResponse(Page<Enrollment> page) {
        if (page == null) {
            return emptyPageResponse();
        }
        return toPageResponse(page, page.getContent().stream().map(this::mapEnrollmentToItemDto).toList());
    }

    /**
     * Maps the cohort of an enrollment to a response item without professor data.
     *
     * @param enrollment the student's enrollment
     * @return the mapped item, or null when the enrollment has no cohort
     */
    public CourseCohortItemResponseDto mapEnrollmentToItemDto(Enrollment enrollment) {
        if (enrollment == null || enrollment.getCourseCohort() == null) {
            return null;
        }
        CourseCohort cohort = enrollment.getCourseCohort();
        return new CourseCohortItemResponseDto()
                .id(cohort.getId())
                .courseBaseName(cohort.getCourseBase() != null ? cohort.getCourseBase().getName() : null)
                .status(cohort.getStatus() != null
                        ? CohortStatusDto.fromValue(cohort.getStatus().name())
                        : null)
                .startDate(cohort.getStartDate())
                .endDate(cohort.getEndDate())
                .settings(wireSettings(cohort.getSettings()));
    }

    /**
     * Maps a page of cohorts to the selector item page response.
     * @param page the domain cohorts page
     * @return mapped paginated response DTO
     */
    public CourseCohortPageResponseDto mapCohortsToPageResponse(Page<CourseCohort> page) {
        if (page == null) {
            return emptyPageResponse();
        }
        return toPageResponse(page, page.getContent().stream().map(this::mapCohortToItemDto).toList());
    }

    /**
     * Maps a Course Cohort entity to a selector item without staff or
     * invitation data.
     *
     * @param cohort the domain cohort
     * @return the mapped item, or null when the cohort is null
     */
    public CourseCohortItemResponseDto mapCohortToItemDto(CourseCohort cohort) {
        if (cohort == null) {
            return null;
        }
        return new CourseCohortItemResponseDto()
                .id(cohort.getId())
                .courseBaseName(cohort.getCourseBase() != null ? cohort.getCourseBase().getName() : null)
                .status(cohort.getStatus() != null
                        ? CohortStatusDto.fromValue(cohort.getStatus().name())
                        : null)
                .startDate(cohort.getStartDate())
                .endDate(cohort.getEndDate());
    }

    private CourseCohortPageResponseDto emptyPageResponse() {
        return new CourseCohortPageResponseDto()
                .content(List.of())
                .page(0)
                .size(0)
                .totalElements(0L)
                .totalPages(0);
    }

    private CourseCohortPageResponseDto toPageResponse(
            Page<?> page, List<CourseCohortItemResponseDto> items) {
        return new CourseCohortPageResponseDto()
                .content(items)
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages());
    }

    /**
     * Maps a resolved {@link CohortMembership} to a response DTO.
     *
     * @param membership the domain membership to map
     * @return the mapped response DTO, or null if membership is null
     */
    public CohortMembershipResponseDto mapToMembershipDto(CohortMembership membership) {
        if (membership == null) {
            return null;
        }

        MembershipRoleDto roleDto = membership.getRole() != null
                ? MembershipRoleDto.fromValue(membership.getRole().name())
                : null;

        CohortStatusDto statusDto = membership.getCohortStatus() != null
                ? CohortStatusDto.fromValue(membership.getCohortStatus().name())
                : null;

        return new CohortMembershipResponseDto()
                .courseCohortId(membership.getCourseCohortId())
                .cohortStatus(statusDto)
                .role(roleDto)
                .canRead(membership.isCanRead())
                .canWrite(membership.isCanWrite());
    }

    /**
     * Exposes the free-form cohort settings with snake_case wire keys; the stored
     * document keeps camelCase keys, which the settings rules read.
     *
     * @param settings stored settings, possibly null
     * @return the settings keyed by wire names, or null
     */
    private static Map<String, Object> wireSettings(Map<String, Object> settings) {
        return settings == null ? null : WireKeys.toWire(WireKeys.toDocument(settings));
    }
}
