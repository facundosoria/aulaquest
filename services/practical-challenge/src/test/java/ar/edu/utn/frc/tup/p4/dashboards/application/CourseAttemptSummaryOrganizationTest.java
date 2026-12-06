package ar.edu.utn.frc.tup.p4.dashboards.application;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AssessmentAccessDeniedException;
import ar.edu.utn.frc.tup.p4.config.MultiOrgMode;
import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.config.OrganizationProperties;
import ar.edu.utn.frc.tup.p4.config.ServiceTokenClient;
import ar.edu.utn.frc.tup.p4.authz.ResourceNotFoundException;
import ar.edu.utn.frc.tup.p4.dashboards.infrastructure.CourseAttemptSummaryRepository;
import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

import java.time.Clock;
import java.util.UUID;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Course ownership is established by the tenant-scoped Courses operation, never the caller header alone. */
class CourseAttemptSummaryOrganizationTest {
    private static final String COURSE = "11111111-1111-4111-8111-111111111111";
    private static final UUID ORGANIZATION = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final String PATH = "/api/course/course-cohorts/" + COURSE + "?organization_id=" + ORGANIZATION;
    @RegisterExtension
    static WireMockExtension courses = WireMockExtension.newInstance().options(wireMockConfig().dynamicPort()).build();
    private final CourseAttemptSummaryRepository repository = mock(CourseAttemptSummaryRepository.class);
    private final TeachingCourseAccessPolicy teaching = mock(TeachingCourseAccessPolicy.class);
    private final OrganizationAccess access = mock(OrganizationAccess.class);
    private final ServiceTokenClient tokens = mock(ServiceTokenClient.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);

    @ParameterizedTest
    @ValueSource(strings = {"admin-1", "gestor-1"})
    void foreignOrMissingCourseIsHiddenBeforeAnyAggregate(String caller) {
        courses.stubFor(get(urlEqualTo(PATH)).willReturn(aResponse().withStatus(404)));
        try (var context = context(MultiOrgMode.ON)) {
            assertThatThrownBy(() -> context.getBean(CourseAttemptSummaryService.class).summarize(COURSE, caller, true))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(repository, teaching, transactions);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"admin-1", "gestor-1"})
    void ownEmptyCourseDoesNotRequireStaffTeachingAssignment(String caller) {
        respond(COURSE);
        try (var context = context(MultiOrgMode.ON)) {
            assertThat(context.getBean(CourseAttemptSummaryService.class).summarize(COURSE, caller, true).status())
                    .isEqualTo("NO_DATA");
            verify(repository).countByChallenge(COURSE, ORGANIZATION);
            verifyNoInteractions(teaching);
            courses.verify(getRequestedFor(urlEqualTo(PATH)).withHeader("Authorization", equalTo("Bearer token")));
        }
    }

    @Test
    void mismatchedCourseResponseNeverGrantsAccess() {
        respond("22222222-2222-4222-8222-222222222222");
        try (var context = context(MultiOrgMode.ON)) {
            assertThatThrownBy(() -> context.getBean(CourseAttemptSummaryService.class).summarize(COURSE, "admin-1", true))
                    .isInstanceOf(ResourceNotFoundException.class);
            verifyNoInteractions(repository);
        }
    }

    @Test
    void validatesCoursesOwnershipBeforeOpeningTheReadOnlyAggregateTransaction() {
        respond(COURSE);
        when(transactions.getTransaction(any())).thenAnswer(invocation -> {
            courses.verify(1, getRequestedFor(urlEqualTo(PATH)));
            return mock(TransactionStatus.class);
        });
        try (var context = context(MultiOrgMode.ON)) {
            assertThat(context.getBean(CourseAttemptSummaryService.class).summarize(COURSE, "admin-1", true).status())
                    .isEqualTo("NO_DATA");
            verify(transactions).getTransaction(argThat(TransactionDefinition::isReadOnly));
            verify(transactions).commit(any());
        }
    }

    @Test
    void assignedProfessorStillReadsOwnCourse() {
        respond(COURSE);
        when(teaching.isActiveTeacherOf("prof-1", COURSE)).thenReturn(true);
        try (var context = context(MultiOrgMode.ON)) {
            assertThat(context.getBean(CourseAttemptSummaryService.class).summarize(COURSE, "prof-1", false).status())
                    .isEqualTo("NO_DATA");
            verify(teaching).isActiveTeacherOf("prof-1", COURSE);
            courses.verify(getRequestedFor(urlEqualTo(PATH)));
        }
    }

