package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortProfessorPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortProfessorResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.TeachingMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Mapper component to convert professor assignment entities into response DTOs.
 */
@Component
@NoArgsConstructor
public class CourseCohortProfessorMapper {

    /**
     * Maps a {@link CourseCohortProfessor} assignment into a response DTO.
     *
     * @param assignment the domain entity to map
     * @return the mapped response DTO, or null if entity is null
     */
    public CourseCohortProfessorResponseDto mapToDto(CourseCohortProfessor assignment) {
        if (assignment == null) {
            return null;
        }

        LocalDateTime createdAt = assignment.getCreatedDatetime() != null
                ? assignment.getCreatedDatetime()
                : LocalDateTime.now();

        return new CourseCohortProfessorResponseDto()
                .id(assignment.getId())
                .courseCohortId(assignment.getCourseCohort() != null
                        ? assignment.getCourseCohort().getId()
                        : null)
                .professorId(assignment.getProfessorId())
                .rol(toResponseRole(assignment.getRole()))
                .activo(assignment.isActive())
                .createdAt(createdAt.atOffset(ZoneOffset.UTC));
    }

    /**
     * Maps a list of {@link CourseCohortProfessor} entities to DTOs.
     *
     * @param assignments the list of domain entities
     * @return list of mapped response DTOs
     */
    public List<CourseCohortProfessorResponseDto> mapToDtoList(
            List<CourseCohortProfessor> assignments) {
        if (assignments == null) {
            return List.of();
        }
        return assignments.stream()
                .map(this::mapToDto)
                .toList();
    }

    /**
     * Maps a page of professor assignments into a page response DTO.
     *
     * @param page paged domain entities
     * @return mapped page response DTO, or empty when page is null
     */
    public CourseCohortProfessorPageResponseDto mapToPageResponse(
            Page<CourseCohortProfessor> page) {
        if (page == null) {
            return new CourseCohortProfessorPageResponseDto()
                    .content(List.of())
                    .page(0)
                    .size(0)
                    .totalElements(0L)
                    .totalPages(0);
        }

        return new CourseCohortProfessorPageResponseDto()
                .content(mapToDtoList(page.getContent()))
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages());
    }

    /**
     * Translates the domain role into the API role value.
     *
     * @param role domain role
     * @return matching API role value, or null when role is null
     */
    private CohortProfessorRoleDto toResponseRole(CohortProfessorRole role) {
        if (role == null) {
            return null;
        }
        return switch (role) {
            case GESTOR -> CohortProfessorRoleDto.GESTOR;
            case PROFESSOR -> CohortProfessorRoleDto.PROFESSOR;
            case PROFESSOR_READ_ONLY -> CohortProfessorRoleDto.PROFESSOR_READ_ONLY;
        };
    }

    /**
     * Maps an assignment into a teaching membership response DTO.
     *
     * @param assignment the domain entity to map
     * @return the mapped teaching membership response DTO
     */
    public TeachingMembershipResponseDto toTeachingMembershipDto(CourseCohortProfessor assignment) {
        if (assignment == null) {
            return null;
        }

        return new TeachingMembershipResponseDto()
                .courseCohortId(assignment.getCourseCohort() != null
                        ? assignment.getCourseCohort().getId()
                        : null)
                .userId(assignment.getProfessorId())
                .active(assignment.isActive())
                .role(toResponseRole(assignment.getRole()))
                .canWrite(assignment.getRole() == CohortProfessorRole.GESTOR
                        || assignment.getRole() == CohortProfessorRole.PROFESSOR);
    }
}
