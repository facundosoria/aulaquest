package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortProfessorPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortProfessorResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.TeachingMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CourseCohortProfessorMapperTest {

    private CourseCohortProfessorMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new CourseCohortProfessorMapper();
    }

    @Test
    void mapToDtoReturnsNullWhenEntityNull() {
        assertNull(mapper.mapToDto(null));
    }

    @Test
    void mapToDtoMapsAllFieldsWithCohortAndCreatedDatetime() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);

        UUID profId = UUID.randomUUID();
        UUID assignmentId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        CourseCohortProfessor entity = CourseCohortProfessor.builder()
                .id(assignmentId)
                .courseCohort(cohort)
                .professorId(profId)
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .createdDatetime(now)
                .build();

        CourseCohortProfessorResponseDto dto = mapper.mapToDto(entity);
        assertNotNull(dto);
        assertEquals(assignmentId, dto.getId());
        assertEquals(cohortId, dto.getCourseCohortId());
        assertEquals(profId, dto.getProfessorId());
        assertEquals(CohortProfessorRoleDto.GESTOR, dto.getRol());
        assertTrue(dto.getActivo());
        assertNotNull(dto.getCreatedAt());
    }

    @Test
    void mapToDtoHandlesNullCohortAndNullCreatedDatetimeAndRoles() {
        CourseCohortProfessor entity1 = CourseCohortProfessor.builder()
                .professorId(UUID.randomUUID())
                .role(CohortProfessorRole.PROFESSOR)
                .active(false)
                .build();

        CourseCohortProfessorResponseDto dto1 = mapper.mapToDto(entity1);
        assertNull(dto1.getCourseCohortId());
        assertEquals(CohortProfessorRoleDto.PROFESSOR, dto1.getRol());
        assertNotNull(dto1.getCreatedAt());

        CourseCohortProfessor entity2 = CourseCohortProfessor.builder()
                .role(CohortProfessorRole.PROFESSOR_READ_ONLY)
                .build();
        assertEquals(CohortProfessorRoleDto.PROFESSOR_READ_ONLY, mapper.mapToDto(entity2).getRol());

        CourseCohortProfessor entity3 = CourseCohortProfessor.builder().role(null).build();
        assertNull(mapper.mapToDto(entity3).getRol());
    }

    @Test
    void mapToDtoListHandlesNullAndPopulatedLists() {
        assertThat(mapper.mapToDtoList(null)).isEmpty();

        CourseCohortProfessor entity = CourseCohortProfessor.builder()
                .professorId(UUID.randomUUID())
                .role(CohortProfessorRole.PROFESSOR)
                .build();

        List<CourseCohortProfessorResponseDto> dtos = mapper.mapToDtoList(List.of(entity));
        assertEquals(1, dtos.size());
    }

    @Test
    void mapToPageResponseHandlesNullAndPopulatedPage() {
        CourseCohortProfessorPageResponseDto emptyPage = mapper.mapToPageResponse(null);
        assertNotNull(emptyPage);
        assertEquals(0, emptyPage.getContent().size());
        assertEquals(0, emptyPage.getPage());
        assertEquals(0, emptyPage.getSize());
        assertEquals(0L, emptyPage.getTotalElements());
        assertEquals(0, emptyPage.getTotalPages());

        CourseCohortProfessor entity = CourseCohortProfessor.builder()
                .professorId(UUID.randomUUID())
                .role(CohortProfessorRole.PROFESSOR)
                .build();

        Page<CourseCohortProfessor> page = new PageImpl<>(List.of(entity), PageRequest.of(0, 10), 1);
        CourseCohortProfessorPageResponseDto pageDto = mapper.mapToPageResponse(page);
        assertNotNull(pageDto);
        assertEquals(1, pageDto.getContent().size());
        assertEquals(0, pageDto.getPage());
        assertEquals(10, pageDto.getSize());
        assertEquals(1L, pageDto.getTotalElements());
        assertEquals(1, pageDto.getTotalPages());
    }

    @Test
    void toTeachingMembershipDtoHandlesNullAndPopulatedEntity() {
        assertNull(mapper.toTeachingMembershipDto(null));

        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);

        UUID profId = UUID.randomUUID();
        CourseCohortProfessor entity = CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(profId)
                .role(CohortProfessorRole.GESTOR)
                .active(true)
                .build();

        TeachingMembershipResponseDto dto = mapper.toTeachingMembershipDto(entity);
        assertNotNull(dto);
        assertEquals(cohortId, dto.getCourseCohortId());
        assertEquals(profId, dto.getUserId());
        assertTrue(dto.getActive());
        assertEquals(CohortProfessorRoleDto.GESTOR, dto.getRole());
        assertTrue(dto.getCanWrite());

        entity.setRole(CohortProfessorRole.PROFESSOR_READ_ONLY);
        assertFalse(mapper.toTeachingMembershipDto(entity).getCanWrite());

        // Without cohort
        entity.setCourseCohort(null);
        assertNull(mapper.toTeachingMembershipDto(entity).getCourseCohortId());
    }
}
