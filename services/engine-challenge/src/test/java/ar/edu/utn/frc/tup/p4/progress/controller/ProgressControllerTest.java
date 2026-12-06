package ar.edu.utn.frc.tup.p4.progress.controller;

import ar.edu.utn.frc.tup.p4.progress.model.CourseChallengeAttemptFilter;
import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.platform.security.GatewayPrincipal;
import ar.edu.utn.frc.tup.p4.progress.service.CourseAttemptQueries;
import ar.edu.utn.frc.tup.p4.progress.service.OwnAttemptQueries;
import ar.edu.utn.frc.tup.p4.progress.service.ProgressQueries;
import ar.edu.utn.frc.tup.p4.progress.service.StudentDeadlineQueries;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.AttemptDetailResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.CourseAttemptResponse;
import ar.edu.utn.frc.tup.p4.shared.api.attempts.StudentAttemptPageResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.CourseProgressPageResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentChallengeProgressResponse;
import ar.edu.utn.frc.tup.p4.shared.api.progress.StudentDeadlinesResponse;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AcademicResultStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeProgressStatus;
import ar.edu.utn.frc.tup.p4.shared.error.InvalidIdentityException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pruebas unitarias para {@link ProgressController}.
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("ProgressController Unit Tests")
class ProgressControllerTest {

    @Mock
    private ProgressQueries progressQueries;

    @Mock
    private OwnAttemptQueries ownAttemptQueries;

    @Mock
    private CourseAttemptQueries courseAttemptQueries;

    @Mock
    private StudentDeadlineQueries studentDeadlineQueries;

    @InjectMocks
    private ProgressController controller;

    private UUID userId;
    private UUID courseId;
    private UUID challengeId;
    private Authentication auth;

    @BeforeEach
    void setUp() {
        userId = UUID.randomUUID();
        courseId = UUID.randomUUID();
        challengeId = UUID.randomUUID();
        auth = organized(new TestingAuthenticationToken(userId.toString(), "credentials", "ROLE_STUDENT"));
    }

    @Test
    void ownHistoryUsesTheSessionIdentity() {
        StudentAttemptPageResponse expected = new StudentAttemptPageResponse(List.of(), 0, 12, 0, 0);
        when(ownAttemptQueries.getOwnAttempts(eq(userId), eq(List.of("ROLE_STUDENT")),
                any(), eq(null), eq(null), eq(""), any(Pageable.class))).thenReturn(expected);
        assertThat(controller.getOwnAttempts(0, 12, null, null, "", auth).getBody()).isSameAs(expected);
    }

    @Test
    @DisplayName("getCourseProgress: resuelve parametros en ingles correctamente")
    void getCourseProgressResolvesEnglishParameters() {
        StudentChallengeProgressResponse item = new StudentChallengeProgressResponse(
                challengeId, "Challenge 1", ChallengeProgressStatus.COMPLETED, 1, 2, new BigDecimal("85.00"));
        CourseProgressPageResponse expectedPage = new CourseProgressPageResponse(
                courseId, userId, List.of(item), 0, 10, 1L, 1);

        when(progressQueries.getCourseProgress(
                eq(userId), any(Collection.class), any(), eq(courseId), eq(userId), any(Pageable.class)))
                .thenReturn(expectedPage);

        ResponseEntity<CourseProgressPageResponse> response = controller.getCourseProgress(
                courseId, userId, null, 0, 10, auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expectedPage);
    }

    @Test
    @DisplayName("getCourseProgress: resuelve el alumno pedido como alumnoId")
    void getCourseProgressResolvesSpanishStudentParameter() {
        CourseProgressPageResponse expectedPage = new CourseProgressPageResponse(
                courseId, userId, List.of(), 0, 10, 0L, 0);

        when(progressQueries.getCourseProgress(
                eq(userId), any(Collection.class), any(), eq(courseId), eq(userId), any(Pageable.class)))
                .thenReturn(expectedPage);

        ResponseEntity<CourseProgressPageResponse> response = controller.getCourseProgress(
                courseId, null, userId, 0, 10, auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expectedPage);
    }

    @Test
    @DisplayName("getChallengeAttemptHistory: resuelve parametros y devuelve historial exitosamente")
    void getChallengeAttemptHistoryResolvesParametersAndReturnsHistory() {
        AttemptDetailResponse detail = new AttemptDetailResponse(
                UUID.randomUUID(), 1, ChallengeCategory.NORMAL, AttemptStatus.COMPLETED, LocalDateTime.now().minusMinutes(30),
                LocalDateTime.now(), LocalDateTime.now(), 30L, 1800L, new BigDecimal("100.00"),
                new BigDecimal("100.00"), AcademicResultStatus.PASSED, null, false, null, null, null, null, null, null, null, null);

        when(progressQueries.getChallengeAttemptHistory(
                eq(userId), any(Collection.class), any(), eq(challengeId), eq(courseId), eq(userId)))
                .thenReturn(List.of(detail));

        ResponseEntity<List<AttemptDetailResponse>> response = controller.getChallengeAttemptHistory(
                challengeId, courseId, null, userId, null, auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).hasSize(1);
        assertThat(response.getBody().getFirst()).isSameAs(detail);
    }

