package ar.edu.utn.frc.tup.p4.services.impl;

import ar.edu.utn.frc.tup.p4.clients.CourseCohortClient;
import ar.edu.utn.frc.tup.p4.exceptions.CourseServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorNotAssignedToCourseException;
import ar.edu.utn.frc.tup.p4.exceptions.ProfessorReadOnlyException;
import ar.edu.utn.frc.tup.p4.exceptions.StudentNotEnrolledException;
import ar.edu.utn.frc.tup.p4.models.CohortMembership;
import ar.edu.utn.frc.tup.p4.models.CohortMembershipFixtures;
import ar.edu.utn.frc.tup.p4.models.enums.CohortStatus;
import ar.edu.utn.frc.tup.p4.models.enums.CourseAccessLevel;
import ar.edu.utn.frc.tup.p4.models.enums.MembershipRole;
import ar.edu.utn.frc.tup.p4.models.enums.UserRole;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests for {@link CourseMembershipServiceImpl} (US-7369 T01): a student needs {@code STUDENT} with
 * {@code can_read}; a professor reads with {@code PROFESSOR} or {@code PROFESSOR_READ_ONLY} and {@code can_read},
 * and writes only as {@code PROFESSOR} with {@code can_write = true}; {@code GESTOR} is always denied; a blank id
 * never reaches Cursos; a Cursos outage propagates untouched; and every check asks Cursos exactly once. Only the
 * auction staff gate treats a {@code GESTOR} as a professor (DEC-037).
 */
@ExtendWith(MockitoExtension.class)
class CourseMembershipServiceImplTest {

    private static final String COURSE_ID = "COURSE_1";
    private static final String USER_ID = "USER_1";
    private static final Set<UserRole> GESTOR_ROLES = Set.of(UserRole.GESTOR);
    private static final Set<UserRole> BOTH_ROLES = Set.of(UserRole.PROFESSOR, UserRole.GESTOR);

    @Mock
    private CourseCohortClient courseCohortClient;

    @InjectMocks
    private CourseMembershipServiceImpl service;

    /**
     * Builds an {@code ACTIVE} membership with explicit flags.
     *
     * @param role     role reported by Cursos
     * @param canRead  {@code can_read} of the reply
     * @param canWrite {@code can_write} of the reply
     * @return the membership
     */
    private static CohortMembership membership(MembershipRole role, boolean canRead, Boolean canWrite) {
        return new CohortMembership(CohortStatus.ACTIVE, role, canRead, canWrite);
    }

    /**
     * Memberships a student route rejects: (label, membership).
     *
     * @return the rejected cases
     */
    static Stream<Arguments> rejectedStudentMemberships() {
        return Stream.of(
                arguments("no miembro (404)", CohortMembershipFixtures.none()),
                arguments("inscripción PENDING (role null)", membership(null, false, null)),
                arguments("STUDENT con can_read=false", membership(MembershipRole.STUDENT, false, false)),
                arguments("GESTOR", membership(MembershipRole.GESTOR, true, true)),
                arguments("PROFESSOR", membership(MembershipRole.PROFESSOR, true, true)),
                arguments("PROFESSOR_READ_ONLY", membership(MembershipRole.PROFESSOR_READ_ONLY, true, false)));
    }

    /**
     * Memberships that may not read as a professor: (label, membership).
     *
     * @return the rejected cases
     */
    static Stream<Arguments> rejectedProfessorReadMemberships() {
        return Stream.of(
                arguments("no miembro (404)", CohortMembershipFixtures.none()),
                arguments("role null", membership(null, true, true)),
                arguments("GESTOR", membership(MembershipRole.GESTOR, true, true)),
                arguments("STUDENT", membership(MembershipRole.STUDENT, true, false)),
                arguments("PROFESSOR con can_read=false", membership(MembershipRole.PROFESSOR, false, true)),
                arguments("PROFESSOR_READ_ONLY con can_read=false",
                        membership(MembershipRole.PROFESSOR_READ_ONLY, false, false)));
    }

