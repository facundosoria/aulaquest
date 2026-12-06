package ar.edu.utn.frc.tup.p4.services.attendance;

import ar.edu.utn.frc.tup.p4.entities.AttendanceClassStatus;
import ar.edu.utn.frc.tup.p4.entities.AttendanceMethod;
import ar.edu.utn.frc.tup.p4.entities.ClassSession;
import ar.edu.utn.frc.tup.p4.repositories.AttendanceRecordRepository;
import ar.edu.utn.frc.tup.p4.repositories.ClassSessionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AttendanceClassServiceTest {

    @Mock
    private ClassSessionRepository classRepository;

    @Mock
    private AttendanceRecordRepository recordRepository;

    @Mock
    private AttendanceAccessService accessService;

    @Mock
    private AttendanceSettingsService settingsService;

    @Mock
    private AttendanceRosterService rosterService;

    @Mock
    private QrClassInitializer qrInitializer;

    private final Clock clock = Clock.fixed(Instant.parse("2026-11-06T12:00:00Z"), ZoneId.of("UTC"));

    private AttendanceClassService service;

    @BeforeEach
    void setUp() {
        service = new AttendanceClassService(
                classRepository,
                recordRepository,
                accessService,
                settingsService,
                rosterService,
                qrInitializer,
                clock
        );
    }

    @Test
    void list_withoutDate_delegatesToRepositoryWithoutDate() {
        UUID cohortId = UUID.randomUUID();
        Pageable pageable = PageRequest.of(0, 10);
        ClassSession session = new ClassSession();
        session.setId(UUID.randomUUID());
        session.setCourseCohortId(cohortId);
        session.setClassDate(LocalDate.of(2026, 11, 6));
        session.setMethod(AttendanceMethod.MANUAL);
        session.setStatus(AttendanceClassStatus.OPEN);
        Page<ClassSession> expectedPage = new PageImpl<>(List.of(session), pageable, 1);

        when(classRepository.findByCourseCohortIdOrderByClassDateAscCreatedDatetimeAsc(cohortId, pageable))
                .thenReturn(expectedPage);

        Page<ClassSession> actual = service.list(cohortId, null, pageable);

        verify(accessService).requireRead(cohortId);
        assertThat(actual).isEqualTo(expectedPage);
    }

    @Test
    void list_withDate_delegatesToRepositoryWithDate() {
        UUID cohortId = UUID.randomUUID();
        LocalDate date = LocalDate.of(2026, 11, 6);
        Pageable pageable = PageRequest.of(0, 10);
        ClassSession session = new ClassSession();
        session.setId(UUID.randomUUID());
        session.setCourseCohortId(cohortId);
        session.setClassDate(date);
        session.setMethod(AttendanceMethod.MANUAL);
        session.setStatus(AttendanceClassStatus.OPEN);
        Page<ClassSession> expectedPage = new PageImpl<>(List.of(session), pageable, 1);

        when(classRepository.findByCourseCohortIdAndClassDateOrderByCreatedDatetimeAsc(cohortId, date, pageable))
                .thenReturn(expectedPage);

        Page<ClassSession> actual = service.list(cohortId, date, pageable);

        verify(accessService).requireRead(cohortId);
        assertThat(actual).isEqualTo(expectedPage);
    }
}
