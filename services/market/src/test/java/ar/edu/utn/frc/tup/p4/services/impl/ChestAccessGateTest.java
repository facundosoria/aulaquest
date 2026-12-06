package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import ar.edu.utn.frc.tup.p4.services.CourseMarketAvailabilityService;
import ar.edu.utn.frc.tup.p4.services.CourseMembershipService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
@DisplayName("ChestAccessGate: market, ADMIN bypass and professor membership (US-12002 T06)")
class ChestAccessGateTest {

    private static final String COURSE = "cohort-a";
    private static final String USER = "user-1";

    @Mock
    private CourseMarketAvailabilityService market;

    @Mock
    private CourseMembershipService memberships;

    private ChestAccessGate gate;

    @BeforeEach
    void setUp() {
        gate = new ChestAccessGate(market, memberships);
    }

    @Test
    void admin_should_checkTheMarket_andSkipTheAssignment() {
        gate.require(COURSE, USER, Set.of(UserRole.ADMIN), CourseAccessLevel.WRITE);

        verify(market).requireEnabled(COURSE, USER);
        verifyNoInteractions(memberships);
    }

    @Test
    void admin_should_notSkipADisabledMarket() {
        doThrow(new CourseMarketDisabledException(COURSE)).when(market).requireEnabled(COURSE, USER);

        assertThatThrownBy(() -> gate.require(COURSE, USER,
                Set.of(UserRole.ADMIN), CourseAccessLevel.WRITE))
                .isInstanceOf(CourseMarketDisabledException.class);
        verifyNoInteractions(memberships);
    }

    @ParameterizedTest
    @EnumSource(value = UserRole.class, names = {"PROFESSOR", "GESTOR"})
    void staffRole_should_checkTheMarketAndThenTheProfessor_atTheWriteLevel(UserRole role) {
        gate.require(COURSE, USER, Set.of(role), CourseAccessLevel.WRITE);

        InOrder order = inOrder(market, memberships);
        order.verify(market).requireEnabled(COURSE, USER);
        order.verify(memberships).requireProfessor(COURSE, USER, CourseAccessLevel.WRITE);
    }

    @Test
    void professor_should_beCheckedAtTheReadLevel_whenReading() {
        gate.require(COURSE, USER, Set.of(UserRole.PROFESSOR), CourseAccessLevel.READ);

        verify(memberships).requireProfessor(COURSE, USER, CourseAccessLevel.READ);
    }

    @Test
    void gestorWithAdmin_should_getTheAdminBypass() {
        gate.require(COURSE, USER, Set.of(UserRole.GESTOR, UserRole.ADMIN),
                CourseAccessLevel.WRITE);

        verifyNoInteractions(memberships);
    }

    @Test
    void membershipDenial_should_propagate() {
        doThrow(new ProfessorNotAssignedToCourseException("no")).when(memberships)
                .requireProfessor(COURSE, USER, CourseAccessLevel.WRITE);

        assertThatThrownBy(() -> gate.require(COURSE, USER,
                Set.of(UserRole.PROFESSOR), CourseAccessLevel.WRITE))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
    }

    @Test
    void withoutAStaffRole_should_beDenied_withoutAskingCursos() {
        assertThatThrownBy(() -> gate.require(COURSE, USER,
                Set.of(UserRole.STUDENT, UserRole.MS), CourseAccessLevel.READ))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        verifyNoInteractions(memberships);
    }

    @Test
    void nullRoles_should_beTreatedAsEmpty() {
        assertThatThrownBy(() -> gate.require(COURSE, USER, null,
                CourseAccessLevel.READ))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        verifyNoInteractions(memberships);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  "})
    void missingUser_should_beDenied_beforeAnything_evenForAdmin(String userId) {
        assertThatThrownBy(() -> gate.require(COURSE, userId,
                Set.of(UserRole.ADMIN), CourseAccessLevel.WRITE))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        verifyNoInteractions(market, memberships);
    }
}
