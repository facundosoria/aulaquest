package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.exceptions.CourseMarketDisabledException;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortMembershipFixtures;
import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CourseMarketAvailabilityServiceImpl} (US-7362 T01, extended by T06): only an
 * {@code ACTIVE} cohort enables the market; {@code DRAFT}, {@code ARCHIVED}, a 404 of Cursos ({@code none()})
 * and an unknown status disable it; a Cursos outage propagates untouched; and every call asks Cursos exactly
 * once.
 */
@ExtendWith(MockitoExtension.class)
class CourseMarketAvailabilityServiceImplTest {

    private static final String COURSE_ID = "COURSE_1";
    private static final String USER_ID = "USER_1";

    @Mock
    private CourseCohortClient courseCohortClient;

    @InjectMocks
    private CourseMarketAvailabilityServiceImpl service;

    /**
     * Memberships that disable the market: (label, membership).
     *
     * @return the disabled cases
     */
    static Stream<Arguments> disabledMemberships() {
        return Stream.of(
                arguments("DRAFT", CohortMembershipFixtures.draft()),
                arguments("ARCHIVED", CohortMembershipFixtures.archived()),
                arguments("none (404: cohorte desactivada o inexistente)", CohortMembershipFixtures.none()),
                arguments("status desconocido con rol presente",
                        new CohortMembership(null, MembershipRole.PROFESSOR, true, true)),
                arguments("DRAFT sin rol (no miembro)",
                        CohortMembershipFixtures.withStatus(CohortStatus.DRAFT, null)));
    }

    @ParameterizedTest(name = "requireEnabled: ACTIVE con rol {0} devuelve la misma membresía")
    @EnumSource(MembershipRole.class)
    @DisplayName("requireEnabled: an ACTIVE cohort returns the very same membership, whatever the role")
    void requireEnabled_whenCohortActive_returnsSameMembership(MembershipRole role) {
        CohortMembership active = CohortMembershipFixtures.active(role);
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(active);

        CohortMembership result = service.requireEnabled(COURSE_ID, USER_ID);

        assertThat(result).isSameAs(active);
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    @Test
    @DisplayName("requireEnabled: an ACTIVE cohort with a non-member (role null) still enables the market (D5)")
    void requireEnabled_whenCohortActiveAndNotMember_returnsMembership() {
        CohortMembership activeNonMember = CohortMembershipFixtures.active(null);
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(activeNonMember);

        assertThat(service.requireEnabled(COURSE_ID, USER_ID)).isSameAs(activeNonMember);
    }

    @ParameterizedTest(name = "requireEnabled: {0} lanza CourseMarketDisabledException")
    @MethodSource("disabledMemberships")
    @DisplayName("requireEnabled: a non-ACTIVE cohort throws CourseMarketDisabledException for the course")
    void requireEnabled_whenCohortNotActive_throwsWithCourseId(String label, CohortMembership membership) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership);

        Throwable thrown = catchThrowable(() -> service.requireEnabled(COURSE_ID, USER_ID));

        assertThat(thrown).as(label).isInstanceOf(CourseMarketDisabledException.class);
        assertThat(((CourseMarketDisabledException) thrown).getCourseId()).isEqualTo(COURSE_ID);
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    @Test
    @DisplayName("isEnabled: an ACTIVE cohort returns true with a single lookup")
    void isEnabled_whenCohortActive_returnsTrue() {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID))
                .thenReturn(CohortMembershipFixtures.active());

        assertThat(service.isEnabled(COURSE_ID, USER_ID)).isTrue();
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    @ParameterizedTest(name = "isEnabled: {0} devuelve false")
    @MethodSource("disabledMemberships")
    @DisplayName("isEnabled: a non-ACTIVE cohort returns false without throwing")
    void isEnabled_whenCohortNotActive_returnsFalse(String label, CohortMembership membership) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership);

        assertThat(service.isEnabled(COURSE_ID, USER_ID)).as(label).isFalse();
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    @Test
    @DisplayName("requireEnabled: a Cursos outage propagates the same CourseServiceUnavailableException, unwrapped")
    void requireEnabled_whenCursosUnavailable_propagatesSameException() {
        CourseServiceUnavailableException outage = new CourseServiceUnavailableException();
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenThrow(outage);

        assertThatThrownBy(() -> service.requireEnabled(COURSE_ID, USER_ID)).isSameAs(outage);
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    @Test
    @DisplayName("isEnabled: a Cursos outage propagates the same CourseServiceUnavailableException, unwrapped")
    void isEnabled_whenCursosUnavailable_propagatesSameException() {
        CourseServiceUnavailableException outage = new CourseServiceUnavailableException();
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenThrow(outage);

        assertThatThrownBy(() -> service.isEnabled(COURSE_ID, USER_ID)).isSameAs(outage);
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }
}
