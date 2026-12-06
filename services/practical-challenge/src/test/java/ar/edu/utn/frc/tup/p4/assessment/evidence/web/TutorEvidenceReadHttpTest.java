package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import ar.edu.utn.frc.tup.p4.authz.AuthzProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceReadFilter;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorEvidenceSelection;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.access.domain.exception.TeachingMembershipUnavailableException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentEvidenceSummaryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentTimelineQueryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentEventPayloadService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessAuditService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptEnvironmentModePort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;
import ar.edu.utn.frc.tup.p4.config.GatewayIdentityFilter;
import ar.edu.utn.frc.tup.p4.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.config.SecurityConfig;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorEvidenceQueryService;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorEvidencePage;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorEvidenceItem;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.Instant;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

/** HTTP role, policy, audit and validation boundaries of local tutor evidence. */
@WebMvcTest(EvidenceReadController.class)
@ImportAutoConfiguration(SecurityFilterAutoConfiguration.class)
@Import({AuthzProperties.class, SecurityConfig.class, GatewayIdentityFilter.class, EvidenceExceptionHandler.class,
        TeachingCourseAccessPolicy.class, EvidenceAccessPolicy.class})
class TutorEvidenceReadHttpTest {
    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final String COHORT = "22222222-2222-2222-2222-222222222222";
    private static final String PATH = "/api/practical-challenge/assessment/attempts/" + ATTEMPT
            + "/evidence/tutor-interactions";
    @Autowired private MockMvc mvc;
    @MockitoBean private AssessmentEvidenceSummaryService summary;
    @MockitoBean private AssessmentTimelineQueryService timeline;
    @MockitoBean private AssessmentEventPayloadService payload;
    @MockitoBean private TeachingMembershipPort teachingMembership;
    @MockitoBean private EvidenceAccessAuditService audit;
    @MockitoBean private AttemptEnvironmentModePort environment;
    @MockitoBean private AssessmentProperties properties;
    @MockitoBean private AttemptJpaRepository attempts;
    @MockitoBean private ClientIpResolver ips;
    @MockitoBean private TutorEvidenceQueryService query;
    @MockitoBean private ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptTelemetryService telemetry;
    @MockitoBean private ar.edu.utn.frc.tup.p4.assessment.evidence.application.TelemetryAdmission admission;

    @TestConfiguration
    @EnableWebSecurity
    static class SecuritySlice {
    }

