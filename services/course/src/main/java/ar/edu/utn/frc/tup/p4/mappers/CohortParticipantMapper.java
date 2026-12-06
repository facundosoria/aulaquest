package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortParticipantRoleDto;
import ar.edu.utn.frc.tup.p4.entities.projections.CohortParticipantProjection;
import lombok.NoArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Component;

import java.nio.ByteBuffer;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Mapper to convert cohort participant projections to API DTOs.
 */
@Component
@NoArgsConstructor
public class CohortParticipantMapper {

    /** Length in bytes of a 128-bit UUID representation. */
    private static final int UUID_BYTE_LENGTH = 16;

    /**
     * Maps a page of participant projections to a paginated response DTO.
     *
     * @param page page of projections
     * @return paginated response DTO
     */
    public CohortParticipantPageResponseDto mapToPageResponse(Page<CohortParticipantProjection> page) {
        if (page == null) {
            return new CohortParticipantPageResponseDto()
                    .content(List.of())
                    .page(0)
                    .size(0)
                    .pageSize(0)
                    .total(0L)
                    .totalElements(0L)
                    .totalPages(0);
        }

        List<CohortParticipantDto> content = page.getContent().stream()
                .map(this::mapToDto)
                .toList();

        return new CohortParticipantPageResponseDto()
                .content(content)
                .page(page.getNumber())
                .size(page.getSize())
                .pageSize(page.getSize())
                .total(page.getTotalElements())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages());
    }

    /**
     * Maps a page of participant DTOs to a paginated response DTO.
     *
     * @param page page of participant DTOs
     * @return paginated response DTO
     */
    public CohortParticipantPageResponseDto mapDtoPageToPageResponse(Page<CohortParticipantDto> page) {
        if (page == null) {
            return new CohortParticipantPageResponseDto()
                    .content(List.of())
                    .page(0)
                    .size(0)
                    .pageSize(0)
                    .total(0L)
                    .totalElements(0L)
                    .totalPages(0);
        }

        return new CohortParticipantPageResponseDto()
                .content(page.getContent())
                .page(page.getNumber())
                .size(page.getSize())
                .pageSize(page.getSize())
                .total(page.getTotalElements())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages());
    }

    /**
     * Maps a single projection into a participant DTO.
     *
     * @param projection projection from query
     * @return mapped DTO or null
     */
    public CohortParticipantDto mapToDto(CohortParticipantProjection projection) {
        if (projection == null) {
            return null;
        }

        String fullName = buildFullName(projection.getFirstName(), projection.getLastName());
        CohortParticipantRoleDto roleDto = resolveRoleDto(projection.getRole());

        CohortParticipantDto dto = new CohortParticipantDto()
                .id(toUuid(projection.getId()))
                .userId(toUuid(projection.getUserId()))
                .firstName(projection.getFirstName())
                .lastName(projection.getLastName())
                .fullName(fullName)
                .email(projection.getEmail())
                .role(roleDto)
                .status(projection.getStatus())
                .studentNumber(projection.getStudentNumber())
                .enrolledDatetime(projection.getEnrolledDatetime() != null
                        ? projection.getEnrolledDatetime().atOffset(ZoneOffset.UTC)
                        : null);

        if ("PENDING".equalsIgnoreCase(projection.getStatus()) && projection.getEnrolledDatetime() != null) {
            dto.setRequestSentDatetime(projection.getEnrolledDatetime().atOffset(ZoneOffset.UTC));
        }

        if (projection.getGroupId() != null) {
            dto.setGroupId(toUuid(projection.getGroupId()));
        }
        if (projection.getGroupName() != null) {
            dto.setGroupName(projection.getGroupName());
        }
        if (projection.getLastConnectionDatetime() != null) {
            dto.setLastConnectionDatetime(projection.getLastConnectionDatetime().atOffset(ZoneOffset.UTC));
        }

        return dto;
    }

    /**
     * Safely converts an identifier object to UUID.
     *
     * @param value raw value (UUID, byte[], String)
     * @return UUID instance or null
     */
    private UUID toUuid(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof byte[] bytes && bytes.length == UUID_BYTE_LENGTH) {
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            return new UUID(buffer.getLong(), buffer.getLong());
        }
        return UUID.fromString(value.toString());
    }

    /**
     * Translates a string role into the corresponding enum DTO.
     *
     * @param role role name
     * @return matching DTO or null
     */
    private CohortParticipantRoleDto resolveRoleDto(String role) {
        if (role == null) {
            return null;
        }
        String clean = role.trim().toUpperCase(Locale.ROOT);
        return switch (clean) {
            case "STUDENT" -> CohortParticipantRoleDto.STUDENT;
            case "PROFESSOR" -> CohortParticipantRoleDto.PROFESSOR;
            case "PROFESSOR_READ_ONLY" -> CohortParticipantRoleDto.PROFESSOR_READ_ONLY;
            case "GESTOR" -> CohortParticipantRoleDto.GESTOR;
            default -> null;
        };
    }

    /**
     * Combines first and last name into a single string.
     *
     * @param firstName first name
     * @param lastName last name
     * @return formatted full name or null if both are missing
     */
    private String buildFullName(String firstName, String lastName) {
        if (firstName == null && lastName == null) {
            return null;
        }
        if (firstName == null) {
            return lastName.trim();
        }
        if (lastName == null) {
            return firstName.trim();
        }
        return (firstName.trim() + " " + lastName.trim()).trim();
    }
}
