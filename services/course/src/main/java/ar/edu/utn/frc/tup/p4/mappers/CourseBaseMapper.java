package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.CourseBaseResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import lombok.NoArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * Mapper component to convert {@link CourseBase} entities into response DTOs.
 */
@Component
@NoArgsConstructor
public class CourseBaseMapper {

    /**
     * Maps a {@link CourseBase} entity to a {@link CourseBaseResponseDto}.
     *
     * @param courseBase the domain entity to map
     * @return the mapped response DTO, or null if entity is null
     */
    public CourseBaseResponseDto mapToDto(CourseBase courseBase) {
        if (courseBase == null) {
            return null;
        }

        LocalDateTime createdAt = courseBase.getCreatedDatetime() != null
                ? courseBase.getCreatedDatetime()
                : LocalDateTime.now();

        return new CourseBaseResponseDto()
                .id(courseBase.getId())
                .institutionId(courseBase.getInstitution() != null ? courseBase.getInstitution().getId() : null)
                .shortName(courseBase.getShortName())
                .name(courseBase.getName())
                .shortDescription(courseBase.getShortDescription())
                .longDescription(courseBase.getLongDescription())
                .active(courseBase.isActive())
                .createdAt(createdAt.atOffset(ZoneOffset.UTC));
    }

    /**
     * Maps a list of {@link CourseBase} entities to DTOs.
     *
     * @param courseBases the list of domain entities
     * @return list of mapped response DTOs
     */
    public List<CourseBaseResponseDto> mapToDtoList(List<CourseBase> courseBases) {
        if (courseBases == null) {
            return List.of();
        }
        return courseBases.stream()
                .map(this::mapToDto)
                .toList();
    }
}
