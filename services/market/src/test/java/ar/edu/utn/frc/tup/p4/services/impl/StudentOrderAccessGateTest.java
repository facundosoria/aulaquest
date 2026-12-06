package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@DisplayName("StudentOrderAccessGate: ids, enabled market and student enrollment on the order routes")
class StudentOrderAccessGateTest {

    private static final String COURSE = "cohort-a";
    private static final String STUDENT = "501";

    @Mock
    private CourseMarketAvailabilityService market;

    @Mock
    private CourseMembershipService memberships;

    private StudentOrderAccessGate gate;

    @BeforeEach
    void setUp() {
        gate = new StudentOrderAccessGate(market, memberships);
    }

    @ParameterizedTest(name = "X-User-Id ''{0}''")
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void blankStudent_should_beDenied_withoutAskingCursos(String studentId) {
        assertThatThrownBy(() -> gate.require(COURSE, studentId)).isInstanceOf(StudentNotEnrolledException.class);
        verifyNoInteractions(market, memberships);
    }

    @ParameterizedTest(name = "courseId ''{0}''")
    @NullAndEmptySource
    @ValueSource(strings = "  ")
    void blankCourse_should_beDenied_withoutAskingCursos(String courseId) {
        assertThatThrownBy(() -> gate.require(courseId, STUDENT)).isInstanceOf(StudentNotEnrolledException.class);
        verifyNoInteractions(market, memberships);
    }

    @Test
    void student_should_checkTheMarketAndThenTheEnrollment() {
        gate.require(COURSE, STUDENT);

        InOrder order = inOrder(market, memberships);
        order.verify(market).requireEnabled(COURSE, STUDENT);
        order.verify(memberships).requireStudent(COURSE, STUDENT);
    }

    @Test
    void disabledMarket_should_propagate_beforeTheEnrollment() {
        doThrow(new CourseMarketDisabledException(COURSE)).when(market).requireEnabled(COURSE, STUDENT);

        assertThatThrownBy(() -> gate.require(COURSE, STUDENT)).isInstanceOf(CourseMarketDisabledException.class);
        verify(memberships, never()).requireStudent(COURSE, STUDENT);
    }

    @Test
    void notEnrolled_should_propagateUnchanged() {
        StudentNotEnrolledException denial = new StudentNotEnrolledException(STUDENT, COURSE);
        doThrow(denial).when(memberships).requireStudent(COURSE, STUDENT);

        assertThatThrownBy(() -> gate.require(COURSE, STUDENT)).isSameAs(denial);
    }

    @Test
    void cursosDown_should_propagateUnchanged() {
        CourseServiceUnavailableException down = new CourseServiceUnavailableException("Cursos no responde");
        doThrow(down).when(market).requireEnabled(COURSE, STUDENT);

        assertThatThrownBy(() -> gate.require(COURSE, STUDENT)).isSameAs(down);
        verifyNoInteractions(memberships);
    }
}