    @Test
    @DisplayName("getChallengeAttemptHistory: resuelve alias en espanol correctamente")
    void getChallengeAttemptHistoryResolvesSpanishAliases() {
        when(progressQueries.getChallengeAttemptHistory(
                eq(userId), any(Collection.class), any(), eq(challengeId), eq(courseId), eq(userId)))
                .thenReturn(List.of());

        ResponseEntity<List<AttemptDetailResponse>> response = controller.getChallengeAttemptHistory(
                challengeId, null, courseId, null, userId, auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEmpty();
    }

    @Test
    @DisplayName("extractUserId: lanza InvalidIdentityException si Authentication es invalido")
    void extractUserIdThrowsInvalidIdentityExceptionWhenAuthNameIsNotUUID() {
        Authentication invalidAuth = new TestingAuthenticationToken("not-a-uuid", "creds");

        assertThatThrownBy(() -> controller.getCourseProgress(
                courseId, null, null, 0, 10, invalidAuth))
                .isInstanceOf(InvalidIdentityException.class);
    }

    @Test
    @DisplayName("extractRoles: maneja Authentication con authorities nulo retornando lista vacia")
    void extractRolesHandlesNullAuthorities() {
        Authentication mockAuth = org.mockito.Mockito.mock(Authentication.class);
        when(mockAuth.getName()).thenReturn(userId.toString());
        when(mockAuth.getAuthorities()).thenReturn(null);
        when(mockAuth.getDetails()).thenReturn(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));

        when(progressQueries.getChallengeAttemptHistory(
                eq(userId), eq(List.of()), any(), eq(challengeId), eq(courseId), eq(null)))
                .thenReturn(List.of());

        ResponseEntity<List<AttemptDetailResponse>> response = controller.getChallengeAttemptHistory(
                challengeId, courseId, null, null, null, mockAuth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(progressQueries).getChallengeAttemptHistory(
                eq(userId), eq(List.of()), any(), eq(challengeId), eq(courseId), eq(null));
    }

    @Test
    @DisplayName("extractUserId: lanza InvalidIdentityException si Authentication es nulo")
    void extractUserIdThrowsWhenAuthenticationIsNull() {
        assertThatThrownBy(() -> controller.getCourseProgress(
                courseId, null, null, 0, 10, null))
                .isInstanceOf(InvalidIdentityException.class);
    }

    @Test
    @DisplayName("getCourseChallengeAttempts: returns 200 OK with attempts filtered by status")
    void getCourseChallengeAttemptsReturnsAttemptsWithStatusFilter() {
        Authentication profAuth = organized(new TestingAuthenticationToken(userId.toString(), "creds", "ROLE_PROFESSOR"));
        CourseAttemptResponse attempt = new CourseAttemptResponse(
                UUID.randomUUID(), userId, courseId, challengeId, 1, AttemptStatus.COMPLETED,
                LocalDateTime.now().minusMinutes(20), LocalDateTime.now(), LocalDateTime.now(),
                20L, BigDecimal.valueOf(100), BigDecimal.valueOf(100), AcademicResultStatus.PASSED, false, null, null);

        when(courseAttemptQueries.getCourseChallengeAttempts(
                eq(userId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), eq(challengeId), eq(new CourseChallengeAttemptFilter(AttemptStatus.COMPLETED, java.util.Set.of())), eq(PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE))))
                .thenReturn(new PageImpl<>(List.of(attempt)));

        ResponseEntity<List<CourseAttemptResponse>> response = controller.getCourseChallengeAttempts(
                courseId, challengeId, AttemptStatus.COMPLETED, null, 0, CourseAttemptQueries.MAX_PAGE_SIZE, profAuth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsExactly(attempt);
        verify(courseAttemptQueries).getCourseChallengeAttempts(
                eq(userId), eq(List.of("ROLE_PROFESSOR")), any(), eq(courseId), eq(challengeId), eq(new CourseChallengeAttemptFilter(AttemptStatus.COMPLETED, java.util.Set.of())), eq(PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE)));
    }

    @Test
    @DisplayName("getCourseChallengeAttempts: returns 200 OK with all attempts when status filter is null")
    void getCourseChallengeAttemptsReturnsAttemptsWithNullStatusFilter() {
        Authentication adminAuth = organized(new TestingAuthenticationToken(userId.toString(), "creds", "ROLE_ADMIN"));

        when(courseAttemptQueries.getCourseChallengeAttempts(
                eq(userId), eq(List.of("ROLE_ADMIN")), any(), eq(courseId), eq(challengeId), eq(new CourseChallengeAttemptFilter(null, java.util.Set.of())), eq(PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE))))
                .thenReturn(new PageImpl<>(List.of()));

