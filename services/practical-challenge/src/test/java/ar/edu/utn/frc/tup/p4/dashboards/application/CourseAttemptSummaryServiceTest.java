package ar.edu.utn.frc.tup.p4.dashboards.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.dashboards.infrastructure.CourseAttemptSummaryRepository;
import ar.edu.utn.frc.tup.p4.dashboards.infrastructure.CourseAttemptSummaryRepository.ChallengeCounts;
import ar.edu.utn.frc.tup.p4.dashboards.infrastructure.CourseAttemptSummaryRepository.ChallengeScore;
import ar.edu.utn.frc.tup.p4.dashboards.infrastructure.CourseAttemptSummaryRepository.SubmissionTimes;
import ar.edu.utn.frc.tup.p4.dashboards.web.dto.CourseAttemptSummaryResponse;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.config.OrganizationProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Aggregation and authorization rules of the course attempt dashboard. */
class CourseAttemptSummaryServiceTest {

    private static final String COURSE = "11111111-1111-4111-8111-111111111111";
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final String COURSE_PATH = "/api/course/course-cohorts/" + COURSE
            + "?organization_id=" + ORGANIZATION;
    private static final Instant NOW = Instant.parse("2026-10-24T12:00:00Z");
    private static final Instant START = Instant.parse("2026-10-20T10:00:00Z");

    private final CourseAttemptSummaryRepository repository = mock(CourseAttemptSummaryRepository.class);
    private final TeachingCourseAccessPolicy teaching = mock(TeachingCourseAccessPolicy.class);
    private final org.springframework.transaction.PlatformTransactionManager transactions =
            mock(org.springframework.transaction.PlatformTransactionManager.class);
    private final OrganizationAccess organizationAccess = mock(OrganizationAccess.class);
    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    @RegisterExtension
    static WireMockExtension courses = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();
    private CourseAttemptSummaryService service;

    @BeforeEach
    void configuresTheReadTransaction() {
        courses.resetAll();
        courses.stubFor(get(urlEqualTo(COURSE_PATH)).willReturn(okJson("{\"id\":\"" + COURSE + "\"}")));
        when(organizationAccess.currentPersonOrganization()).thenReturn(ORGANIZATION);
        when(organizationAccess.currentServiceOrganization()).thenReturn(ORGANIZATION);
        when(tokens.token("course-service", "course.cohorts.read", ORGANIZATION)).thenReturn("token");
        service = new CourseAttemptSummaryService(repository, teaching, Clock.fixed(NOW, ZoneOffset.UTC),
                organizationAccess, new OrganizationProperties(null),
                RestClient.builder().baseUrl(courses.baseUrl()).build(), tokens);
        service.setTransactions(transactions);
    }

    @Test
    void checksTeachingMembershipBeforeOpeningTheAggregateTransaction() {
        when(teaching.isActiveTeacherOf("prof-1", COURSE)).thenReturn(true);
        service.summarize(COURSE, "prof-1", false);
        var order = org.mockito.Mockito.inOrder(teaching, transactions, repository);
        order.verify(teaching).isActiveTeacherOf("prof-1", COURSE);
        order.verify(transactions).getTransaction(any());
        order.verify(repository).countByChallenge(COURSE, ORGANIZATION);
    }

    @Test
    void aggregatesTheCourseFigures() {
        List<ChallengeCounts> rows = List.of(counts("c-1", 60, 48, 3), counts("c-2", 60, 48, 6));
        List<ChallengeScore> scores = List.of(score("c-1", 72.14));
        List<SubmissionTimes> submissions = List.of(times(60), times(120), times(240));
        when(teaching.isActiveTeacherOf("prof-1", COURSE)).thenReturn(true);
        when(repository.countByChallenge(COURSE, ORGANIZATION)).thenReturn(rows);
        when(repository.countPendingReview(any(), any(), any())).thenReturn(14L);
        when(repository.countTutorInteractions(COURSE, ORGANIZATION)).thenReturn(540L);
        when(repository.countTutorStudents(COURSE, ORGANIZATION)).thenReturn(31L);
        when(repository.countTutorAttempts(COURSE, ORGANIZATION)).thenReturn(38L);
        when(repository.averageScoreByChallenge(any(), any(), any())).thenReturn(scores);
        when(repository.submissionTimes(COURSE, ORGANIZATION)).thenReturn(submissions);

        CourseAttemptSummaryResponse response = service.summarize(COURSE, "prof-1", false);

        assertThat(response.status()).isEqualTo("AVAILABLE");
        assertThat(response.generatedAt()).isEqualTo(NOW);
        assertThat(response.attempts()).isEqualTo(new CourseAttemptSummaryResponse.Attempts(120, 96, 24, 9, 14));
        assertThat(response.timeToSubmitMinutes().average()).isEqualTo(140.0);
        assertThat(response.timeToSubmitMinutes().median()).isEqualTo(120.0);
        assertThat(response.tutor()).isEqualTo(new CourseAttemptSummaryResponse.Tutor(31, 38, 540, 4.5));
        assertThat(response.challenges()).extracting(CourseAttemptSummaryResponse.ChallengeFigures::averageScore)
                .containsExactly(72.1, null);
    }

