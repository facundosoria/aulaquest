package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@DisplayName("ChestStudentAccessGate: user id, market and student enrollment (US-12003 T03)")
class ChestStudentAccessGateTest {

    private static final String COURSE = "cohort-a";
    private static final String USER = "501";

    @Mock
    private CourseMarketAvailabilityService market;

    @Mock
    private CourseMembershipService memberships;

    private ChestStudentAccessGate gate;

    @BeforeEach
    void setUp() {
        gate = new ChestStudentAccessGate(market, memberships);
    }

    @ParameterizedTest(name = "{0} con X-User-Id ''{1}''")
    @MethodSource("blankUsers")
    void blankUser_should_beDenied_withoutAskingCursos(UserRole role, String userId) {
        assertThatThrownBy(() -> gate.require(COURSE, userId, Set.of(role)))
                .isInstanceOf(StudentNotEnrolledException.class)
                .satisfies(ex -> assertThat(((StudentNotEnrolledException) ex).getParams())
                        .containsEntry("courseId", COURSE));
        verifyNoInteractions(market, memberships);
    }

    static Stream<Arguments> blankUsers() {
        return Stream.of(UserRole.STUDENT, UserRole.ADMIN, UserRole.MS, UserRole.GESTOR)
                .flatMap(role -> Stream.of(Arguments.of(role, null), Arguments.of(role, ""),
                        Arguments.of(role, "  ")));
    }

    @Test
    void student_should_checkTheMarketAndThenTheEnrollment() {
        gate.require(COURSE, USER, Set.of(UserRole.STUDENT));

        InOrder order = inOrder(market, memberships);
        order.verify(market).requireEnabled(COURSE, USER);
        order.verify(memberships).requireStudent(COURSE, USER);
    }

    @ParameterizedTest
    @EnumSource(value = UserRole.class, names = {"ADMIN", "MS"})
    void adminAndMs_should_checkTheMarket_andSkipTheEnrollment(UserRole role) {
        gate.require(COURSE, USER, Set.of(role));

        verify(market).requireEnabled(COURSE, USER);
        verifyNoInteractions(memberships);
    }

    @Test
    void gestor_should_beCheckedAsAStudent() {
        gate.require(COURSE, USER, Set.of(UserRole.GESTOR));

        verify(memberships).requireStudent(COURSE, USER);
    }

    @Test
    void gestorAndStudent_should_beCheckedAsAStudent() {
        gate.require(COURSE, USER, Set.of(UserRole.GESTOR, UserRole.STUDENT));

        verify(memberships).requireStudent(COURSE, USER);
    }

    @ParameterizedTest
    @NullAndEmptySource
    void withoutRoles_should_beCheckedAsAStudent(Set<UserRole> roles) {
        gate.require(COURSE, USER, roles);

        InOrder order = inOrder(market, memberships);
        order.verify(market).requireEnabled(COURSE, USER);
        order.verify(memberships).requireStudent(COURSE, USER);
    }

    @ParameterizedTest
    @EnumSource(value = UserRole.class, names = {"STUDENT", "ADMIN"})
    void disabledMarket_should_propagate_beforeTheEnrollment(UserRole role) {
        doThrow(new CourseMarketDisabledException(COURSE)).when(market).requireEnabled(COURSE, USER);

        assertThatThrownBy(() -> gate.require(COURSE, USER, Set.of(role)))
                .isInstanceOf(CourseMarketDisabledException.class);
        verify(memberships, never()).requireStudent(COURSE, USER);
    }

    @Test
    void notEnrolled_should_propagateUnchanged() {
        StudentNotEnrolledException denial = new StudentNotEnrolledException(USER, COURSE);
        doThrow(denial).when(memberships).requireStudent(COURSE, USER);

        assertThatThrownBy(() -> gate.require(COURSE, USER, Set.of(UserRole.STUDENT))).isSameAs(denial);
    }

    @Test
    void cursosDown_should_propagateUnchanged() {
        CourseServiceUnavailableException down = new CourseServiceUnavailableException("Cursos no responde");
        doThrow(down).when(memberships).requireStudent(COURSE, USER);

        assertThatThrownBy(() -> gate.require(COURSE, USER, Set.of(UserRole.STUDENT))).isSameAs(down);
    }
}