        ResponseEntity<List<CourseAttemptResponse>> response = controller.getCourseChallengeAttempts(
                courseId, challengeId, null, null, 0, CourseAttemptQueries.MAX_PAGE_SIZE, adminAuth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEmpty();
        verify(courseAttemptQueries).getCourseChallengeAttempts(
                eq(userId), eq(List.of("ROLE_ADMIN")), any(), eq(courseId), eq(challengeId), eq(new CourseChallengeAttemptFilter(null, java.util.Set.of())), eq(PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE)));
    }

    @Test
    @DisplayName("getCourseProgress: delegates correctly when invoked with ROLE_GESTOR")
    void getCourseProgressDelegatesCorrectlyForGestor() {
        TestingAuthenticationToken gestorAuth = new TestingAuthenticationToken(userId.toString(), "creds", "ROLE_GESTOR");
        gestorAuth.setDetails(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));
        UUID targetStudent = UUID.randomUUID();
        CourseProgressPageResponse expected = new CourseProgressPageResponse(courseId, targetStudent, List.of(), 0, 10, 0, 0);

        when(progressQueries.getCourseProgress(eq(userId), eq(List.of("ROLE_GESTOR")), eq(TestOrganizations.TEST_ORGANIZATION),
                eq(courseId), eq(targetStudent), any(Pageable.class))).thenReturn(expected);

        ResponseEntity<CourseProgressPageResponse> response = controller.getCourseProgress(
                courseId, targetStudent, null, 0, 10, gestorAuth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
        verify(progressQueries).getCourseProgress(
                eq(userId), eq(List.of("ROLE_GESTOR")), eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId), eq(targetStudent), any(Pageable.class));
    }

    @Test
    @DisplayName("getChallengeAttemptHistory: delegates correctly when invoked with ROLE_GESTOR")
    void getChallengeAttemptHistoryDelegatesCorrectlyForGestor() {
        TestingAuthenticationToken gestorAuth = new TestingAuthenticationToken(userId.toString(), "creds", "ROLE_GESTOR");
        gestorAuth.setDetails(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));
        UUID targetStudent = UUID.randomUUID();

        when(progressQueries.getChallengeAttemptHistory(eq(userId), eq(List.of("ROLE_GESTOR")), eq(TestOrganizations.TEST_ORGANIZATION),
                eq(challengeId), eq(courseId), eq(targetStudent))).thenReturn(List.of());

        ResponseEntity<List<AttemptDetailResponse>> response = controller.getChallengeAttemptHistory(
                challengeId, courseId, null, targetStudent, null, gestorAuth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEmpty();
        verify(progressQueries).getChallengeAttemptHistory(
                eq(userId), eq(List.of("ROLE_GESTOR")), eq(TestOrganizations.TEST_ORGANIZATION), eq(challengeId), eq(courseId), eq(targetStudent));
    }

    @Test
    @DisplayName("getCourseChallengeAttempts: delegates correctly when invoked with ROLE_GESTOR")
    void getCourseChallengeAttemptsDelegatesCorrectlyForGestor() {
        TestingAuthenticationToken gestorAuth = new TestingAuthenticationToken(userId.toString(), "creds", "ROLE_GESTOR");
        gestorAuth.setDetails(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));

        when(courseAttemptQueries.getCourseChallengeAttempts(
                eq(userId), eq(List.of("ROLE_GESTOR")), eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId), eq(challengeId), eq(new CourseChallengeAttemptFilter(AttemptStatus.STARTED, java.util.Set.of())), eq(PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE))))
                .thenReturn(new PageImpl<>(List.of()));

        ResponseEntity<List<CourseAttemptResponse>> response = controller.getCourseChallengeAttempts(
                courseId, challengeId, AttemptStatus.STARTED, null, 0, CourseAttemptQueries.MAX_PAGE_SIZE, gestorAuth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isEmpty();
        verify(courseAttemptQueries).getCourseChallengeAttempts(
                eq(userId), eq(List.of("ROLE_GESTOR")), eq(TestOrganizations.TEST_ORGANIZATION), eq(courseId), eq(challengeId), eq(new CourseChallengeAttemptFilter(AttemptStatus.STARTED, java.util.Set.of())), eq(PageRequest.of(0, CourseAttemptQueries.MAX_PAGE_SIZE)));
    }

    @Test
    @DisplayName("getOwnDeadlines: delegates to StudentDeadlineQueries with session identity and parameters")
    void getOwnDeadlinesDelegatesToService() {
        List<UUID> challenges = List.of(challengeId);
        StudentDeadlinesResponse expected = new StudentDeadlinesResponse(List.of(), Instant.now());

        when(studentDeadlineQueries.getOwnDeadlines(
                eq(userId), any(), eq(TestOrganizations.TEST_ORGANIZATION), eq(challenges), eq(courseId)))
                .thenReturn(expected);

        ResponseEntity<StudentDeadlinesResponse> response = controller.getOwnDeadlines(
                challenges, courseId, auth);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(expected);
        verify(studentDeadlineQueries).getOwnDeadlines(
                eq(userId), any(), eq(TestOrganizations.TEST_ORGANIZATION), eq(challenges), eq(courseId));
    }

    private static Authentication organized(AbstractAuthenticationToken authentication) {
        authentication.setDetails(GatewayPrincipal.user(TestOrganizations.TEST_ORGANIZATION));
        return authentication;
    }
}
