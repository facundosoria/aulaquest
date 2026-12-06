package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CohortStatus;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.repositories.EnrollmentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class StudentCohortServiceTest {

    @Mock
    private EnrollmentRepository enrollmentRepository;

    private StudentCohortService service;

    @BeforeEach
    void setUp() {
        service = new StudentCohortService(enrollmentRepository);
    }

    @Test
    void getCohortsForStudentThrowsUnauthorizedWhenStudentIdNull() {
        ResponseStatusException ex = assertThrows(ResponseStatusException.class,
                () -> service.getCohortsForStudent(null, CohortStatus.ACTIVE, PageRequest.of(0, 10)));
        assertEquals(HttpStatus.UNAUTHORIZED, ex.getStatusCode());
        assertEquals("User is not authenticated", ex.getReason());
    }

    @Test
    void getCohortsForStudentReturnsPageWhenValid() {
        UUID studentId = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 10);
        Page<Enrollment> page = new PageImpl<>(List.of(new Enrollment()));

        when(enrollmentRepository.findPageByStudent(studentId,
                List.of(EnrollmentStatus.VALIDATED, EnrollmentStatus.PENDING),
                CohortStatus.ACTIVE, pageable)).thenReturn(page);

        Page<Enrollment> result = service.getCohortsForStudent(studentId, CohortStatus.ACTIVE, pageable);
        assertThat(result).isSameAs(page);
        verify(enrollmentRepository).findPageByStudent(studentId,
                List.of(EnrollmentStatus.VALIDATED, EnrollmentStatus.PENDING),
                CohortStatus.ACTIVE, pageable);
    }

    @Test
    void getCohortsForStudentWithSearchPatternReturnsPage() {
        UUID studentId = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 10);
        Page<Enrollment> page = new PageImpl<>(List.of(new Enrollment()));

        when(enrollmentRepository.findPageByStudent(studentId,
                List.of(EnrollmentStatus.VALIDATED, EnrollmentStatus.PENDING),
                CohortStatus.ACTIVE, "%prog%", pageable)).thenReturn(page);

        Page<Enrollment> result = service.getCohortsForStudent(studentId, CohortStatus.ACTIVE, "%prog%", pageable);
        assertThat(result).isSameAs(page);
        verify(enrollmentRepository).findPageByStudent(studentId,
                List.of(EnrollmentStatus.VALIDATED, EnrollmentStatus.PENDING),
                CohortStatus.ACTIVE, "%prog%", pageable);
    }
}
