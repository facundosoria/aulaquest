package ar.edu.utn.frc.tup.p4.services.courseCohort;

import ar.edu.utn.frc.tup.p4.entities.CourseCohort;
import ar.edu.utn.frc.tup.p4.entities.Enrollment;
import ar.edu.utn.frc.tup.p4.entities.EnrollmentStatus;
import ar.edu.utn.frc.tup.p4.events.CourseEventPayloads.StudentGroupChanged;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class StudentGroupChangedEventPublisherTest {

    @Mock
    private ApplicationEventPublisher applicationEventPublisher;

    private StudentGroupChangedEventPublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new StudentGroupChangedEventPublisher(applicationEventPublisher);
    }

    @Test
    void studentGroupChangedPublishesEventWithCorrectPayload() {
        UUID cohortId = UUID.randomUUID();
        CourseCohort cohort = new CourseCohort();
        cohort.setId(cohortId);

        UUID studentId = UUID.randomUUID();
        Enrollment enrollment = new Enrollment(cohort, studentId, "REG", EnrollmentStatus.VALIDATED, studentId);
        enrollment.setId(UUID.randomUUID());

        UUID prevGroup1 = UUID.randomUUID();
        UUID prevGroup2 = UUID.randomUUID();
        UUID targetGroup = UUID.randomUUID();
        UUID actorId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.now();

        publisher.studentGroupChanged(enrollment, List.of(prevGroup1, prevGroup2), targetGroup, actorId, now);

        ArgumentCaptor<StudentGroupChanged> captor = ArgumentCaptor.forClass(StudentGroupChanged.class);
        verify(applicationEventPublisher).publishEvent(captor.capture());

        StudentGroupChanged event = captor.getValue();
        assertThat(event.enrollmentId()).isEqualTo(enrollment.getId());
        assertThat(event.courseCohortId()).isEqualTo(cohortId);
        assertThat(event.studentId()).isEqualTo(studentId);
        assertThat(event.previousGroupIds()).containsExactly(prevGroup1, prevGroup2);
        assertThat(event.targetGroupId()).isEqualTo(targetGroup);
        assertThat(event.changedByUserId()).isEqualTo(actorId);
    }
}
