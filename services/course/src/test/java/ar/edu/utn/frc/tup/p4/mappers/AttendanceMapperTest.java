package ar.edu.utn.frc.tup.p4.mappers;

import ar.edu.utn.frc.tup.p4.dtos.AttendanceClassPageResponseDto;
import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AttendanceMapperTest {

    private AttendanceMapper mapper;

    @BeforeEach
    void setUp() {
        mapper = new AttendanceMapper();
    }

    @Test
    void mapToAttendanceClassPageResponse_handlesNullPage() {
        AttendanceClassPageResponseDto response = mapper.mapToAttendanceClassPageResponse(null);

        assertThat(response).isNotNull();
        assertThat(response.getContent()).isEmpty();
        assertThat(response.getPage()).isZero();
        assertThat(response.getSize()).isZero();
        assertThat(response.getTotalElements()).isZero();
        assertThat(response.getTotalPages()).isZero();
    }

    @Test
    void mapToAttendanceClassPageResponse_mapsPageElementsAndMetadata() {
        UUID cohortId = UUID.randomUUID();
        UUID classId = UUID.randomUUID();
        ClassSession session = new ClassSession();
        session.setId(classId);
        session.setCourseCohortId(cohortId);
        session.setClassDate(LocalDate.of(2026, 11, 6));
        session.setLabel("Clase 1");
        session.setMethod(AttendanceMethod.MANUAL);
        session.setStatus(AttendanceClassStatus.OPEN);

        Page<ClassSession> page = new PageImpl<>(List.of(session), PageRequest.of(0, 10), 1L);

        AttendanceClassPageResponseDto response = mapper.mapToAttendanceClassPageResponse(page);

        assertThat(response).isNotNull();
        assertThat(response.getPage()).isZero();
        assertThat(response.getSize()).isEqualTo(10);
        assertThat(response.getTotalElements()).isEqualTo(1L);
        assertThat(response.getTotalPages()).isEqualTo(1);
        assertThat(response.getContent()).hasSize(1);
        assertThat(response.getContent().get(0).getId()).isEqualTo(classId);
        assertThat(response.getContent().get(0).getCourseCohortId()).isEqualTo(cohortId);
        assertThat(response.getContent().get(0).getLabel()).isEqualTo("Clase 1");
    }
}
