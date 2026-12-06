package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.CohortMembershipResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortProfessorRoleDto;
import ar.edu.utn.frc.tup.p4.dtos.CohortStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortItemResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.CourseCohortResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.MembershipRoleDto;
import ar.edu.utn.frc.tup.p4.entities.CohortMembership;
import ar.edu.utn.frc.tup.p4.entities.CohortMembershipRole;
import ar.edu.utn.frc.tup.p4.entities.CohortProfessorRole;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.lang.reflect.Field;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CourseCohortMapperTest {

    private final CourseCohortMapper mapper = new CourseCohortMapper();

    @Test
    void mapToDtoReturnsNullWhenEntityIsNull() {
        assertNull(mapper.mapToDto(null));
    }

    @Test
    void mapToDtoListReturnsEmptyListWhenListIsNull() {
        List<CourseCohortResponseDto> results = mapper.mapToDtoList(null);
        assertNotNull(results);
        assertTrue(results.isEmpty());
    }

    @Test
    void mapToDtoMapsEntityCorrectly() throws Exception {
        UUID courseBaseId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        CourseBase base = mock(CourseBase.class);
        when(base.getId()).thenReturn(courseBaseId);
        when(base.getName()).thenReturn("Base Course");

        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 6, 30));
        UUID professorId = UUID.randomUUID();
        cohort.addProfessor(professorId, CohortProfessorRole.PROFESSOR);

        Field idField = CourseCohort.class.getDeclaredField("id");
        idField.setAccessible(true);
        idField.set(cohort, cohortId);

        Field createdField = CourseCohort.class.getDeclaredField("createdDatetime");
        createdField.setAccessible(true);
        createdField.set(cohort, LocalDateTime.of(2026, 1, 1, 10, 0));

        CourseCohortResponseDto dto = mapper.mapToDto(cohort);

        assertNotNull(dto);
        assertEquals(cohortId, dto.getId());
        assertEquals(courseBaseId, dto.getCourseBaseId());
        assertEquals("Base Course", dto.getCourseBaseName());
        assertEquals(professorId, dto.getProfessorId());
        assertEquals(CohortStatusDto.DRAFT, dto.getStatus());
        assertTrue(dto.getIsActive());
        assertNull(dto.getInvitationCode());
        assertNull(dto.getCourseCohortOriginId());
        assertEquals(LocalDate.of(2026, 3, 1), dto.getStartDate());
        assertEquals(LocalDate.of(2026, 6, 30), dto.getEndDate());
        assertFalse(dto.getAiEnabled());
        assertFalse(dto.getAuthoringEnabled());
        assertNotNull(dto.getCreatedAt());
    }

    @Test
    void mapToDtoMapsAuthoringPreference() {
        CourseBase base = mock(CourseBase.class);
        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 6, 30));
        cohort.setAuthoringEnabled(true);

        CourseCohortResponseDto dto = mapper.mapToDto(cohort);

        assertNotNull(dto);
        assertTrue(dto.getAuthoringEnabled());
    }

    @Test
    void mapToDtoListMapsListCorrectly() {
        UUID courseBaseId = UUID.randomUUID();
        CourseBase base = mock(CourseBase.class);
        when(base.getId()).thenReturn(courseBaseId);
        when(base.getName()).thenReturn("Base Course");

        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 6, 30));
        List<CourseCohortResponseDto> list = mapper.mapToDtoList(List.of(cohort));

        assertEquals(1, list.size());
        assertEquals(courseBaseId, list.get(0).getCourseBaseId());
    }

    @Test
    void mapToItemDtoMapsAssignmentCorrectly() throws Exception {
        UUID courseBaseId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        CourseBase base = mock(CourseBase.class);
        when(base.getId()).thenReturn(courseBaseId);
        when(base.getName()).thenReturn("Base Course");

        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 6, 30));
        Field idField = CourseCohort.class.getDeclaredField("id");
        idField.setAccessible(true);
        idField.set(cohort, cohortId);
        cohort.setSettings(Map.of("displayName", "Comisión 1", "color", "#3A86FF"));

        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(UUID.randomUUID())
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();

        CourseCohortItemResponseDto itemDto = mapper.mapToItemDto(assignment);

        assertNotNull(itemDto);
        assertEquals(cohortId, itemDto.getId());
        assertEquals("Base Course", itemDto.getCourseBaseName());
        assertEquals(CohortProfessorRoleDto.PROFESSOR, itemDto.getProfessorRole());
        assertEquals(Map.of("display_name", "Comisión 1", "color", "#3A86FF"), itemDto.getSettings());

        CourseCohortProfessor readOnlyAssignment = CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(UUID.randomUUID())
                .role(CohortProfessorRole.PROFESSOR_READ_ONLY)
                .active(true)
                .build();

        CourseCohortItemResponseDto readOnlyDto = mapper.mapToItemDto(readOnlyAssignment);
        assertNotNull(readOnlyDto);
        assertEquals(CohortProfessorRoleDto.PROFESSOR_READ_ONLY, readOnlyDto.getProfessorRole());
    }

    @Test
    void mapToPageResponseMapsPageCorrectly() {
        CourseBase base = mock(CourseBase.class);
        when(base.getName()).thenReturn("Base Course");

        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 6, 30));
        CourseCohortProfessor assignment = CourseCohortProfessor.builder()
                .courseCohort(cohort)
                .professorId(UUID.randomUUID())
                .role(CohortProfessorRole.PROFESSOR)
                .active(true)
                .build();

        Page<CourseCohortProfessor> page = new PageImpl<>(List.of(assignment), PageRequest.of(0, 10), 1);
        CourseCohortPageResponseDto pageResponse = mapper.mapToPageResponse(page);

        assertNotNull(pageResponse);
        assertEquals(1, pageResponse.getContent().size());
        assertEquals(0, pageResponse.getPage());
        assertEquals(10, pageResponse.getSize());
        assertEquals(1L, pageResponse.getTotalElements());
        assertEquals(1, pageResponse.getTotalPages());

        CourseCohortPageResponseDto emptyPageResponse = mapper.mapToPageResponse(null);
        assertNotNull(emptyPageResponse);
        assertTrue(emptyPageResponse.getContent().isEmpty());
    }

    @Test
    void mapEnrollmentToItemDtoMapsEnrollmentCorrectly() throws Exception {
        UUID cohortId = UUID.randomUUID();
        CourseBase base = mock(CourseBase.class);
        when(base.getName()).thenReturn("Student Course");

        CourseCohort cohort = new CourseCohort(base, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 6, 30));
        Field idField = CourseCohort.class.getDeclaredField("id");
        idField.setAccessible(true);
        idField.set(cohort, cohortId);
        cohort.setSettings(Map.of("color", "#FF5733"));

        Enrollment enrollment = new Enrollment(cohort, UUID.randomUUID(), Enrollment.TYPE_INVITATION_CODE,
                EnrollmentStatus.VALIDATED, UUID.randomUUID());

        CourseCohortItemResponseDto itemDto = mapper.mapEnrollmentToItemDto(enrollment);

        assertNotNull(itemDto);
        assertEquals(cohortId, itemDto.getId());
        assertEquals("Student Course", itemDto.getCourseBaseName());
        assertEquals(CohortStatusDto.DRAFT, itemDto.getStatus());
        assertEquals(Map.of("color", "#FF5733"), itemDto.getSettings());
        assertNull(itemDto.getInvitationCode());
        assertNull(itemDto.getProfessorRole());
    }

    @Test
    void mapToMembershipDtoReturnsNullWhenMembershipIsNull() {
        assertNull(mapper.mapToMembershipDto(null));
    }

    @Test
    void mapToMembershipDtoMapsMembershipCorrectly() {
        UUID cohortId = UUID.randomUUID();
        CohortMembership membership = new CohortMembership(cohortId, CohortMembershipRole.STUDENT, true, false);

        CohortMembershipResponseDto dto = mapper.mapToMembershipDto(membership);

        assertNotNull(dto);
        assertEquals(cohortId, dto.getCourseCohortId());
        assertEquals(MembershipRoleDto.STUDENT, dto.getRole());
        assertTrue(dto.getCanRead());
        assertTrue(!dto.getCanWrite());
    }
}
