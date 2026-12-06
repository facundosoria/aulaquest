package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.support.TestOrganization;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentPageResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentResponseDto;
import ar.edu.utn.frc.tup.p4.dtos.EnrollmentStatusDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentCohortEnrollmentDto;
import ar.edu.utn.frc.tup.p4.dtos.StudentCohortEnrollmentPageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.CourseBase;
import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.entities.Institution;
import ar.edu.utn.frc.tup.p4.clients.UsersProfileClient;
import ar.edu.utn.frc.tup.p4.entities.CourseCohortProfessor;
import ar.edu.utn.frc.tup.p4.repositories.CourseActivityRepository;
import ar.edu.utn.frc.tup.p4.repositories.StudentActivityCompletionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EnrollmentMapperTest {

    private final EnrollmentMapper enrollmentMapper = new EnrollmentMapper();

    private Enrollment enrollment(CourseCohort cohort, UUID studentId) {
        Enrollment enrollment = new Enrollment(
                cohort, studentId, "ROSTER_MATCH", EnrollmentStatus.VALIDATED, studentId);
        enrollment.setId(UUID.randomUUID());
        enrollment.setStudentNumber("78945");
        return enrollment;
    }

    @Test
    void mapsEveryEnrollmentFieldToTheResponseDto() {
        UUID cohortId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);
        Enrollment enrollment = enrollment(cohort, studentId);
        LocalDateTime createdAt = LocalDateTime.of(2026, 3, 15, 10, 32);
        enrollment.setCreatedDatetime(createdAt);

        EnrollmentResponseDto dto = enrollmentMapper.mapToDto(enrollment);

        assertNotNull(dto);
        assertEquals(enrollment.getId(), dto.getId());
        assertEquals(cohortId, dto.getCourseCohortId());
        assertEquals(studentId, dto.getStudentId());
        assertEquals("78945", dto.getStudentNumber());
        assertEquals(EnrollmentStatusDto.VALIDATED, dto.getStatus());
        assertEquals("ROSTER_MATCH", dto.getEnrollmentType());
        assertNull(dto.getFinalAcademicStatus());
        assertTrue(dto.getActive());
        assertEquals(createdAt.atOffset(ZoneOffset.UTC), dto.getCreatedAt());
    }

    @Test
    void mapsTheFinalAcademicStatusWhenPresent() {
        Enrollment enrollment = enrollment(new CourseCohort(), UUID.randomUUID());
        enrollment.setFinalAcademicStatus("NOT_REGULAR");

        EnrollmentResponseDto dto = enrollmentMapper.mapToDto(enrollment);

        assertEquals("NOT_REGULAR", dto.getFinalAcademicStatus());
    }

    @Test
    void returnsNullStudentNumberWhenNotDeclared() {
        Enrollment enrollment = enrollment(new CourseCohort(), UUID.randomUUID());
        enrollment.setStudentNumber(null);

        EnrollmentResponseDto dto = enrollmentMapper.mapToDto(enrollment);

        assertNull(dto.getStudentNumber());
    }

    @Test
    void mapsTheInstitutionalEmailSoTheProfessorCanRecognizeThePendingStudent() {
        Enrollment enrollment = enrollment(new CourseCohort(), UUID.randomUUID());
        enrollment.setInstitutionalEmail("usuario1@example.com");

        EnrollmentResponseDto dto = enrollmentMapper.mapToDto(enrollment);

        assertEquals("usuario1@example.com", dto.getInstitutionalEmail());
    }

    @Test
    void returnsNullInstitutionalEmailWhenNoneWasReported() {
        EnrollmentResponseDto dto = enrollmentMapper.mapToDto(
                enrollment(new CourseCohort(), UUID.randomUUID()));

        assertNull(dto.getInstitutionalEmail());
    }

    @Test
    void returnsNullCourseCohortIdWhenTheCohortIsMissing() {
        Enrollment enrollment = enrollment(null, UUID.randomUUID());

        EnrollmentResponseDto dto = enrollmentMapper.mapToDto(enrollment);

        assertNull(dto.getCourseCohortId());
    }

    @Test
    void fallsBackToTheCurrentTimeWhenTheCreationDateIsMissing() {
        Enrollment enrollment = enrollment(new CourseCohort(), UUID.randomUUID());
        enrollment.setCreatedDatetime(null);

        EnrollmentResponseDto dto = enrollmentMapper.mapToDto(enrollment);

        assertNotNull(dto.getCreatedAt());
    }

    @Test
    void mapsANullEnrollmentToNull() {
        assertNull(enrollmentMapper.mapToDto(null));
    }

    @Test
    void mapsAListOfEnrollments() {
        Enrollment enrollment = enrollment(new CourseCohort(), UUID.randomUUID());

        List<EnrollmentResponseDto> dtos = enrollmentMapper.mapToDtoList(List.of(enrollment));

        assertEquals(1, dtos.size());
        assertEquals(enrollment.getId(), dtos.get(0).getId());
    }

    @Test
    void mapsANullListToAnEmptyList() {
        assertTrue(enrollmentMapper.mapToDtoList(null).isEmpty());
    }

    @Test
    void mapsAPageOfEnrollmentsToThePageResponse() {
        Enrollment enrollment = enrollment(new CourseCohort(), UUID.randomUUID());
        PageImpl<Enrollment> page = new PageImpl<>(List.of(enrollment), PageRequest.of(0, 20), 1);

        EnrollmentPageResponseDto dto = enrollmentMapper.mapToPageResponse(page);

        assertEquals(1, dto.getContent().size());
        assertEquals(enrollment.getId(), dto.getContent().get(0).getId());
        assertEquals(0, dto.getPage());
        assertEquals(20, dto.getSize());
        assertEquals(1L, dto.getTotalElements());
        assertEquals(1, dto.getTotalPages());
    }

    @Test
    void mapsANullPageToAnEmptyPageResponse() {
        EnrollmentPageResponseDto dto = enrollmentMapper.mapToPageResponse(null);

        assertTrue(dto.getContent().isEmpty());
        assertEquals(0, dto.getPage());
        assertEquals(0, dto.getSize());
        assertEquals(0L, dto.getTotalElements());
        assertEquals(0, dto.getTotalPages());
    }

    @Test
    void mapsAPageOfEnrollmentsToTheStudentCohortPageResponse() {
        Enrollment enrollment = enrollment(new CourseCohort(), UUID.randomUUID());
        PageImpl<Enrollment> page = new PageImpl<>(List.of(enrollment), PageRequest.of(0, 20), 1);

        StudentCohortEnrollmentPageResponseDto dto = enrollmentMapper.mapToStudentCohortPageResponse(page);

        assertEquals(1, dto.getContent().size());
        assertEquals(0, dto.getPage());
        assertEquals(20, dto.getSize());
        assertEquals(1L, dto.getTotalElements());
        assertEquals(1, dto.getTotalPages());
    }

    @Test
    void mapsANullPageToAnEmptyStudentCohortPageResponse() {
        StudentCohortEnrollmentPageResponseDto dto = enrollmentMapper.mapToStudentCohortPageResponse(null);

        assertTrue(dto.getContent().isEmpty());
        assertEquals(0, dto.getPage());
        assertEquals(0, dto.getSize());
        assertEquals(0L, dto.getTotalElements());
        assertEquals(0, dto.getTotalPages());
    }

    @Test
    void mapsStudentCohortEnrollmentSuccessfully() {
        UUID cohortId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        LocalDate startDate = LocalDate.of(2026, 3, 1);
        LocalDate endDate = LocalDate.of(2026, 7, 31);
        LocalDateTime enrolledTime = LocalDateTime.of(2026, 3, 10, 14, 0);

        Institution institution = new Institution("UTN", true);
        CourseBase base = TestOrganization.courseBase(institution, "Programacion IV", "Descripcion de P4");
        CourseCohort cohort = CourseCohort.builder()
                .id(cohortId)
                .courseBase(base)
                .status(CohortStatus.ACTIVE)
                .startDate(startDate)
                .endDate(endDate)
                .build();

        Enrollment enrollment = Enrollment.builder()
                .id(enrollmentId)
                .studentId(studentId)
                .courseCohort(cohort)
                .status(EnrollmentStatus.VALIDATED)
                .enrolledDatetime(enrolledTime)
                .build();

        StudentCohortEnrollmentDto dto = enrollmentMapper.mapToStudentCohortDto(enrollment);

        assertNotNull(dto);
        assertEquals(enrollmentId, dto.getEnrollmentId());
        assertEquals(cohortId, dto.getCohortId());
        assertEquals("Programacion IV", dto.getCourseBaseName());
        assertEquals("Descripcion de P4", dto.getCourseBaseDescription());
        assertEquals("ACTIVE", dto.getCohortStatus());
        assertEquals(startDate, dto.getStartDate());
        assertEquals(endDate, dto.getEndDate());
        assertEquals("VALIDATED", dto.getEnrollmentStatus());
        assertEquals(enrolledTime.atOffset(ZoneOffset.UTC), dto.getEnrolledDatetime());
        assertNotNull(dto.getProfessors());
        assertNull(dto.getCompletedPct().orElse(null));
        assertNull(dto.getCondition().orElse(null));
    }

    @Test
    void theConditionIsTheFinalAcademicStatus() {
        Enrollment enrollment = Enrollment.builder()
                .id(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .status(EnrollmentStatus.VALIDATED)
                .finalAcademicStatus("REGULAR")
                .build();

        StudentCohortEnrollmentDto dto = enrollmentMapper.mapToStudentCohortDto(enrollment);

        assertEquals("REGULAR", dto.getCondition().orElse(null));
    }

    @Test
    void mapsStudentCohortEnrollmentNullEntityToNull() {
        assertNull(enrollmentMapper.mapToStudentCohortDto(null));
    }

    @Test
    void mapsStudentCohortEnrollmentListSuccessfully() {
        Enrollment enrollment = Enrollment.builder()
                .id(UUID.randomUUID())
                .status(EnrollmentStatus.PENDING)
                .build();

        List<StudentCohortEnrollmentDto> dtos =
                enrollmentMapper.mapToStudentCohortDtoList(List.of(enrollment));

        assertEquals(1, dtos.size());
        assertEquals(enrollment.getId(), dtos.get(0).getEnrollmentId());
        assertEquals("PENDING", dtos.get(0).getEnrollmentStatus());
    }

    @Test
    void mapsStudentCohortEnrollmentNullListToEmptyList() {
        assertTrue(enrollmentMapper.mapToStudentCohortDtoList(null).isEmpty());
    }

    @Test
    void mapsStudentCohortEnrollmentWithProfessorsAndProgressWhenEnriched() {
        UsersProfileClient mockClient = mock(UsersProfileClient.class);
        CourseActivityRepository mockActivityRepo = mock(CourseActivityRepository.class);
        StudentActivityCompletionRepository mockCompletionRepo = mock(StudentActivityCompletionRepository.class);

        EnrollmentMapper enrichedMapper = new EnrollmentMapper(mockClient, mockActivityRepo, mockCompletionRepo);

        UUID cohortId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID profId = UUID.randomUUID();

        CourseCohort cohort = CourseCohort.builder()
                .id(cohortId)
                .courseBase(new CourseBase(null, null, "Test Course", null, null, null, TestOrganization.ID))
                .status(CohortStatus.ACTIVE)
                .build();

        CourseCohortProfessor professor = CourseCohortProfessor.builder()
                .professorId(profId)
                .active(true)
                .build();
        cohort.setProfessors(List.of(professor));

        Enrollment enrollment = Enrollment.builder()
                .id(enrollmentId)
                .studentId(studentId)
                .courseCohort(cohort)
                .status(EnrollmentStatus.VALIDATED)
                .build();

        when(mockClient.fetchProfile(profId.toString(), TestOrganization.ID))
                .thenReturn(Map.of("fullName", "Prof. Albus Dumbledore"));
        when(mockActivityRepo.countActiveActivitiesByCohort(cohortId)).thenReturn(10L);
        when(mockCompletionRepo.countCompletedActivitiesByEnrollment(enrollmentId)).thenReturn(4L);

        StudentCohortEnrollmentDto dto = enrichedMapper.mapToStudentCohortDto(enrollment);

        assertNotNull(dto);
        assertEquals(1, dto.getProfessors().size());
        assertEquals(profId, dto.getProfessors().get(0).getId());
        assertEquals("Prof. Albus Dumbledore", dto.getProfessors().get(0).getFullName());
        assertEquals(BigDecimal.valueOf(40), dto.getCompletedPct().orElse(null));
        assertNull(dto.getCondition().orElse(null));
        verify(mockActivityRepo, times(1)).countActiveActivitiesByCohort(cohortId);
        verify(mockCompletionRepo, times(1)).countCompletedActivitiesByEnrollment(enrollmentId);
    }
}
