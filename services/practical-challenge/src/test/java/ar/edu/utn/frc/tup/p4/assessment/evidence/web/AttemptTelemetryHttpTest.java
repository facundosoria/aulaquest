package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentEventPayloadService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentEvidenceSummaryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentTimelineQueryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptEnvironmentModePort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptTelemetryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessAuditService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TelemetryAdmission;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.TelemetryQueryException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.TelemetryProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;
import ar.edu.utn.frc.tup.p4.authz.AuthzAutoConfiguration;
import ar.edu.utn.frc.tup.p4.config.AuthzConfiguration;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorEvidenceQueryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.util.Optional;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.ATTEMPT;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.START;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.empty;
import static ar.edu.utn.frc.tup.p4.assessment.evidence.TelemetryFixtures.limits;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Runs the real professor/course access policy for the additive endpoint. */
@WebMvcTest(EvidenceReadController.class)
@ImportAutoConfiguration({SecurityFilterAutoConfiguration.class, AuthzAutoConfiguration.class})
@Import({SecurityConfig.class, GatewayIdentityFilter.class, EvidenceExceptionHandler.class,
        TeachingCourseAccessPolicy.class, EvidenceAccessPolicy.class, TelemetryAdmission.class,
        AuthzConfiguration.class})
class AttemptTelemetryHttpTest {
    private static final String COHORT = "22222222-2222-2222-2222-222222222222";
    private static final String PATH = "/api/practical-challenge/assessment/attempts/" + ATTEMPT + "/evidence/telemetry";
    @Autowired private MockMvc mvc;
    @Autowired private TelemetryAdmission admission;
    @MockitoBean private AssessmentEvidenceSummaryService summary;
    @MockitoBean private AssessmentTimelineQueryService timeline;
    @MockitoBean private AssessmentEventPayloadService payload;
    @MockitoBean private TeachingMembershipPort membership;
    @MockitoBean private EvidenceAccessAuditService audit;
    @MockitoBean private AttemptEnvironmentModePort environment;
    @MockitoBean private AssessmentProperties properties;
    @MockitoBean private AttemptJpaRepository attempts;
    @MockitoBean private ClientIpResolver ips;
    @MockitoBean private TutorEvidenceQueryService tutor;
    @MockitoBean private AttemptTelemetryService query;

    @TestConfiguration
    @EnableWebSecurity
    static class SecuritySlice {
        @Bean TelemetryProperties telemetryProperties() {
            return limits();
        }
    }

    @BeforeEach
    void authorizedFixture() {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT)
                .courseCohortId(COHORT).build()));
        when(membership.teachingMembershipOf(COHORT, "20000000-0000-4000-8000-000000000005")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(COHORT, "20000000-0000-4000-8000-000000000005",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
        when(properties.enabled()).thenReturn(true);
        when(query.read(ATTEMPT, null, null, null)).thenReturn(empty());
    }

    @Test
    void emptyAuthorizedReadIsAuditedAndNeverCached() throws Exception {
        mvc.perform(professor()).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andExpect(jsonPath("series").isEmpty()).andExpect(jsonPath("spans").isEmpty())
                .andExpect(jsonPath("projection_version").value("1"))
                .andExpect(jsonPath("may_receive_late_events").value(true));
        verify(audit).granted(new EvidenceAccessAuditService.Read(ATTEMPT, "20000000-0000-4000-8000-000000000005", "ROLE_PROFESSOR",
                "TELEMETRY", null, 0, null));
        verifyNoInteractions(summary, timeline, payload, tutor);
    }

    @Test
    void bindsOnlySnakeCaseRangeAndBucket() throws Exception {
        when(query.read(ATTEMPT, START.toString(), START.plusSeconds(10).toString(), 5)).thenReturn(empty());
        mvc.perform(professor().param("from_ts", START.toString()).param("to_ts", START.plusSeconds(10).toString())
                .param("bucket_seconds", "5")).andExpect(status().isOk());
        verify(query).read(ATTEMPT, START.toString(), START.plusSeconds(10).toString(), 5);
    }

    @Test
    void absentIdentityAndStudentNeverReachReadOrAudit() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, "10000000-0000-4000-8000-000000000003").header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                .header(IdentityHeaders.USER_ROLES, "STUDENT")).andExpect(status().isForbidden());
        verifyNoInteractions(query, audit);
    }

    @Test
    void courseDenialAndUnavailableCourseFailClosedEvenForEmptyReads() throws Exception {
        when(membership.teachingMembershipOf(COHORT, "20000000-0000-4000-8000-000000000005")).thenReturn(Optional.empty());
        mvc.perform(professor()).andExpect(status().isForbidden());
        verify(audit).denied(any());
        when(membership.teachingMembershipOf(COHORT, "20000000-0000-4000-8000-000000000005"))
                .thenThrow(new TeachingMembershipUnavailableException(new IllegalStateException("course unavailable")));
        mvc.perform(professor()).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(query);
        verify(audit, never()).granted(any());
    }

    @Test
    void missingAttemptAndDisabledEnvironmentNeverRead() throws Exception {
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.empty());
        mvc.perform(professor()).andExpect(status().isNotFound());
        authorizedFixture();
        when(properties.enabled()).thenReturn(false);
        when(environment.modeOf(ATTEMPT)).thenReturn(AttemptEnvironmentModePort.EnvironmentMode.LEGACY);
        mvc.perform(professor()).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(query);
    }

    @Test
    void auditFailureDeniesSuccessAndReleasesAdmission() throws Exception {
        doThrow(new IllegalStateException("audit unavailable")).when(audit).granted(any());
        for (int index = 0; index < 3; index++) {
            // The global advice answers 500 without the cause; a leaked admission would answer 429 instead.
            mvc.perform(professor()).andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                    .andExpect(content().string(not(containsString("audit unavailable"))));
        }
    }

    @ParameterizedTest
    @EnumSource(TelemetryQueryException.Code.class)
    void typedFailuresHaveSafeDetailsAndRetryPolicy(TelemetryQueryException.Code code) throws Exception {
        when(query.read(eq(ATTEMPT), any(), any(), any())).thenThrow(new TelemetryQueryException(code));
        int expected = switch (code) {
            case INVALID_RANGE, INVALID_BUCKET -> 400;
            case BUDGET_EXCEEDED -> 422;
            case BUSY -> 429;
            case UNAVAILABLE -> 503;
        };
        var result = mvc.perform(professor()).andExpect(status().is(expected))
                .andExpect(header().string("Cache-Control", "private, no-store"));
        if (expected == 429 || expected == 503) {
            result.andExpect(header().string("Retry-After", "1"));
        }
        verify(audit, never()).granted(any());
    }

    @Test
    void rejectsNonIntegerBucketsWithTyped400() throws Exception {
        mvc.perform(professor().param("bucket_seconds", "bad")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("type").value("https://tpi.utn.frc/errors/invalid-telemetry-bucket"));
    }

    @Test
    void saturationRejectsBeforeAddingRemoteOrAuditWork() throws Exception {
        try (var first = admission.acquire("20000000-0000-4000-8000-000000000005"); var second = admission.acquire("20000000-0000-4000-8000-000000000005")) {
            mvc.perform(professor()).andExpect(status().isTooManyRequests())
                    .andExpect(header().string("Retry-After", "1"));
            verifyNoInteractions(query, membership, audit);
        }
    }

    private MockHttpServletRequestBuilder professor() {
        return get(PATH).header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, "20000000-0000-4000-8000-000000000005").header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR");
    }
}
