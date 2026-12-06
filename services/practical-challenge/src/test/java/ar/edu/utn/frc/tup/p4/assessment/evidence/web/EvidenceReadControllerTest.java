package ar.edu.utn.frc.tup.p4.assessment.evidence.web;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentEventPayloadService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentEvidenceSummaryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AssessmentTimelineQueryService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptEnvironmentModePort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessAuditService;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.EvidenceAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.EvidenceSummary;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelineItem;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePage;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.TimelinePreview;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.exception.AttemptEnvironmentDisabledException;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceAccessAuditRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.EvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.EvidenceSummaryResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.TimelinePageResponse;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.AssessmentProperties;
import ar.edu.utn.frc.tup.p4.assessment.session.web.ClientIpResolver;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.tutor.application.TutorEvidenceQueryService;

import jakarta.servlet.http.HttpServletRequest;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** TML-022 and TML-026: the read API is served only when the environment is on or the attempt is pinned. */
class EvidenceReadControllerTest {

    private static final String ATTEMPT_ID = "11111111-1111-1111-1111-111111111111";
    private static final UUID EVENT_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private final AssessmentEvidenceSummaryService summaryService = mock(AssessmentEvidenceSummaryService.class);
    private final AssessmentTimelineQueryService timelineService = mock(AssessmentTimelineQueryService.class);
    private final AssessmentEventPayloadService payloadService = mock(AssessmentEventPayloadService.class);
    private final EvidenceAccessPolicy accessPolicy = mock(EvidenceAccessPolicy.class);
    private final EvidenceAccessAuditService auditService = mock(EvidenceAccessAuditService.class);
    private final EvidenceAccessAuditRepository auditRepository = mock(EvidenceAccessAuditRepository.class);
    private final AttemptEnvironmentModePort environmentMode = mock(AttemptEnvironmentModePort.class);
    private final AssessmentProperties assessmentProperties = mock(AssessmentProperties.class);
    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);
    private final ClientIpResolver clientIpResolver = mock(ClientIpResolver.class);
    private final TutorEvidenceQueryService tutorEvidence = mock(TutorEvidenceQueryService.class);
    private final ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptTelemetryService telemetry =
            mock(ar.edu.utn.frc.tup.p4.assessment.evidence.application.AttemptTelemetryService.class);
    private final ar.edu.utn.frc.tup.p4.assessment.evidence.application.TelemetryAdmission admission =
            mock(ar.edu.utn.frc.tup.p4.assessment.evidence.application.TelemetryAdmission.class);
    private final EvidenceReadController controller = new EvidenceReadController(summaryService, timelineService,
            payloadService, accessPolicy, auditService, environmentMode, assessmentProperties, attempts,
            clientIpResolver, tutorEvidence, telemetry, admission);

    @Test
    void servesTheSummaryWhenTheEnvironmentIsEnabled() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT_ID)
                .studentId("student-1").courseCohortId("cohort-1").build()));
        when(accessPolicy.canReadEvidence(any(), any(), any())).thenReturn(true);
        when(assessmentProperties.enabled()).thenReturn(true);
        when(summaryService.summarize(UUID.fromString(ATTEMPT_ID))).thenReturn(emptySummary());

        ResponseEntity<EvidenceSummaryResponse> response = controller.summary(ATTEMPT_ID, "prof-1",
                authentication(), mock(HttpServletRequest.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().studentId()).isEqualTo("student-1");
        assertThat(response.getBody().courseCohortId()).isEqualTo("cohort-1");
        String wire = JsonMapper.builder().build().writeValueAsString(response.getBody());
        assertThat(wire).contains("\"student_id\":\"student-1\"", "\"course_cohort_id\":\"cohort-1\"")
                .doesNotContain("studentId", "courseCohortId");
    }

    @Test
    void servesThePayloadOfAnEventWhenTheEnvironmentIsEnabled() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT_ID).build()));
        when(accessPolicy.canReadEvidence(any(), any(), any())).thenReturn(true);
        when(assessmentProperties.enabled()).thenReturn(true);
        when(payloadService.payload(UUID.fromString(ATTEMPT_ID), EVENT_ID))
                .thenReturn(JsonNodeFactory.instance.objectNode().put("intervalSec", 20));

        ResponseEntity<JsonNode> response = controller.payload(ATTEMPT_ID, EVENT_ID, "prof-1",
                authentication(), mock(HttpServletRequest.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().get("intervalSec").asInt()).isEqualTo(20);
    }

    @Test
    void returnsTheMarkerVerbatimWithALinkToWhoWhenAndWhy() {
        UUID audit = UUID.randomUUID();
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT_ID).build()));
        when(accessPolicy.canReadEvidence(any(), any(), any())).thenReturn(true);
        when(assessmentProperties.enabled()).thenReturn(true);
        JsonNode marker = JsonNodeFactory.instance.objectNode().put("erased", true)
                .put("erasureEventId", audit.toString());
        when(payloadService.payload(UUID.fromString(ATTEMPT_ID), EVENT_ID)).thenReturn(marker);
        when(payloadService.erasureAuditId(UUID.fromString(ATTEMPT_ID), EVENT_ID)).thenReturn(Optional.of(audit));
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getRequestURI()).thenReturn("/assessment/attempts/" + ATTEMPT_ID
                + "/evidence/events/" + EVENT_ID + "/payload");

        ResponseEntity<JsonNode> response = controller.payload(ATTEMPT_ID, EVENT_ID, "prof-1", authentication(), request);

        assertThat(response.getBody()).isSameAs(marker);
        assertThat(response.getHeaders().getFirst("Link")).isEqualTo("</assessment/attempts/" + ATTEMPT_ID
                + "/evidence/events/" + audit + "/payload>; rel=\"related\"");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"chunk\":\"CANARY\",\"truncated\":false,\"erased\":true}",
        "{\"erased\":true}",
        "{\"erased\":true,\"erasureEventId\":\"\"}",
        "{\"erased\":true,\"erasureEventId\":\"invalid\"}",
        "{\"erased\":true,\"erasureEventId\":null}",
        "{\"erased\":true,\"erasureEventId\":\"00000000-0000-0000-0000-000000000000\"}"
    })
    void returnsUntrustedErasedContentWithoutParsingAnIdentifierOrBuildingALink(String content) {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT_ID).build()));
        when(accessPolicy.canReadEvidence(any(), any(), any())).thenReturn(true);
        when(assessmentProperties.enabled()).thenReturn(true);
        JsonNode payload = JsonMapper.builder().build().readTree(content);
        when(payloadService.payload(UUID.fromString(ATTEMPT_ID), EVENT_ID)).thenReturn(payload);
        when(payloadService.erasureAuditId(UUID.fromString(ATTEMPT_ID), EVENT_ID)).thenReturn(Optional.empty());

        ResponseEntity<JsonNode> response = controller.payload(ATTEMPT_ID, EVENT_ID, "prof-1",
                authentication(), mock(HttpServletRequest.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(payload);
        assertThat(response.getHeaders().getFirst("Link")).isNull();
    }

    @Test
    void refusesTheSummaryWhenTheFlagIsOffAndTheAttemptIsNotPinned() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT_ID).build()));
        when(accessPolicy.canReadEvidence(any(), any(), any())).thenReturn(true);
        when(assessmentProperties.enabled()).thenReturn(false);
        when(environmentMode.modeOf(anyString())).thenReturn(AttemptEnvironmentModePort.EnvironmentMode.UNKNOWN);

        assertThatThrownBy(() -> controller.summary(ATTEMPT_ID, "prof-1",
                authentication(), mock(HttpServletRequest.class)))
                .isInstanceOf(AttemptEnvironmentDisabledException.class);
    }

    @Test
    void servesAPageWithTheProjectedConfidenceOnTheWire() {
        UUID serverEvent = UUID.fromString("55555555-5555-5555-5555-555555555555");
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT_ID).build()));
        when(accessPolicy.canReadEvidence(any(), any(), any())).thenReturn(true);
        when(assessmentProperties.enabled()).thenReturn(true);
        when(timelineService.read(any(), any())).thenReturn(new TimelinePage(List.of(
                new TimelineItem(EVENT_ID, UUID.fromString(ATTEMPT_ID), "GIT_PUSH",
                        Instant.parse("2026-10-05T10:00:00Z"), Instant.parse("2026-10-05T09:59:59Z"),
                        "CORROBORATED", "Matched by rule GIT_PUSH_MATCH", List.of(serverEvent), "AGENT",
                        "push 3 lines", true, false, List.of("CHAIN_BREAK"), TimelinePreview.NONE)), "next-cursor"));

        ResponseEntity<TimelinePageResponse> response = controller.timeline(ATTEMPT_ID, "prof-1",
                authentication(), mock(HttpServletRequest.class),
                new EvidenceReadController.TimelineQuery(null, null, null, null));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().nextCursor()).isEqualTo("next-cursor");
        assertThat(response.getBody().items()).singleElement().satisfies(item -> {
            assertThat(item.confidence()).isEqualTo("CORROBORATED");
            assertThat(item.confidenceExplanation()).contains("GIT_PUSH_MATCH");
            assertThat(item.confidenceReferences()).containsExactly(serverEvent);
            assertThat(item.flagCodes()).containsExactly("CHAIN_BREAK");
        });
    }

    @Test
    void writesTheAuditRowWhenTheAuditIsEnabled() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT_ID).build()));
        when(accessPolicy.canReadEvidence(any(), any(), any())).thenReturn(true);
        when(assessmentProperties.enabled()).thenReturn(true);
        when(summaryService.summarize(UUID.fromString(ATTEMPT_ID))).thenReturn(emptySummary());

        ResponseEntity<EvidenceSummaryResponse> response = controllerWithAudit(true).summary(ATTEMPT_ID, "prof-1",
                authentication(), mock(HttpServletRequest.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        verify(auditRepository).append(any());
    }

    @Test
    void servesTheReadWithoutWritingAnyRowWhenTheAuditIsDisabled() {
        when(attempts.findById(ATTEMPT_ID)).thenReturn(Optional.of(AttemptEntity.builder().id(ATTEMPT_ID).build()));
        when(accessPolicy.canReadEvidence(any(), any(), any())).thenReturn(true);
        when(assessmentProperties.enabled()).thenReturn(true);
        when(summaryService.summarize(UUID.fromString(ATTEMPT_ID))).thenReturn(emptySummary());

        ResponseEntity<EvidenceSummaryResponse> response = controllerWithAudit(false).summary(ATTEMPT_ID, "prof-1",
                authentication(), mock(HttpServletRequest.class));

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        verifyNoInteractions(auditRepository);
    }

    private EvidenceReadController controllerWithAudit(boolean enabled) {
        EvidenceProperties evidenceProperties = new EvidenceProperties(
                new EvidenceProperties.SignalThresholds(5000, 2000, 3,
                        java.time.Duration.ofMinutes(5), java.time.Duration.ofMinutes(5),
                        java.time.Duration.ofMinutes(5), 0.6, 25), 100, 500, enabled);
        EvidenceAccessAuditService realAudit = new EvidenceAccessAuditService(auditRepository,
                Clock.fixed(Instant.parse("2026-10-05T10:00:00Z"), ZoneOffset.UTC), evidenceProperties);
        return new EvidenceReadController(summaryService, timelineService, payloadService, accessPolicy,
                realAudit, environmentMode, assessmentProperties, attempts, clientIpResolver, tutorEvidence,
                telemetry, admission);
    }

    private EvidenceSummary emptySummary() {
        return new EvidenceSummary(UUID.fromString(ATTEMPT_ID), List.of(), "OK", List.of(), List.of(),
                List.of(), Map.of(), List.of());
    }

    private Authentication authentication() {
        Authentication authentication = mock(Authentication.class);
        doReturn(List.of(new SimpleGrantedAuthority("ROLE_PROFESSOR"))).when(authentication).getAuthorities();
        return authentication;
    }
}