    @Test
    void theCourseSummaryCountsPendingAiAndFallbacks() {
        when(teaching.isActiveTeacherOf("prof-1", COURSE)).thenReturn(true);
        var firstCounts = counts("c-1", 10, 10, 0);
        var secondCounts = counts("c-2", 10, 10, 0);
        var pendingTotal = total("c-1", 4);
        var reviewTotal = total("c-1", 1);
        var fallbackTotal = total("c-2", 7);
        when(repository.countByChallenge(COURSE, ORGANIZATION)).thenReturn(List.of(firstCounts, secondCounts));
        when(repository.submissionTimes(COURSE, ORGANIZATION)).thenReturn(List.of());
        when(repository.aiPendingByChallenge(COURSE, ORGANIZATION)).thenReturn(List.of(pendingTotal));
        when(repository.aiReviewRequiredByChallenge(COURSE, ORGANIZATION)).thenReturn(List.of(reviewTotal));
        when(repository.teacherKeyFallbacksByChallenge(COURSE, NOW.minus(java.time.Duration.ofDays(30)), ORGANIZATION))
                .thenReturn(List.of(fallbackTotal));

        CourseAttemptSummaryResponse response = service.summarize(COURSE, "prof-1", false);

        var first = response.challenges().get(0);
        var second = response.challenges().get(1);
        assertThat(first.aiPending()).isEqualTo(4);
        assertThat(first.aiReviewRequired()).isEqualTo(1);
        assertThat(first.teacherKeyFallbacks()).isZero();
        assertThat(second.aiPending()).isZero();
        assertThat(second.aiReviewRequired()).isZero();
        assertThat(second.teacherKeyFallbacks()).isEqualTo(7);
    }

    private static CourseAttemptSummaryRepository.ChallengeTotal total(String challenge, long count) {
        var row = mock(CourseAttemptSummaryRepository.ChallengeTotal.class);
        when(row.getChallengeId()).thenReturn(challenge);
        when(row.getTotal()).thenReturn(count);
        return row;
    }

    @Test
    void aServiceReadsTheCourseOfItsOrganizationWithoutAPerson() {
        List<ChallengeCounts> rows = List.of(counts("c-1", 2, 2, 1));
        when(repository.countByChallenge(COURSE, ORGANIZATION)).thenReturn(rows);
        when(repository.countTutorAttempts(COURSE, ORGANIZATION)).thenReturn(1L);
        when(repository.submissionTimes(COURSE, ORGANIZATION)).thenReturn(List.of());

        CourseAttemptSummaryResponse response = service.summarizeForService(COURSE);

        assertThat(response.attempts().late()).isEqualTo(1);
        assertThat(response.tutor().attemptsUsing()).isEqualTo(1);
        org.mockito.Mockito.verifyNoInteractions(teaching);
        courses.verify(1, com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor(urlEqualTo(COURSE_PATH)));
    }

    @Test
    void medianOfAnEvenSampleIsTheMiddlePairMean() {
        List<ChallengeCounts> rows = List.of(counts("c-1", 2, 2, 0));
        List<SubmissionTimes> submissions = List.of(times(10), times(30));
        when(repository.countByChallenge(COURSE, ORGANIZATION)).thenReturn(rows);
        when(repository.submissionTimes(COURSE, ORGANIZATION)).thenReturn(submissions);

        CourseAttemptSummaryResponse response = service.summarize(COURSE, "admin-1", true);

        assertThat(response.timeToSubmitMinutes().median()).isEqualTo(20.0);
    }

    @Test
    void courseWithoutAttemptsHasNoData() {
        when(repository.countByChallenge(COURSE, ORGANIZATION)).thenReturn(List.of());

        CourseAttemptSummaryResponse response = service.summarize(COURSE, "gestor-1", true);

        assertThat(response.status()).isEqualTo("NO_DATA");
        assertThat(response.timeToSubmitMinutes()).isNull();
        assertThat(response.tutor().averagePerAttempt()).isNull();
        assertThat(response.challenges()).isEmpty();
    }

    @Test
    void staffSkipsTheTeachingCheckButAProfessorNeedsIt() {
        when(repository.countByChallenge(anyString(), any())).thenReturn(List.of());
        service.summarize(COURSE, "admin-1", true);
        verify(teaching, never()).isActiveTeacherOf(any(), any());

        when(teaching.isActiveTeacherOf("prof-2", COURSE)).thenReturn(false);
        assertThatThrownBy(() -> service.summarize(COURSE, "prof-2", false))
                .isInstanceOf(AssessmentAccessDeniedException.class);
    }

    private static ChallengeCounts counts(String id, long attempts, long submitted, long late) {
        ChallengeCounts row = mock(ChallengeCounts.class);
        when(row.getChallengeId()).thenReturn(id);
        when(row.getAttempts()).thenReturn(attempts);
        when(row.getSubmitted()).thenReturn(submitted);
        when(row.getLate()).thenReturn(late);
        return row;
    }

    private static ChallengeScore score(String id, double value) {
        ChallengeScore row = mock(ChallengeScore.class);
        when(row.getChallengeId()).thenReturn(id);
        when(row.getAverageScore()).thenReturn(value);
        return row;
    }

    private static SubmissionTimes times(long minutes) {
        SubmissionTimes row = mock(SubmissionTimes.class);
        when(row.getStartedAt()).thenReturn(START);
        when(row.getSubmittedAt()).thenReturn(START.plusSeconds(minutes * 60));
        return row;
    }
}