    @BeforeEach
    void enablesAnAuthorizedFixture() {
        when(attempts.findById(ATTEMPT))
                .thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT).courseCohortId(COHORT).build()));
        when(teachingMembership.teachingMembershipOf(COHORT, "professor")).thenReturn(Optional.of(
                new TeachingMembershipPort.TeachingMembership(COHORT, "professor",
                        TeachingMembershipPort.TeachingRole.PROFESSOR)));
        when(properties.enabled()).thenReturn(true);
        when(query.read(ATTEMPT, null, 20)).thenReturn(new TutorEvidencePage(List.of(), null));
    }

    @Test
    void returnsEmptyEvidenceAndAuditsOnlyAfterAuthorization() throws Exception {
        mvc.perform(professor()).andExpect(status().isOk()).andExpect(jsonPath("items").isEmpty())
                .andExpect(jsonPath("next_cursor").doesNotExist());
        verify(query).read(ATTEMPT, null, 20);
        verify(audit).granted(any());
    }

    @Test
    void serializesOnlyRetainedEvidenceFieldsAndPassesTheCursor() throws Exception {
        UUID cursor = UUID.randomUUID();
        var item = new TutorEvidenceItem(UUID.randomUUID(), "Retained question", null,
                TutorInteractionOutcome.TIMED_OUT, Instant.parse("2026-10-01T00:00:00Z"),
                Instant.parse("2026-10-01T00:00:30Z"), ChallengeType.BUG_HUNTING, TutorRiskLevel.HIGH,
                null, null, null, null, null);
        when(query.read(ATTEMPT, cursor, 1)).thenReturn(new TutorEvidencePage(List.of(item), item.id()));
        mvc.perform(professor().param("cursor", cursor.toString()).param("limit", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("items[0].question").value("Retained question"))
                .andExpect(jsonPath("items[0].outcome").value("TIMED_OUT"))
                .andExpect(jsonPath("items[0].created_at").value("2026-10-01T00:00:00Z"))
                .andExpect(jsonPath("items[0].risk_level").value("HIGH"))
                .andExpect(jsonPath("items[0].response").doesNotExist())
                .andExpect(jsonPath("items[0].context").doesNotExist())
                .andExpect(jsonPath("items[0].guardAction").doesNotExist())
                .andExpect(jsonPath("items[0].model").doesNotExist())
                .andExpect(jsonPath("next_cursor").value(item.id().toString()));
        verify(query).read(ATTEMPT, cursor, 1);
    }

    @Test
    void rejectsAbsentIdentityAndStudentRoleBeforeQuerying() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        mvc.perform(get(PATH).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, "student").header(IdentityHeaders.USER_ROLES, "STUDENT")
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(query);
    }

    @Test
    void authorizedTeacherCanReviewProviderMetadataInSnakeCase() throws Exception {
        var item = new TutorEvidenceItem(UUID.randomUUID(), "Question", "Safe replacement",
                TutorInteractionOutcome.COMPLETED, Instant.now(), Instant.now(),
                ChallengeType.BUG_HUNTING, TutorRiskLevel.HIGH, null, null, null,
                "guardrail_output", "codigo_reemplazado");
        when(query.read(ATTEMPT, null, 20)).thenReturn(new TutorEvidencePage(List.of(item), null));
        mvc.perform(professor()).andExpect(status().isOk())
                .andExpect(jsonPath("items[0].origin").value("guardrail_output"))
                .andExpect(jsonPath("items[0].incident_reason").value("codigo_reemplazado"))
                .andExpect(jsonPath("items[0].incidentReason").doesNotExist())
                .andExpect(jsonPath("items[0].outcome").value("COMPLETED"));
    }

    @Test
    void realPolicyFailsClosedForUnverifiedCourseMembership() throws Exception {
        when(teachingMembership.teachingMembershipOf(COHORT, "professor")).thenReturn(Optional.empty());

        mvc.perform(professor()).andExpect(status().isForbidden());
        verify(audit).denied(any());
        verifyNoInteractions(query);
    }

    @Test
    void answersRetryableServiceUnavailableWhenTheCourseSourceIsDown() throws Exception {
        when(teachingMembership.teachingMembershipOf(COHORT, "professor"))
                .thenThrow(new TeachingMembershipUnavailableException(new RuntimeException("source down")));

        mvc.perform(professor()).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("type").value("https://tpi.utn.frc/errors/teaching-membership-unavailable"));
        verifyNoInteractions(query);
    }

    @Test
    void rejectsForeignAttemptAndMissingAttempt() throws Exception {
        when(teachingMembership.teachingMembershipOf(COHORT, "professor")).thenReturn(Optional.empty());
        mvc.perform(professor()).andExpect(status().isForbidden());
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.empty());
        mvc.perform(professor()).andExpect(status().isNotFound());
        verifyNoInteractions(query);
    }

    @Test
    void respectsEnvironmentDisablementAndPinnedAttempts() throws Exception {
        when(properties.enabled()).thenReturn(false);
        when(environment.modeOf(ATTEMPT)).thenReturn(AttemptEnvironmentModePort.EnvironmentMode.UNKNOWN);
        mvc.perform(professor()).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(query);
        when(environment.modeOf(ATTEMPT)).thenReturn(AttemptEnvironmentModePort.EnvironmentMode.ENVIRONMENT);
        mvc.perform(professor()).andExpect(status().isOk());
    }

    @Test
    void rejectsMalformedAndOutOfRangeQueriesWithoutLeakingInput() throws Exception {
        mvc.perform(professor().param("cursor", "private-invalid-value")).andExpect(status().isBadRequest());
        mvc.perform(professor().param("limit", "NaN")).andExpect(status().isBadRequest());
        when(query.read(ATTEMPT, null, 101)).thenThrow(new IllegalArgumentException("private internal value"));
        mvc.perform(professor().param("limit", "101")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("detail").value("The evidence query contains an invalid cursor or limit"));
        verify(audit, never()).granted(any());
    }

    @Test
    void filtersTutorMetadataWithoutReturningContentAndReadsOneExchangeLazily() throws Exception {
        UUID id = UUID.randomUUID();
        Instant from = Instant.parse("2026-10-01T10:00:00Z");
        Instant to = from.plusSeconds(60);
        var metadata = new TutorEvidenceItem(id, null, null, TutorInteractionOutcome.COMPLETED, from, to,
                null, null, null, null, null, null, null);
        var selection = new TutorEvidenceSelection(from, to, TutorInteractionOutcome.COMPLETED);
        when(query.readMetadata(ATTEMPT, null, 20, selection))
                .thenReturn(new TutorEvidencePage(List.of(metadata), null));
        mvc.perform(professor().param("from_ts", from.toString()).param("to_ts", to.toString())
                .param("outcome", "COMPLETED").param("metadata_only", "true"))
                .andExpect(status().isOk()).andExpect(jsonPath("items[0].id").value(id.toString()))
                .andExpect(jsonPath("items[0].question").doesNotExist())
                .andExpect(jsonPath("items[0].response").doesNotExist());
        var detail = new TutorEvidenceItem(id, "Literal question\nline 2", "Literal answer", TutorInteractionOutcome.COMPLETED,
                from, to, null, null, null, null, null, null, null);
        when(query.readOne(ATTEMPT, id)).thenReturn(Optional.of(detail));
        mvc.perform(get(PATH + "/" + id).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, "professor").header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001"))
                .andExpect(status().isOk()).andExpect(jsonPath("question").value("Literal question\nline 2"));
        verify(query).readMetadata(ATTEMPT, null, 20, selection);
    }

    @Test
    void rejectsFilteredContentReadsAndInvalidRanges() throws Exception {
        mvc.perform(professor().param("from_ts", "2026-10-01T10:00:00Z"))
                .andExpect(status().isBadRequest());
        mvc.perform(professor().param("from_ts", "2026-10-01T10:00:00Z")
                .param("to_ts", "2026-10-01T10:01:00Z"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(query);
    }

    @Test
    void bindsExactTimelinePredicatesFromSnakeCaseParameters() throws Exception {
        var filter = EvidenceReadFilter.parse(
                "2026-10-01T10:00:00Z", "2026-10-01T10:01:00Z",
                EvidenceReadFilter.SourceFilter.parse(
                        "CLIENT", "AGENT", null, null));
        var expected = new AssessmentTimelineQueryService.TimelineQuery(null, 1, "FILE_CHANGED,HEARTBEAT", null, filter, true);
        when(timeline.read(UUID.fromString(ATTEMPT), expected))
                .thenReturn(new ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePage(List.of(), null));
        mvc.perform(get(PATH.replace("tutor-interactions", "timeline"))
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, "professor")
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                .param("from_ts", "2026-10-01T10:00:00Z").param("to_ts", "2026-10-01T10:01:00Z")
                .param("stream", "CLIENT").param("origin", "AGENT")
                .param("type", "HEARTBEAT,FILE_CHANGED,HEARTBEAT").param("limit", "1")
                .param("include_registrations", "true"))
                .andExpect(status().isOk());
        verify(timeline).read(UUID.fromString(ATTEMPT), expected);
    }

    @Test
    void bindsMultipleTimelineTypesWithoutRequiringDates() throws Exception {
        var expected = new AssessmentTimelineQueryService.TimelineQuery(null, null, "FILE_CHANGED,HEARTBEAT", null);
        when(timeline.read(UUID.fromString(ATTEMPT), expected))
                .thenReturn(new ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePage(List.of(), null));

        mvc.perform(get(PATH.replace("tutor-interactions", "timeline"))
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, "professor")
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                .param("type", "HEARTBEAT,FILE_CHANGED"))
                .andExpect(status().isOk());

        verify(timeline).read(UUID.fromString(ATTEMPT), expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"HEARTBEAT,", "HEARTBEAT,,FILE_CHANGED", "HEARTBEAT') OR 1=1 --"})
    void rejectsInvalidTimelineTypeSelectionsBeforeReadingEvidence(String selection) throws Exception {
        mvc.perform(get(PATH.replace("tutor-interactions", "timeline"))
                .header(IdentityHeaders.PRINCIPAL_TYPE, "user").header(IdentityHeaders.USER_ID, "professor")
                .header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001")
                .param("type", selection))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(timeline);
        verify(audit, never()).granted(any());
    }

    private MockHttpServletRequestBuilder professor() {
        return get(PATH).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                .header(IdentityHeaders.USER_ID, "professor").header(IdentityHeaders.USER_ROLES, "PROFESSOR")
                .header(IdentityHeaders.ORGANIZATION_ID, "7e570000-0000-4000-8000-000000000001");
    }
}