    /**
     * Professors who may read but not write: (label, membership).
     *
     * @return the read-only cases
     */
    static Stream<Arguments> readOnlyProfessorMemberships() {
        return Stream.of(
                arguments("PROFESSOR con can_write=false", membership(MembershipRole.PROFESSOR, true, false)),
                arguments("PROFESSOR sin can_write (null)", membership(MembershipRole.PROFESSOR, true, null)),
                arguments("PROFESSOR_READ_ONLY", membership(MembershipRole.PROFESSOR_READ_ONLY, true, false)),
                arguments("PROFESSOR_READ_ONLY con can_write=true",
                        membership(MembershipRole.PROFESSOR_READ_ONLY, true, true)));
    }

    /**
     * Missing or blank identifiers: (courseId, userId).
     *
     * @return the blank cases
     */
    static Stream<Arguments> blankIds() {
        return Stream.of(
                arguments(COURSE_ID, null),
                arguments(COURSE_ID, ""),
                arguments(COURSE_ID, "   "),
                arguments(null, USER_ID),
                arguments(" ", USER_ID));
    }

    @Test
    @DisplayName("requireStudent: STUDENT con can_read pasa con una sola consulta a Cursos")
    void requireStudent_whenStudentCanRead_passes() {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID))
                .thenReturn(membership(MembershipRole.STUDENT, true, false));

        assertThatCode(() -> service.requireStudent(COURSE_ID, USER_ID)).doesNotThrowAnyException();
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    @ParameterizedTest(name = "requireStudent: {0} lanza StudentNotEnrolledException")
    @MethodSource("rejectedStudentMemberships")
    @DisplayName("requireStudent: cualquier membresía que no sea STUDENT con can_read se rechaza")
    void requireStudent_whenNotReadableStudent_throws(String label, CohortMembership membership) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership);

        assertThatThrownBy(() -> service.requireStudent(COURSE_ID, USER_ID))
                .as(label)
                .isInstanceOf(StudentNotEnrolledException.class)
                .hasMessageContaining(USER_ID)
                .hasMessageContaining(COURSE_ID);
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    @ParameterizedTest(name = "requireStudent: courseId={0}, userId={1} se rechaza sin llamar a Cursos")
    @MethodSource("blankIds")
    @DisplayName("requireStudent: un id vacío se rechaza antes de llamar a Cursos")
    void requireStudent_whenBlankId_throwsWithoutCallingCursos(String courseId, String userId) {
        assertThatThrownBy(() -> service.requireStudent(courseId, userId))
                .isInstanceOf(StudentNotEnrolledException.class);
        verifyNoInteractions(courseCohortClient);
    }

    @Test
    @DisplayName("requireStudent: una caída de Cursos propaga la misma CourseServiceUnavailableException")
    void requireStudent_whenCursosUnavailable_propagatesSameException() {
        CourseServiceUnavailableException outage = new CourseServiceUnavailableException();
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenThrow(outage);

        assertThatThrownBy(() -> service.requireStudent(COURSE_ID, USER_ID)).isSameAs(outage);
    }

    @ParameterizedTest(name = "requireProfessor(READ): {0} pasa")
    @EnumSource(value = MembershipRole.class, names = {"PROFESSOR", "PROFESSOR_READ_ONLY"})
    @DisplayName("requireProfessor(READ): PROFESSOR y PROFESSOR_READ_ONLY con can_read pasan")
    void requireProfessorRead_whenProfessorCanRead_passes(MembershipRole role) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership(role, true, false));

        assertThatCode(() -> service.requireProfessor(COURSE_ID, USER_ID, CourseAccessLevel.READ))
                .doesNotThrowAnyException();
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    @ParameterizedTest(name = "requireProfessor({1}): {0} lanza ProfessorNotAssignedToCourseException")
    @MethodSource("rejectedProfessorReadWithLevels")
    @DisplayName("requireProfessor: sin lectura de profesor se rechaza como no asignado, en READ y en WRITE")
    void requireProfessor_whenCannotRead_throwsNotAssigned(String label, CourseAccessLevel level,
                                                          CohortMembership membership) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership);

        assertThatThrownBy(() -> service.requireProfessor(COURSE_ID, USER_ID, level))
                .as(label)
                .isInstanceOf(ProfessorNotAssignedToCourseException.class)
                .hasMessage("El docente no está asignado al curso " + COURSE_ID);
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    /**
     * Combines every rejected read membership with both access levels.
     *
     * @return (label, level, membership)
     */
    static Stream<Arguments> rejectedProfessorReadWithLevels() {
        return rejectedProfessorReadMemberships().flatMap(args -> Stream.of(CourseAccessLevel.values())
                .map(level -> arguments(args.get()[0], level, args.get()[1])));
    }

    @Test
    @DisplayName("requireProfessor(WRITE): PROFESSOR con can_read y can_write=true pasa")
    void requireProfessorWrite_whenProfessorCanWrite_passes() {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID))
                .thenReturn(membership(MembershipRole.PROFESSOR, true, true));

        assertThatCode(() -> service.requireProfessor(COURSE_ID, USER_ID, CourseAccessLevel.WRITE))
                .doesNotThrowAnyException();
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    @ParameterizedTest(name = "requireProfessor(WRITE): {0} lanza ProfessorReadOnlyException")
    @MethodSource("readOnlyProfessorMemberships")
    @DisplayName("requireProfessor(WRITE): un profesor que solo puede leer se rechaza como solo lectura")
    void requireProfessorWrite_whenReadOnly_throwsReadOnly(String label, CohortMembership membership) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership);

        assertThatThrownBy(() -> service.requireProfessor(COURSE_ID, USER_ID, CourseAccessLevel.WRITE))
                .as(label)
                .isInstanceOf(ProfessorReadOnlyException.class)
                .hasMessage("El docente tiene acceso de solo lectura al curso " + COURSE_ID);
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    @ParameterizedTest(name = "requireProfessor(READ): {0} con can_write=false igual puede leer")
    @MethodSource("readOnlyProfessorMemberships")
    @DisplayName("requireProfessor(READ): un profesor de solo lectura puede leer")
    void requireProfessorRead_whenReadOnly_passes(String label, CohortMembership membership) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership);

        assertThatCode(() -> service.requireProfessor(COURSE_ID, USER_ID, CourseAccessLevel.READ))
                .as(label)
                .doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "requireProfessor: courseId={0}, userId={1} se rechaza sin llamar a Cursos")
    @MethodSource("blankIds")
    @DisplayName("requireProfessor: un id vacío se rechaza antes de llamar a Cursos")
    void requireProfessor_whenBlankId_throwsWithoutCallingCursos(String courseId, String userId) {
        assertThatThrownBy(() -> service.requireProfessor(courseId, userId, CourseAccessLevel.READ))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        verifyNoInteractions(courseCohortClient);
    }

    @ParameterizedTest(name = "requireProfessor({0}): una caída de Cursos se propaga sin envolver")
    @EnumSource(CourseAccessLevel.class)
    @DisplayName("requireProfessor: una caída de Cursos propaga la misma CourseServiceUnavailableException")
    void requireProfessor_whenCursosUnavailable_propagatesSameException(CourseAccessLevel level) {
        CourseServiceUnavailableException outage = new CourseServiceUnavailableException();
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenThrow(outage);

        assertThatThrownBy(() -> service.requireProfessor(COURSE_ID, USER_ID, level)).isSameAs(outage);
    }

    @ParameterizedTest(name = "requireProfessor({0}): a writing GESTOR is still not assigned")
    @EnumSource(CourseAccessLevel.class)
    @DisplayName("requireProfessor: a GESTOR with can_write is still denied; only the staff gate admits it")
    void requireProfessor_whenWritingGestor_staysDeniedOutsideAuctions(CourseAccessLevel level) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID))
                .thenReturn(membership(MembershipRole.GESTOR, true, true));

        assertThatThrownBy(() -> service.requireProfessor(COURSE_ID, USER_ID, level))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        assertThatCode(() -> service.requireAuctionStaff(COURSE_ID, USER_ID, level, GESTOR_ROLES))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "requireCourseStaff({0}): a GESTOR manages the cohorts it is GESTOR of")
    @EnumSource(CourseAccessLevel.class)
    @DisplayName("requireCourseStaff: a GESTOR membership with the GESTOR role passes, as the GESTOR pack grants")
    void requireCourseStaff_whenGestorOfTheCohort_passes(CourseAccessLevel level) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID))
                .thenReturn(membership(MembershipRole.GESTOR, true, true));

        assertThatCode(() -> service.requireCourseStaff(COURSE_ID, USER_ID, level, GESTOR_ROLES))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "requireCourseStaff({0}): a GESTOR role without a GESTOR membership is denied")
    @EnumSource(value = MembershipRole.class, names = {"PROFESSOR", "STUDENT"})
    @DisplayName("requireCourseStaff: the GESTOR role never passes on another membership role")
    void requireCourseStaff_whenGestorRoleOnAnotherMembership_isDenied(MembershipRole role) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership(role, true, true));

        assertThatThrownBy(() -> service.requireCourseStaff(COURSE_ID, USER_ID, CourseAccessLevel.READ, GESTOR_ROLES))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
    }

    @Test
    @DisplayName("requireCourseStaff(WRITE): a GESTOR without an explicit can_write is read-only")
    void requireCourseStaffWrite_whenGestorWithoutCanWrite_isReadOnly() {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID))
                .thenReturn(membership(MembershipRole.GESTOR, true, null));

        assertThatThrownBy(() -> service.requireCourseStaff(COURSE_ID, USER_ID, CourseAccessLevel.WRITE, GESTOR_ROLES))
                .isInstanceOf(ProfessorReadOnlyException.class);
    }

    @ParameterizedTest(name = "requireAuctionStaff(READ): {0} passes")
    @EnumSource(value = MembershipRole.class, names = {"PROFESSOR", "PROFESSOR_READ_ONLY", "GESTOR"})
    @DisplayName("requireAuctionStaff(READ): PROFESSOR, PROFESSOR_READ_ONLY and GESTOR with can_read pass")
    void requireAuctionStaffRead_whenStaffCanRead_passes(MembershipRole role) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership(role, true, false));

        assertThatCode(() -> service.requireAuctionStaff(COURSE_ID, USER_ID, CourseAccessLevel.READ, matchingRoles(role)))
                .doesNotThrowAnyException();
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    @ParameterizedTest(name = "requireAuctionStaff(WRITE): {0} with can_write=true passes")
    @EnumSource(value = MembershipRole.class, names = {"PROFESSOR", "GESTOR"})
    @DisplayName("requireAuctionStaff(WRITE): PROFESSOR and GESTOR with can_write=true pass")
    void requireAuctionStaffWrite_whenStaffCanWrite_passes(MembershipRole role) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership(role, true, true));

        assertThatCode(() -> service.requireAuctionStaff(COURSE_ID, USER_ID, CourseAccessLevel.WRITE, matchingRoles(role)))
                .doesNotThrowAnyException();
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    /**
     * Auction staff who may read but not write: (label, membership).
     *
     * @return the read-only cases
     */
    static Stream<Arguments> readOnlyAuctionStaffMemberships() {
        return Stream.concat(readOnlyProfessorMemberships(), Stream.of(
                arguments("GESTOR with can_write=false", membership(MembershipRole.GESTOR, true, false)),
                arguments("GESTOR without can_write (null)", membership(MembershipRole.GESTOR, true, null))));
    }

    @ParameterizedTest(name = "requireAuctionStaff(WRITE): {0} throws ProfessorReadOnlyException")
    @MethodSource("readOnlyAuctionStaffMemberships")
    @DisplayName("requireAuctionStaff(WRITE): staff who may only read is rejected as read-only")
    void requireAuctionStaffWrite_whenReadOnly_throwsReadOnly(String label, CohortMembership membership) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership);

        Set<UserRole> roles = matchingRoles(membership.role());

        assertThatThrownBy(() -> service.requireAuctionStaff(COURSE_ID, USER_ID, CourseAccessLevel.WRITE, roles))
                .as(label)
                .isInstanceOf(ProfessorReadOnlyException.class)
                .hasMessage("El docente tiene acceso de solo lectura al curso " + COURSE_ID);
        assertThatCode(() -> service.requireAuctionStaff(COURSE_ID, USER_ID, CourseAccessLevel.READ, roles))
                .as(label)
                .doesNotThrowAnyException();
    }

    /**
     * Memberships that may not read auctions, with both access levels: (label, level, membership).
     *
     * @return the rejected cases
     */
    static Stream<Arguments> rejectedAuctionStaffWithLevels() {
        return Stream.of(
                arguments("not a member (404)", CohortMembershipFixtures.none()),
                arguments("role null", membership(null, true, true)),
                arguments("STUDENT", membership(MembershipRole.STUDENT, true, true)),
                arguments("GESTOR with can_read=false", membership(MembershipRole.GESTOR, false, true)),
                arguments("PROFESSOR with can_read=false", membership(MembershipRole.PROFESSOR, false, true)))
                .flatMap(args -> Stream.of(CourseAccessLevel.values())
                        .map(level -> arguments(args.get()[0], level, args.get()[1])));
    }

    @ParameterizedTest(name = "requireAuctionStaff({1}): {0} throws ProfessorNotAssignedToCourseException")
    @MethodSource("rejectedAuctionStaffWithLevels")
    @DisplayName("requireAuctionStaff: without staff read access the user is not assigned, in READ and WRITE")
    void requireAuctionStaff_whenCannotRead_throwsNotAssigned(String label, CourseAccessLevel level,
                                                              CohortMembership membership) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership);

        assertThatThrownBy(() -> service.requireAuctionStaff(COURSE_ID, USER_ID, level, BOTH_ROLES))
                .as(label)
                .isInstanceOf(ProfessorNotAssignedToCourseException.class)
                .hasMessage("El docente no está asignado al curso " + COURSE_ID);
        verify(courseCohortClient).findMembership(COURSE_ID, USER_ID);
        verifyNoMoreInteractions(courseCohortClient);
    }

    @ParameterizedTest(name = "requireAuctionStaff: courseId={0}, userId={1} is rejected without calling Cursos")
    @MethodSource("blankIds")
    @DisplayName("requireAuctionStaff: a blank id is rejected before calling Cursos")
    void requireAuctionStaff_whenBlankId_throwsWithoutCallingCursos(String courseId, String userId) {
        assertThatThrownBy(() -> service.requireAuctionStaff(courseId, userId, CourseAccessLevel.WRITE, BOTH_ROLES))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
        verifyNoInteractions(courseCohortClient);
    }

    @ParameterizedTest(name = "requireAuctionStaff({0}): membership {1} with gateway roles {2} is not assigned")
    @CsvSource({
            "READ, GESTOR, PROFESSOR", "WRITE, GESTOR, PROFESSOR",
            "READ, PROFESSOR, GESTOR", "WRITE, PROFESSOR, GESTOR",
            "READ, PROFESSOR_READ_ONLY, GESTOR"})
    @DisplayName("requireAuctionStaff: a membership role the gateway roles do not match is not assigned")
    void requireAuctionStaff_whenRolesDoNotMatch_throwsNotAssigned(CourseAccessLevel level, MembershipRole role,
                                                                   UserRole gatewayRole) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership(role, true, true));

        assertThatThrownBy(() -> service.requireAuctionStaff(COURSE_ID, USER_ID, level, Set.of(gatewayRole)))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class)
                .hasMessage("El docente no está asignado al curso " + COURSE_ID);
    }

    @ParameterizedTest(name = "requireAuctionStaff: gateway roles PROFESSOR and GESTOR accept the {0} membership")
    @EnumSource(value = MembershipRole.class, names = {"PROFESSOR", "GESTOR"})
    @DisplayName("requireAuctionStaff: a caller carrying both roles is accepted with either membership")
    void requireAuctionStaff_whenBothRoles_acceptsEitherMembership(MembershipRole role) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID)).thenReturn(membership(role, true, true));

        assertThatCode(() -> service.requireAuctionStaff(COURSE_ID, USER_ID, CourseAccessLevel.WRITE, BOTH_ROLES))
                .doesNotThrowAnyException();
    }

    @ParameterizedTest(name = "requireAuctionStaff({0}): gateway roles without staff are not assigned")
    @EnumSource(CourseAccessLevel.class)
    @DisplayName("requireAuctionStaff: gateway roles without PROFESSOR or GESTOR match no membership")
    void requireAuctionStaff_whenNoStaffRole_throwsNotAssigned(CourseAccessLevel level) {
        when(courseCohortClient.findMembership(COURSE_ID, USER_ID))
                .thenReturn(membership(MembershipRole.PROFESSOR, true, true));

        assertThatThrownBy(() -> service.requireAuctionStaff(COURSE_ID, USER_ID, level, Set.of(UserRole.STUDENT)))
                .isInstanceOf(ProfessorNotAssignedToCourseException.class);
    }

    /**
     * The gateway roles that match a membership role.
     *
     * @param role membership role reported by Cursos
     * @return the matching gateway roles
     */
    private static Set<UserRole> matchingRoles(MembershipRole role) {
        return role == MembershipRole.GESTOR ? GESTOR_ROLES : Set.of(UserRole.PROFESSOR);
    }
}