    @Test
    void legacyOffModeStillConfirmsCourseOwnership() {
        respond(COURSE);
        try (var context = context(MultiOrgMode.OFF)) {
            assertThat(context.getBean(CourseAttemptSummaryService.class).summarize(COURSE, "admin-1", true).status())
                    .isEqualTo("NO_DATA");
            courses.verify(getRequestedFor(urlEqualTo(PATH)));
            verify(access).currentPersonOrganization();
            verify(tokens).token("course-service", "course.cohorts.read", ORGANIZATION);
        }
    }

    @Test
    void legacyShadowModeHidesForeignCourse() {
        courses.stubFor(get(urlEqualTo(PATH)).willReturn(aResponse().withStatus(404)));
        try (var context = context(MultiOrgMode.SHADOW)) {
            assertThatThrownBy(() -> context.getBean(CourseAttemptSummaryService.class)
                    .summarize(COURSE, "gestor-1", true)).isInstanceOf(ResourceNotFoundException.class);
            courses.verify(getRequestedFor(urlEqualTo(PATH)));
            verifyNoInteractions(repository);
        }
    }

    @Test
    void professorStillNeedsAnAssignmentInOwnOrganization() {
        respond(COURSE);
        try (var context = context(MultiOrgMode.ON)) {
            assertThatThrownBy(() -> context.getBean(CourseAttemptSummaryService.class)
                    .summarize(COURSE, "prof-other", false)).isInstanceOf(AssessmentAccessDeniedException.class);
            verifyNoInteractions(repository);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {403, 500})
    void rejectedScopeAndUpstreamFailureAreUnavailableWithoutAggregates(int status) {
        courses.stubFor(get(urlEqualTo(PATH)).willReturn(aResponse().withStatus(status)));
        try (var context = context(MultiOrgMode.ON)) {
            assertThatThrownBy(() -> context.getBean(CourseAttemptSummaryService.class)
                    .summarize(COURSE, "admin-1", true)).isInstanceOf(ResponseStatusException.class)
                    .satisfies(failure -> assertThat(((ResponseStatusException) failure).getStatusCode().value())
                            .isEqualTo(503));
            verifyNoInteractions(repository);
        }
    }

    @Test
    void unauthorizedRetriesOnlyOnceThenRemainsUnavailable() {
        courses.stubFor(get(urlEqualTo(PATH)).willReturn(aResponse().withStatus(401)));
        try (var context = context(MultiOrgMode.ON)) {
            assertThatThrownBy(() -> context.getBean(CourseAttemptSummaryService.class)
                    .summarize(COURSE, "admin-1", true)).isInstanceOf(ResponseStatusException.class);
            verify(tokens).invalidate("course-service", "course.cohorts.read", ORGANIZATION);
            courses.verify(2, getRequestedFor(urlEqualTo(PATH)));
            verifyNoInteractions(repository);
        }
    }

    @Test
    void missingOrganizationNeverMakesAnUnscopedCoursesRequest() {
        try (var context = context(MultiOrgMode.ON)) {
            when(access.currentPersonOrganization()).thenThrow(new ResourceNotFoundException());
            assertThatThrownBy(() -> context.getBean(CourseAttemptSummaryService.class)
                    .summarize(COURSE, "admin-1", true)).isInstanceOf(ResourceNotFoundException.class);
            courses.verify(0, getRequestedFor(anyUrl()));
            verifyNoInteractions(repository);
        }
    }

    private void respond(String id) {
        courses.stubFor(get(urlEqualTo(PATH)).willReturn(okJson("{\"id\":\"" + id + "\"}")));
    }

    private AnnotationConfigApplicationContext context(MultiOrgMode mode) {
        when(access.currentPersonOrganization()).thenReturn(ORGANIZATION);
        when(tokens.token("course-service", "course.cohorts.read", ORGANIZATION)).thenReturn("token");
        var context = new AnnotationConfigApplicationContext();
        context.registerBean(CourseAttemptSummaryRepository.class, () -> repository);
        context.registerBean(TeachingCourseAccessPolicy.class, () -> teaching);
        context.registerBean(Clock.class, Clock::systemUTC);
        context.registerBean(OrganizationAccess.class, () -> access);
        context.registerBean(OrganizationProperties.class, () -> new OrganizationProperties(mode));
        context.registerBean("courseRestClient", RestClient.class,
                () -> RestClient.builder().baseUrl(courses.baseUrl()).build());
        context.registerBean(ServiceTokenClient.class, () -> tokens);
        context.registerBean(PlatformTransactionManager.class, () -> transactions);
        context.registerBean(CourseAttemptSummaryService.class);
        context.refresh();
        return context;
    }
}
