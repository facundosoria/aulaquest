package ar.edu.utn.frc.tup.p4.attempts;

import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapStudentException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ar.edu.utn.frc.tup.p4.shared.integration.market.dto.ReservedItem;
import java.util.Objects;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeCategory;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.GradingMode;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.TimeLimitAction;
import ar.edu.utn.frc.tup.p4.shared.domain.model.ItemReservationPolicy;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProblemException;
import ar.edu.utn.frc.tup.p4.shared.error.PracticalAttemptProvisioningException;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ChallengeReservationClient;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationInput;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalAttemptProvisioningClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalAttemptStatusClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.PracticalWorkspaceStatus;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptAbortResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationRequest;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptActivationResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.RoadmapChallengeWindowClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.RoadmapEligibilityClient;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.client.RoadmapOpeningClients;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapChallengeWindow;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapEligibilityResponse;
import ar.edu.utn.frc.tup.p4.shared.integration.roadmap.dto.RoadmapNodeParameters;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.client.GatewayTheoreticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.theoretical.dto.TheoreticalAttemptCreationRequest;
import ar.edu.utn.frc.tup.p4.attempts.service.AiPolicyRules;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AiPolicy;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptMode;
import ar.edu.utn.frc.tup.p4.attempts.integration.AttemptProvisioningContext;
import ar.edu.utn.frc.tup.p4.attempts.integration.GatewayAttemptOpeningOperations;
import ar.edu.utn.frc.tup.p4.attempts.integration.PracticalProvisioningProperties;
import ar.edu.utn.frc.tup.p4.attempts.integration.dto.AttemptEligibility;
import ar.edu.utn.frc.tup.p4.attempts.model.AttemptAvailabilityWindow;
import ar.edu.utn.frc.tup.p4.attempts.model.NodeCustomParameters;
import ar.edu.utn.frc.tup.p4.attempts.service.AttemptExpirationProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.market.client.ReservationOutcome;
import ar.edu.utn.frc.tup.p4.platform.config.GatewayServiceTokenProvider;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.PracticalChallengeGatewayProperties;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalAttemptProvisioningClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.client.GatewayPracticalChallengeClient;
import ar.edu.utn.frc.tup.p4.shared.integration.practical.dto.PracticalAttemptCreationResponse;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

/**
 * Checks translation between attempt operations and shared integration clients.
 * Verifies eligibility checks, item reservations, and provisioning flows for theoretical
 * and practical challenge attempts across retryable, conflicting, and terminal conditions.
 */
@ExtendWith(MockitoExtension.class)
class GatewayAttemptOpeningOperationsTest {

    /**
     * Fixed attempt identifier for test fixtures.
     */
    private static final UUID ATTEMPT = UUID.fromString("11111111-1111-1111-1111-111111111111");

    /**
     * Fixed challenge identifier for test fixtures.
     */
    private static final UUID CHALLENGE = UUID.fromString("22222222-2222-2222-2222-222222222222");

    /**
     * Fixed student identifier for test fixtures.
     */
    private static final UUID STUDENT = UUID.fromString("33333333-3333-3333-3333-333333333333");

    /**
     * Fixed course identifier for test fixtures.
     */
    private static final UUID COURSE = UUID.fromString("44444444-4444-4444-4444-444444444444");
    private static final UUID ORGANIZATION = UUID.fromString("55555555-5555-4555-8555-555555555555");

    /**
     * Mock client for checking student eligibility against Roadmap rules.
     */
    @Mock
    private RoadmapEligibilityClient roadmap;

    @Mock
    private RoadmapChallengeWindowClient roadmapWindow;

    /**
     * Mock client for reserving items and life stakes with Accounting.
     */
    @Mock
    private ChallengeReservationClient reservations;

    /**
     * Mock client for creating practical attempts in Tema 05.
     */
    @Mock
    private PracticalAttemptProvisioningClient practicalProvisioning;

    /**
     * Mock client for checking practical attempt status in Tema 05.
     */
    @Mock(answer = Answers.CALLS_REAL_METHODS)
    private PracticalAttemptStatusClient practicalStatus;

    /**
     * Mock client for the read-only student Git workspace preflight.
     */
    @Mock
    private GatewayPracticalChallengeClient practicalChallenge;

    /**
     * Mock client for creating and verifying theoretical attempts in Tema 04.
     */
    @Mock
    private GatewayTheoreticalChallengeClient theoretical;

    /**
     * Attempt opening operations under test.
     */
    private GatewayAttemptOpeningOperations operations;

    /**
     * Initializes the operations fixture before each test execution.
     */
    @BeforeEach
    void setUp() {
        operations = operationsWith(1, 0);
    }

    private GatewayAttemptOpeningOperations operationsWith(int maxAttempts, long retryDelayMs) {
        return new GatewayAttemptOpeningOperations(
                new RoadmapOpeningClients(roadmap, roadmapWindow),
                reservations, practicalProvisioning,
                practicalStatus, practicalChallenge,
                theoretical, new PracticalProvisioningProperties(maxAttempts, retryDelayMs,
                        PracticalProvisioningProperties.DEFAULT_WORKSPACE_DEADLINE_HOURS));
    }

    /**
     * Verifies that eligibility reasons returned by the Roadmap service are cleanly mapped to AttemptEligibility.
     *
     * @param reason restriction reason code returned by Roadmap
     */
    @ParameterizedTest
    @ValueSource(strings = {"prerequisite_pending", "group_restricted", "date_restricted",
            "unit_prerequisite_pending", "origin_unavailable", "future_restriction"})
    void mapsEligibilityWithoutExposingTheGatewayResponse(String reason) {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(false, reason, null));

        AttemptEligibility result = operations.checkEligibility(STUDENT, COURSE, CHALLENGE);

        boolean dateRestricted = "date_restricted".equals(reason);
        assertThat(result).isEqualTo(
                new AttemptEligibility(false, reason, null, null, null, null, dateRestricted));
    }

    @Test
    void mapsRoadmapMandatoryFlagThroughTheEligibilityGate() {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(true, null, true));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE))
                .isEqualTo(new AttemptEligibility(true, null, true));
    }

    @Test
    void mapsNodeParametersThroughTheEligibilityGate() {
        RoadmapNodeParameters reported =
                new RoadmapNodeParameters(45, 2, List.of("SHIELD", "BOOST_XP"), true);
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(true, null, null, null, reported));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE))
                .isEqualTo(new AttemptEligibility(true, null, null, null,
                        new NodeCustomParameters(45, 2, List.of("SHIELD", "BOOST_XP"), true)));
    }

    @Test
    void mapsDifficultyInNodeParametersThroughTheEligibilityGate() {
        RoadmapNodeParameters reported =
                new RoadmapNodeParameters(45, 2, List.of("SHIELD", "BOOST_XP"), true, "expert");
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(true, null, null, null, reported));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE))
                .isEqualTo(new AttemptEligibility(true, null, null, null,
                        new NodeCustomParameters(45, 2, List.of("SHIELD", "BOOST_XP"), true, "expert")));
    }

    @Test
    void leavesNodeParametersUnreportedWhenTheGateSendsNone() {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(true, null));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE))
                .isEqualTo(new AttemptEligibility(true, null));
    }

    @Test
    void mapsRoadmapExamFlagThroughTheEligibilityGate() {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(true, null, null, null, true));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE))
                .isEqualTo(new AttemptEligibility(true, null, null, null, true));
    }

    @Test
    void previewEligibilityUsesThePreviewCallAndTheOpeningCheckDoesNot() {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(true, null, null, null, null, null, false));
        when(roadmap.checkPreview(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(false, "no_lives", null, null, null, null, false));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE).eligible()).isTrue();
        assertThat(operations.previewEligibility(STUDENT, COURSE, CHALLENGE).eligible()).isFalse();
        verify(roadmap).check(STUDENT, COURSE, CHALLENGE);
        verify(roadmap).checkPreview(STUDENT, COURSE, CHALLENGE);
    }

    @Test
    void mapsRoadmapNodeAiPolicyThroughTheEligibilityGate() {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(true, null, null, null, null, null, false));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE))
                .isEqualTo(new AttemptEligibility(true, null, null, null, null, null, false, false, null, null, null));
    }

    @Test
    void mapsTheGateAiPolicyAndFallsBackToAiAllowedForOlderGates() {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE)).thenReturn(new RoadmapEligibilityResponse(
                true, null, null, null, null, null, true, null, "AGENT", null, null));
        AttemptEligibility agent = operations.checkEligibility(STUDENT, COURSE, CHALLENGE);
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(true, null, null, null, null, null, true));
        AttemptEligibility legacy = operations.checkEligibility(STUDENT, COURSE, CHALLENGE);

        assertThat(agent.aiPolicy()).isEqualTo("AGENT");
        assertThat(agent.overrides().nodeAiPolicy()).isEqualTo(AiPolicy.AGENT);
        assertThat(legacy.aiPolicy()).isNull();
        // No policy and AI allowed: the node inherits, so the challenge tutor mode decides.
        assertThat(legacy.overrides().nodeAiPolicy()).isNull();
    }

    @Test
    void anExamOnAnAgentNodeReachesPracticalAsAgentAssessment() throws Exception {
        AiPolicy effective = AiPolicyRules.effective(true, AiPolicy.AGENT, AiPolicy.SOCRATIC_TUTOR);
        AttemptProvisioningContext base = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        AttemptProvisioningContext context = withPolicy(base, effective, AiPolicyRules.mode(true));

        operations.provision(context);

        ArgumentCaptor<PracticalAttemptCreationRequest> sent =
                ArgumentCaptor.forClass(PracticalAttemptCreationRequest.class);
        verify(practicalProvisioning).create(sent.capture(), eq(false), eq(ORGANIZATION));
        assertThat(sent.getValue().aiPolicy()).isEqualTo(AiPolicy.AGENT);
        assertThat(sent.getValue().attemptMode()).isEqualTo(AttemptMode.ASSESSMENT);
        assertThat(new ObjectMapper().findAndRegisterModules().writeValueAsString(sent.getValue()))
                .contains("\"ai_policy\":\"AGENT\"", "\"attempt_mode\":\"ASSESSMENT\"");
    }

    @Test
    void aPracticeAgentNodeReachesPracticalAsAgentPractice() throws Exception {
        AiPolicy effective = AiPolicyRules.effective(true, AiPolicy.AGENT, AiPolicy.SOCRATIC_TUTOR);
        AttemptProvisioningContext base = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);

        operations.provision(withPolicy(base, effective, AiPolicyRules.mode(false)));

        ArgumentCaptor<PracticalAttemptCreationRequest> sent =
                ArgumentCaptor.forClass(PracticalAttemptCreationRequest.class);
        verify(practicalProvisioning).create(sent.capture(), eq(false), eq(ORGANIZATION));
        assertThat(sent.getValue().aiPolicy()).isEqualTo(AiPolicy.AGENT);
        assertThat(sent.getValue().attemptMode()).isEqualTo(AttemptMode.PRACTICE);
    }

    @Test
    void omitsThePolicyFieldsWhenTheContextDoesNotCarryThem() throws Exception {
        operations.provision(context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false));

        ArgumentCaptor<PracticalAttemptCreationRequest> sent =
                ArgumentCaptor.forClass(PracticalAttemptCreationRequest.class);
        verify(practicalProvisioning).create(sent.capture(), eq(false), eq(ORGANIZATION));
        assertThat(new ObjectMapper().findAndRegisterModules().writeValueAsString(sent.getValue()))
                .doesNotContain("ai_policy", "attempt_mode");
    }

    private static AttemptProvisioningContext withPolicy(
            AttemptProvisioningContext base, AiPolicy policy, AttemptMode mode) {
        return new AttemptProvisioningContext(base.attemptId(), base.organizationId(), base.challengeId(),
                base.studentId(), base.courseId(), base.category(), base.challengeType(), base.lifeAtStake(),
                base.deadline(), base.itemReservationPolicy(), base.onTimeLimit(), base.isExam(), base.llmAllowed(),
                base.gradingMode(), base.publicationId(), base.aiRoles(), base.courseSectionId(), policy, mode);
    }

    @Test
    void leavesRoadmapNodeAiPolicyUnreportedForLegacyResponses() {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(true, null));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE).aiAllowed()).isNull();
    }

    @Test
    void flagsTheRoadmapDateRestrictionSoTheOpeningAnswersOneCode() {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(false, "date_restricted"));

        AttemptEligibility result = operations.checkEligibility(STUDENT, COURSE, CHALLENGE);

        assertThat(result.dateRestricted()).isTrue();
        assertThat(result.reason()).isEqualTo("date_restricted");
    }

    @Test
    void translatesTheRoadmapWindowIntoInstants() {
        UUID courseCohortId = UUID.randomUUID();
        UUID challengeId = UUID.randomUUID();
        UUID nodeId = UUID.randomUUID();
        when(roadmapWindow.window(courseCohortId, challengeId, nodeId)).thenReturn(new RoadmapChallengeWindow(
                challengeId, courseCohortId, OffsetDateTime.parse("2026-10-24T00:00:00Z"), null));

        AttemptAvailabilityWindow window = operations.availabilityWindow(courseCohortId, challengeId, nodeId);

        assertThat(window.from()).isEqualTo(Instant.parse("2026-10-24T00:00:00Z"));
        assertThat(window.until()).isNull();
        verify(roadmapWindow).window(courseCohortId, challengeId, nodeId);
    }

    /**
     * Verifies that the attempt type Roadmap reports through the gate reaches the opening
     * in the vocabulary the Motor persists (issue #323).
     *
     * @param reported wire value of attempt_type
     * @param expected type the reported value maps to
     */
    @ParameterizedTest
    @CsvSource({"NORMAL, NORMAL", "LIVES, LIVES", "LLM, LLM", "EXAM, EXAM"})
    void mapsTheReportedAttemptTypeThroughTheEligibilityGate(String reported, AttemptType expected) {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(true, null, null, reported));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE))
                .isEqualTo(new AttemptEligibility(true, null, null, expected));
    }

    /**
     * A gate that reports no type, or one whose value the Motor does not know, must leave the
     * requested type in charge instead of inventing a decision of its own.
     *
     * @param reported unusable reported value
     */
    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"RECOVERY", "unknown_type"})
    void leavesTheAttemptTypeUnreportedWhenTheGateValueIsUnusable(String reported) {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(true, null, null, reported));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE))
                .isEqualTo(new AttemptEligibility(true, null, null, null));
    }

    /**
     * Verifies that item and life reservations retain the attempt, student, and course identifiers.
     */
    @Test
    void reservationRequestKeepsAttemptIdentityAndCourseContext() {
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.RECOVERY, true);
        UUID item = UUID.randomUUID();
        when(reservations.reserve(any(), any()))
                .thenReturn(new ReservationOutcome("hold-1", List.of(new ReservedItem(item, null))));

        assertThat(itemIds(operations.reserve(context))).containsExactly(item);

        verify(reservations).reserve(eq(new ReservationInput(
                ATTEMPT, STUDENT, COURSE, ChallengeCategory.RECOVERY, ChallengeType.PRACTICAL, true,
                ItemReservationPolicy.unrestricted(), null, ORGANIZATION)), any());
    }

    /**
     * Verifies that theoretical provisioning delegates creation and verification to the theoretical client.
     */
    @Test
    void reservationRequestKeepsThePinnedItemPolicy() {
        ItemReservationPolicy policy = new ItemReservationPolicy(false, List.of(), null);
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL,
                ChallengeType.THEORETICAL, false, null, policy, null, true, false, null, null, null, null, null, null);

        operations.reserve(context);

        verify(reservations).reserve(eq(new ReservationInput(
                ATTEMPT, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.THEORETICAL, false,
                policy, true, ORGANIZATION)), any());
    }

    @Test
    void fencedReservationDelegatesThePinnedIdsAndGeneration() {
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        UUID pinned = UUID.randomUUID();
        when(reservations.reserve(any(), any(), any())).thenReturn(new ReservationOutcome(null, List.of()));

        operations.reserve(context, List.of(pinned), 3);

        verify(reservations).reserve(eq(new ReservationInput(
                ATTEMPT, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL, false,
                ItemReservationPolicy.unrestricted(), null, ORGANIZATION)), eq(List.of(pinned)), eq(3));
    }

    @Test
    void releaseDelegatesTheRoundAndDurableKey() {
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        UUID releaseKey = UUID.randomUUID();
        when(reservations.release(any(), eq(2), eq(releaseKey)))
                .thenReturn(new ChallengeReservationClient.ReservationRelease(ATTEMPT, 2, false));

        operations.releasePractical(context, 2, releaseKey);

        verify(reservations).release(eq(new ReservationInput(
                ATTEMPT, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL, false,
                ItemReservationPolicy.unrestricted(), null, ORGANIZATION)), eq(2), eq(releaseKey));
    }

    @Test
    void theoreticalProvisioningUsesTheMicrosecondDeadlineAndTimeLimitPolicyForCreateAndVerification() {
        Instant deadline = Instant.parse("2026-10-16T21:30:00.123456789Z");
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL,
                ChallengeType.THEORETICAL, false, deadline, ItemReservationPolicy.unrestricted(),
                TimeLimitAction.SUBMIT, null, false, null, null, null, null, null, null);

        operations.provision(context);

        TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                ATTEMPT, CHALLENGE, STUDENT.toString(), Instant.parse("2026-10-16T21:30:00.123456Z"), 72,
                "SUBMIT");
        verify(theoretical).provision(request, ORGANIZATION);
        verify(theoretical).verify(request, ORGANIZATION);
        verify(practicalProvisioning, never()).create(any(), anyBoolean(), eq(ORGANIZATION));
    }

    /**
     * Verifies that an ambiguous creation failure (503) triggers status verification to check if the attempt was created.
     */
    @Test
    void theoreticalProvisioningUsesConfiguredDeadlineHoursFromExpirationProperties() {
        AttemptExpirationProperties customProperties = new AttemptExpirationProperties(24, 48);
        GatewayAttemptOpeningOperations customOperations = new GatewayAttemptOpeningOperations(
                new RoadmapOpeningClients(roadmap, roadmapWindow), reservations, practicalProvisioning,
                practicalStatus, practicalChallenge, theoretical,
                new PracticalProvisioningProperties(1, 0,
                        PracticalProvisioningProperties.DEFAULT_WORKSPACE_DEADLINE_HOURS));
        customOperations.setExpirationProperties(customProperties);
        AttemptProvisioningContext context = context(ChallengeType.THEORETICAL, ChallengeCategory.NORMAL, false);

        customOperations.provision(context);

        TheoreticalAttemptCreationRequest request = new TheoreticalAttemptCreationRequest(
                ATTEMPT, CHALLENGE, STUDENT.toString(), null, 48, null);
        verify(theoretical).provision(request, ORGANIZATION);
        verify(theoretical).verify(request, ORGANIZATION);
    }

    @Test
    void mapsTheCourseSectionThroughTheEligibilityGate() {
        UUID section = UUID.randomUUID();
        when(roadmap.check(STUDENT, COURSE, CHALLENGE)).thenReturn(
                new RoadmapEligibilityResponse(true, null, null, null, null, null, null, section, null, null, null));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE).courseSectionId()).isEqualTo(section);
    }

    @Test
    void leavesTheCourseSectionUnreportedForLegacyResponses() {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE)).thenReturn(new RoadmapEligibilityResponse(true, null));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE).courseSectionId()).isNull();
    }

    @Test
    void practicalProvisioningSendsTheCourseSectionOfTheContext() {
        UUID section = UUID.randomUUID();
        AttemptProvisioningContext base = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        AttemptProvisioningContext context = new AttemptProvisioningContext(base.attemptId(),
                base.organizationId(), base.challengeId(), base.studentId(), base.courseId(), base.category(),
                base.challengeType(), base.lifeAtStake(), base.deadline(), base.itemReservationPolicy(),
                base.onTimeLimit(), base.isExam(), base.llmAllowed(), base.gradingMode(), base.publicationId(),
                base.aiRoles(), section, null, null);

        operations.provision(context);

        ArgumentCaptor<PracticalAttemptCreationRequest> sent =
                ArgumentCaptor.forClass(PracticalAttemptCreationRequest.class);
        verify(practicalProvisioning).create(sent.capture(), eq(false), eq(ORGANIZATION));
        assertThat(sent.getValue().courseSectionId()).isEqualTo(section);
    }

    @Test
    void practicalProvisioningWithoutDeadlineSendsTechnicalFallbackDeadline() {
        Clock fixed = Clock.fixed(Instant.parse("2026-11-01T10:00:00Z"), ZoneOffset.UTC);
        operations.setClock(fixed);
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);

        operations.provision(context);

        ArgumentCaptor<PracticalAttemptCreationRequest> sent =
                ArgumentCaptor.forClass(PracticalAttemptCreationRequest.class);
        verify(practicalProvisioning).create(sent.capture(), eq(false), eq(ORGANIZATION));
        verify(practicalProvisioning, never()).create(any(), eq(true), eq(ORGANIZATION));
        assertThat(sent.getValue().deadline()).isNotNull();
        assertThat(sent.getValue().deadline())
                .isEqualTo(fixed.instant().plus(Duration.ofHours(168)));
        assertThat(sent.getValue().deadline()).isAfter(fixed.instant());
    }

    @Test
    void practicalProvisioningKeepsTheComputedDeadlineWhenPresent() {
        Instant deadline = Instant.parse("2026-12-01T10:00:00Z");
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL,
                ChallengeType.PRACTICAL, false, deadline, ItemReservationPolicy.unrestricted(), null, null, false, null, null, null, null, null, null);

        operations.provision(context);

        ArgumentCaptor<PracticalAttemptCreationRequest> sent =
                ArgumentCaptor.forClass(PracticalAttemptCreationRequest.class);
        verify(practicalProvisioning).create(sent.capture(), eq(false), eq(ORGANIZATION));
        assertThat(sent.getValue().deadline()).isEqualTo(deadline);
    }

    /**
     * Verifies that every practical request path carries the effective LLM permission of the
     * pinned version, both synchronously and asynchronously.
     *
     * @param llmAllowed effective LLM permission
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void practicalRequestsCarryTheEffectiveLlmAllowedOnEveryPath(boolean llmAllowed) throws Exception {
        Instant deadline = Instant.parse("2026-12-01T10:00:00Z");
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL,
                false, deadline, ItemReservationPolicy.unrestricted(), null, null, llmAllowed, null, null, null, null, null, null);
        when(practicalStatus.read(any(), eq(ORGANIZATION)))
                .thenReturn(new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.READY, null));

        operations.provision(context);
        operations.provisionPracticalAsync(context);
        operations.practicalProvisioningStatus(context);

        ArgumentCaptor<PracticalAttemptCreationRequest> sent =
                ArgumentCaptor.forClass(PracticalAttemptCreationRequest.class);
        verify(practicalProvisioning).create(sent.capture(), eq(false), eq(ORGANIZATION));
        verify(practicalProvisioning).create(sent.capture(), eq(true), eq(ORGANIZATION));
        verify(practicalStatus, times(2)).read(sent.capture(), eq(ORGANIZATION));
        assertThat(sent.getAllValues())
                .allSatisfy(request -> {
                    assertThat(request.llmAllowed()).isEqualTo(llmAllowed);
                    assertThat(new ObjectMapper().findAndRegisterModules().writeValueAsString(request))
                            .contains("\"llm_allowed\":" + llmAllowed);
                });
    }

    @Test
    void practicalRequestsCarryTheNodeAiRolesOnEveryPath() {
        Instant deadline = Instant.parse("2026-12-01T10:00:00Z");
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL,
                false, deadline, ItemReservationPolicy.unrestricted(), null, null, true, null, null,
                List.of("TUTOR", "CORRECTOR"), null, null, null);
        when(practicalStatus.read(any(), eq(ORGANIZATION)))
                .thenReturn(new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.READY, null));

        operations.provision(context);
        operations.provisionPracticalAsync(context);
        operations.practicalProvisioningStatus(context);

        ArgumentCaptor<PracticalAttemptCreationRequest> sent =
                ArgumentCaptor.forClass(PracticalAttemptCreationRequest.class);
        verify(practicalProvisioning).create(sent.capture(), eq(false), eq(ORGANIZATION));
        verify(practicalProvisioning).create(sent.capture(), eq(true), eq(ORGANIZATION));
        verify(practicalStatus, times(2)).read(sent.capture(), eq(ORGANIZATION));
        assertThat(sent.getAllValues()).allSatisfy(request ->
                assertThat(request.aiRoles()).containsExactly("TUTOR", "CORRECTOR"));
    }

    @Test
    void practicalRequestsForwardTheFrozenPublicationIdOnEveryPath() {
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL,
                false, Instant.parse("2026-12-01T10:00:00Z"), ItemReservationPolicy.unrestricted(), null, null,
                false, null, "pub-1", null, null, null, null);
        when(practicalStatus.read(any(), eq(ORGANIZATION)))
                .thenReturn(new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.READY, null));

        operations.provision(context);
        operations.provisionPracticalAsync(context);
        operations.practicalProvisioningStatus(context);

        ArgumentCaptor<PracticalAttemptCreationRequest> sent =
                ArgumentCaptor.forClass(PracticalAttemptCreationRequest.class);
        verify(practicalProvisioning).create(sent.capture(), eq(false), eq(ORGANIZATION));
        verify(practicalProvisioning).create(sent.capture(), eq(true), eq(ORGANIZATION));
        verify(practicalStatus, times(2)).read(sent.capture(), eq(ORGANIZATION));
        assertThat(sent.getAllValues())
                .allSatisfy(request -> assertThat(request.publicationId()).isEqualTo("pub-1"));
    }

    @Test
    void practicalRequestWithoutAFrozenPublicationOmitsPublicationIdFromTheWire() throws Exception {
        PracticalAttemptCreationRequest request = new PracticalAttemptCreationRequest(
                ATTEMPT, CHALLENGE, STUDENT, COURSE, COURSE, Instant.parse("2026-12-01T10:00:00Z"), false);
        PracticalAttemptCreationRequest frozen = new PracticalAttemptCreationRequest(
                ATTEMPT, CHALLENGE, STUDENT, COURSE, COURSE, Instant.parse("2026-12-01T10:00:00Z"), false, null,
                "pub-1", null, null, false, null, null, null);
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();

        assertThat(mapper.writeValueAsString(request)).doesNotContain("publication_id");
        assertThat(mapper.writeValueAsString(frozen)).contains("\"publication_id\":\"pub-1\"");
    }

    @Test
    void practicalProvisioningVerifiesAfterAnAmbiguousCreateFailure() {
        Clock fixed = Clock.fixed(Instant.parse("2026-11-01T10:00:00Z"), ZoneOffset.UTC);
        operations.setClock(fixed);
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.LLM, true);
        PracticalAttemptCreationRequest request = expectedFallbackRequest(fixed);
        doThrow(new PracticalAttemptProvisioningException("PRACTICAL_ATTEMPT_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, "outcome unknown"))
                .when(practicalProvisioning).create(request, false, ORGANIZATION);

        operations.provision(context);

        verify(practicalProvisioning).create(request, false, ORGANIZATION);
        verify(practicalStatus).verify(request, ORGANIZATION);
    }

    /**
     * Verifies that a permanent rejection on practical attempt creation aborts immediately without status verification.
     */
    @Test
    void practicalProvisioningDoesNotVerifyAfterARejectedCreate() {
        Clock fixed = Clock.fixed(Instant.parse("2026-11-01T10:00:00Z"), ZoneOffset.UTC);
        operations.setClock(fixed);
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        PracticalAttemptCreationRequest request = expectedFallbackRequest(fixed);
        PracticalAttemptProvisioningException rejected = new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_REJECTED", HttpStatus.BAD_GATEWAY, "rejected");
        doThrow(rejected).when(practicalProvisioning).create(request, false, ORGANIZATION);

        assertThatThrownBy(() -> operations.provision(context)).isSameAs(rejected);

        verify(practicalStatus, never()).verify(any(), eq(ORGANIZATION));
    }

    /**
     * Verifies that status verification retries when the workspace is initially unready or unavailable.
     */
    @Test
    void practicalProvisioningRetriesStatusVerificationWhenInitiallyUnavailable() {
        GatewayAttemptOpeningOperations retryingOperations = operationsWith(3, 0);
        Instant deadline = Instant.parse("2026-10-15T18:00:00Z");
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL,
                false, deadline, ItemReservationPolicy.unrestricted(), null, null, false, null, null, null, null, null, null);
        PracticalAttemptCreationRequest request = new PracticalAttemptCreationRequest(
                ATTEMPT, CHALLENGE, STUDENT, COURSE, COURSE, deadline);

        doThrow(new PracticalAttemptProvisioningException("PRACTICAL_ATTEMPT_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, "workspace not ready"))
                .doNothing()
                .when(practicalStatus).verify(request, ORGANIZATION);

        retryingOperations.provision(context);

        verify(practicalProvisioning).create(request, false, ORGANIZATION);
        verify(practicalStatus, times(2)).verify(request, ORGANIZATION);
    }

    @Test
    void practicalProvisioningReturnsTheRetryableStatusAfterAnAmbiguousCreateAndPendingWorkspace() {
        GatewayAttemptOpeningOperations retryingOperations = operationsWith(3, 0);
        Instant deadline = Instant.parse("2026-10-15T18:00:00Z");
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL,
                false, deadline, ItemReservationPolicy.unrestricted(), null, null, false, null, null, null, null, null, null);
        PracticalAttemptCreationRequest request = new PracticalAttemptCreationRequest(
                ATTEMPT, CHALLENGE, STUDENT, COURSE, COURSE, deadline);
        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_EXISTS", HttpStatus.CONFLICT, "already created"))
                .when(practicalProvisioning).create(request, false, ORGANIZATION);
        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "workspace not ready"))
                .when(practicalStatus).verify(request, ORGANIZATION);

        assertThatThrownBy(() -> retryingOperations.provision(context))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.closesProvisioning()).isFalse();
                });

        verify(practicalStatus, times(3)).verify(request, ORGANIZATION);
    }

    /**
     * Verifies that the grading mode of the pinned version is sent when the practical attempt is created.
     */
    @Test
    void practicalProvisioningSendsTheGradingModeOfThePinnedVersion() {
        Instant deadline = Instant.parse("2026-10-15T18:00:00Z");
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL,
                false, deadline, ItemReservationPolicy.unrestricted(), null, null, false, GradingMode.MIXED, null, null, null, null, null);

        operations.provision(context);

        verify(practicalProvisioning).create(new PracticalAttemptCreationRequest(
                ATTEMPT, CHALLENGE, STUDENT, COURSE, COURSE, deadline, false, GradingMode.MIXED, null, null, null,
                false, null, null, null), false, ORGANIZATION);
    }

    /**
     * Verifies that a terminal workspace failure found during status verification escapes
     * at once instead of entering the retry loop: retrying keeps polling a workspace the
     * provider gave up on, and exiting through the pending problem would drop the
     * terminal flag the cancellation depends on.
     */
    @Test
    void practicalProvisioningDoesNotRetryATerminalWorkspaceFailure() {
        GatewayAttemptOpeningOperations retryingOperations = operationsWith(3, 0);
        Instant deadline = Instant.parse("2026-10-15T18:00:00Z");
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL,
                false, deadline, ItemReservationPolicy.unrestricted(), null, null, false, null, null, null, null, null, null);
        PracticalAttemptCreationRequest request = new PracticalAttemptCreationRequest(
                ATTEMPT, CHALLENGE, STUDENT, COURSE, COURSE, deadline);
        PracticalAttemptProvisioningException terminal = new PracticalAttemptProvisioningException(
                "PRACTICAL_WORKSPACE_FAILED", HttpStatus.SERVICE_UNAVAILABLE,
                "the workspace failed; start a new attempt", null, true);
        doThrow(terminal).when(practicalStatus).verify(request, ORGANIZATION);

        assertThatThrownBy(() -> retryingOperations.provision(context)).isSameAs(terminal);

        verify(practicalStatus, times(1)).verify(request, ORGANIZATION);
    }

    /**
     * Verifies that attempt provisioning resumes verification when the remote attempt was already created (409 Conflict).
     */
    @Test
    void practicalProvisioningResumesAfterSuccessfulCreateAndFailedStatus() {
        Instant deadline = Instant.parse("2026-10-15T18:00:00Z");
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL,
                false, deadline, ItemReservationPolicy.unrestricted(), null, null, false, null, null, null, null, null, null);
        PracticalAttemptCreationRequest request = new PracticalAttemptCreationRequest(
                ATTEMPT, CHALLENGE, STUDENT, COURSE, COURSE, deadline);

        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_EXISTS", HttpStatus.CONFLICT, "already created"))
                .when(practicalProvisioning).create(request, false, ORGANIZATION);

        operations.provision(context);

        verify(practicalProvisioning).create(request, false, ORGANIZATION);
        verify(practicalStatus).verify(request, ORGANIZATION);
    }

    /**
     * Verifies that asynchronous practical provisioning creates once and reads a single status
     * without polling or verifying.
     */
    @Test
    void provisionPracticalAsyncReadsStatusOnceWithoutVerifying() {
        Instant deadline = Instant.parse("2026-10-15T18:00:00Z");
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL,
                false, deadline, ItemReservationPolicy.unrestricted(), null, null, false, null, null, null, null, null, null);
        PracticalAttemptCreationRequest request = expectedAsyncRequest(deadline);
        doReturn(new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.PROVISIONING, null))
                .when(practicalStatus).read(request, ORGANIZATION);

        PracticalWorkspaceStatus status = operations.provisionPracticalAsync(context);

        assertThat(status.state()).isEqualTo(PracticalWorkspaceStatus.State.PROVISIONING);
        verify(practicalProvisioning).create(request, true, ORGANIZATION);
        verify(practicalStatus).read(request, ORGANIZATION);
        verify(practicalStatus, never()).verify(any(), eq(ORGANIZATION));
    }

    /**
     * Verifies that asynchronous practical provisioning still reads the status after Tema 05 reports
     * that the attempt already exists.
     */
    @Test
    void provisionPracticalAsyncReadsStatusAfterAConflict() {
        Instant deadline = Instant.parse("2026-10-15T18:00:00Z");
        AttemptProvisioningContext context = new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL,
                false, deadline, ItemReservationPolicy.unrestricted(), null, null, false, null, null, null, null, null, null);
        PracticalAttemptCreationRequest request = expectedAsyncRequest(deadline);
        doThrow(new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_CONFLICT", HttpStatus.CONFLICT, "already created"))
                .when(practicalProvisioning).create(request, true, ORGANIZATION);
        doReturn(new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.READY, null))
                .when(practicalStatus).read(request, ORGANIZATION);

        assertThat(operations.provisionPracticalAsync(context).state())
                .isEqualTo(PracticalWorkspaceStatus.State.READY);
        verify(practicalStatus).read(request, ORGANIZATION);
    }

    /**
     * Verifies that a permanent creation rejection aborts asynchronous provisioning before any status read.
     */
    @Test
    void provisionPracticalAsyncPropagatesPermanentRejectionWithoutReadingStatus() {
        Clock fixed = Clock.fixed(Instant.parse("2026-11-01T10:00:00Z"), ZoneOffset.UTC);
        operations.setClock(fixed);
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        PracticalAttemptCreationRequest request = expectedAsyncRequest(null);
        PracticalAttemptProvisioningException rejected = new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_REJECTED", HttpStatus.BAD_GATEWAY, "rejected");
        doThrow(rejected).when(practicalProvisioning).create(request, true, ORGANIZATION);

        assertThatThrownBy(() -> operations.provisionPracticalAsync(context)).isSameAs(rejected);

        verify(practicalStatus, never()).read(any(), eq(ORGANIZATION));
    }

    /**
     * Verifies that a validated dependency problem from Tema 05 is not swallowed as an ambiguous
     * outcome: it reaches the caller instead of triggering a workspace status read.
     */
    @Test
    void structuredDependencyProblemPropagatesWithoutReadingTheStatus() {
        Clock fixed = Clock.fixed(Instant.parse("2026-11-01T10:00:00Z"), ZoneOffset.UTC);
        operations.setClock(fixed);
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        PracticalAttemptCreationRequest request = expectedAsyncRequest(null);
        PracticalAttemptProblemException problem = problem(HttpStatus.SERVICE_UNAVAILABLE);

        doThrow(problem).when(practicalProvisioning).create(request, true, ORGANIZATION);

        assertThatThrownBy(() -> operations.provisionPracticalAsync(context)).isSameAs(problem);

        verify(practicalStatus, never()).read(any(), eq(ORGANIZATION));
    }

    /**
     * Verifies that a validated business problem from Tema 05 reaches the caller and aborts the
     * synchronous path before any workspace verification.
     */
    @Test
    void structuredBusinessProblemPropagatesAndTheWorkspaceIsNeverVerified() {
        Clock fixed = Clock.fixed(Instant.parse("2026-11-01T10:00:00Z"), ZoneOffset.UTC);
        operations.setClock(fixed);
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        PracticalAttemptCreationRequest request = expectedFallbackRequest(fixed);
        PracticalAttemptProblemException problem = problem(HttpStatus.UNPROCESSABLE_ENTITY);

        doThrow(problem).when(practicalProvisioning).create(request, false, ORGANIZATION);

        assertThatThrownBy(() -> operations.provision(context)).isSameAs(problem);

        verify(practicalStatus, never()).verify(any(), eq(ORGANIZATION));
    }

    private static PracticalAttemptProblemException problem(HttpStatus publicStatus) {
        boolean unavailable = publicStatus == HttpStatus.SERVICE_UNAVAILABLE;
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(publicStatus, "safe detail");
        problem.setType(URI.create("https://tpi.utn.frc/errors/"
                + (unavailable ? "identity-unavailable" : "student-git-not-configured")));
        problem.setTitle(publicStatus.getReasonPhrase());
        problem.setInstance(URI.create("/api/practical-challenge/attempts"));
        problem.setProperty("code", unavailable ? "SERVICE_UNAVAILABLE" : "PRACTICAL_STUDENT_GIT_NOT_CONFIGURED");
        problem.setProperty("params", unavailable ? Map.of("dependency", "identity") : Map.of("provider", "github"));
        problem.setProperty("errors", List.of());
        problem.setProperty("timestamp", "2026-10-21T10:48:31Z");
        return new PracticalAttemptProblemException(
                unavailable ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_GATEWAY, problem, null, null);
    }

    /**
     * Verifies that a status-only read never creates the remote attempt and carries no workspace deadline.
     */
    @Test
    void practicalProvisioningStatusReadsWithoutCreatingOrSendingADeadline() {
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        PracticalAttemptCreationRequest request = expectedAsyncRequest(null);
        doReturn(new PracticalWorkspaceStatus(PracticalWorkspaceStatus.State.READY, null))
                .when(practicalStatus).read(request, ORGANIZATION);

        PracticalWorkspaceStatus status = operations.practicalProvisioningStatus(context);

        assertThat(status.state()).isEqualTo(PracticalWorkspaceStatus.State.READY);
        ArgumentCaptor<PracticalAttemptCreationRequest> sent =
                ArgumentCaptor.forClass(PracticalAttemptCreationRequest.class);
        verify(practicalStatus).read(sent.capture(), eq(ORGANIZATION));
        assertThat(sent.getValue().deadline()).isNull();
        verify(practicalProvisioning, never()).create(any(), anyBoolean(), eq(ORGANIZATION));
    }

    /**
     * Verifies that permanent upstream 4xx client errors propagate as BAD_GATEWAY without subsequent workspace polling.
     */
    @Test
    void aPermanentTema05RejectionPropagatesAndTheWorkspaceIsNeverVerified() {
        GatewayAttemptOpeningOperations wired = operationsWithRealClientFailingWith(400);
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);

        assertThatThrownBy(() -> wired.provision(context))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo("PRACTICAL_ATTEMPT_REJECTED");
                    assertThat(exception.getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY);
                });

        verify(practicalStatus, never()).verify(any(), eq(ORGANIZATION));
    }

    /**
     * Verifies that transient upstream 503 failures on creation allow fallback to status verification.
     */
    @Test
    void aTransientTema05FailureIsStillSwallowedAndTheWorkspaceIsVerified() {
        GatewayAttemptOpeningOperations wired = operationsWithRealClientFailingWith(503);

        wired.provision(context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false));

        verify(practicalStatus).verify(any(), eq(ORGANIZATION));
    }

    /**
     * Verifies that an accepted ongoing workspace reported as a structured 503 is still
     * swallowed and its status is verified, so a ready workspace recovers the opening.
     */
    @Test
    void structuredProvisioningPendingProblemIsSwallowedAndTheReadyWorkspaceIsVerified() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "9");
        GatewayAttemptOpeningOperations wired = operationsWithRealClientFailingWith(
                503, workspaceProvisioningProblem(), headers);

        wired.provision(context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false));

        verify(practicalStatus).verify(any(), eq(ORGANIZATION));
    }

    /**
     * Verifies that the authoritative status remains retryable when creation was ambiguous
     * and the workspace is still pending after the verification retries.
     */
    @Test
    void structuredProvisioningPendingStatusRemainsRetryableAfterTheBoundedWait() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.RETRY_AFTER, "9");
        GatewayAttemptOpeningOperations wired = operationsWithRealClientFailingWith(
                503, workspaceProvisioningProblem(), headers);
        doThrow(new PracticalAttemptProvisioningException("PRACTICAL_ATTEMPT_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, "still pending")).when(practicalStatus).verify(any(), eq(ORGANIZATION));

        assertThatThrownBy(() -> wired.provision(
                context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false)))
                .isInstanceOfSatisfying(PracticalAttemptProvisioningException.class, failure -> {
                    assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    assertThat(failure.getCode()).isEqualTo("PRACTICAL_ATTEMPT_UNAVAILABLE");
                    assertThat(failure.closesProvisioning()).isFalse();
                });
    }

    /**
     * Verifies that an unstructured transient creation failure keeps its old behavior: the
     * authoritative verification failure is raised instead of the earlier create failure.
     */
    @Test
    void unstructuredCreateFailureDoesNotMaskTheVerificationFailure() {
        GatewayAttemptOpeningOperations wired = operationsWithRealClientFailingWith(503);
        PracticalAttemptProvisioningException verificationFailure = new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "still not ready");
        doThrow(verificationFailure).when(practicalStatus).verify(any(), eq(ORGANIZATION));

        assertThatThrownBy(() -> wired.provision(
                context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false)))
                .isSameAs(verificationFailure);
    }

    /**
     * Verifies that a definitive verification failure, such as a workspace owned by another
     * attempt, wins over the original structured pending problem.
     */
    @Test
    void definitiveVerificationFailureWinsOverTheStructuredPendingProblem() {
        GatewayAttemptOpeningOperations wired = operationsWithRealClientFailingWith(
                503, workspaceProvisioningProblem(), null);
        PracticalAttemptProvisioningException ownerMismatch = new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_INVALID_RESPONSE", HttpStatus.BAD_GATEWAY,
                "Tema 05 returned a workspace for a different attempt or academic context");
        doThrow(ownerMismatch).when(practicalStatus).verify(any(), eq(ORGANIZATION));

        assertThatThrownBy(() -> wired.provision(
                context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false)))
                .isSameAs(ownerMismatch);
    }

    /**
     * Creates an operations instance wired to a mock REST client simulating upstream creation failure.
     *
     * @param upstreamStatus HTTP status code returned by the mock upstream
     * @return configured operations instance
     */
    private GatewayAttemptOpeningOperations operationsWithRealClientFailingWith(int upstreamStatus) {
        return operationsWithRealClientFailingWith(upstreamStatus, "", null);
    }

    /**
     * Creates an operations instance wired to a mock REST client simulating upstream creation failure.
     *
     * @param upstreamStatus HTTP status code returned by the mock upstream
     * @param body upstream response body
     * @param headers upstream response headers
     * @return configured operations instance
     */
    private GatewayAttemptOpeningOperations operationsWithRealClientFailingWith(
            int upstreamStatus, String body, HttpHeaders headers) {
        String path = "/api/practical-challenge/attempts";
        RestClient restClient = mock(RestClient.class);
        RestClient.RequestBodyUriSpec uriSpec = mock(RestClient.RequestBodyUriSpec.class);
        RestClient.RequestBodySpec bodySpec = mock(RestClient.RequestBodySpec.class);
        RestClient.ResponseSpec responseSpec = mock(RestClient.ResponseSpec.class);
        GatewayServiceTokenProvider tokens = mock(GatewayServiceTokenProvider.class);
        when(tokens.tokenFor("practical-challenge-service", "practical-challenge.ping.read", ORGANIZATION)).thenReturn("service-token");
        when(restClient.post()).thenReturn(uriSpec);
        when(uriSpec.uri(path)).thenReturn(bodySpec);
        when(bodySpec.contentType(MediaType.APPLICATION_JSON)).thenReturn(bodySpec);
        when(bodySpec.header(HttpHeaders.AUTHORIZATION, "Bearer service-token")).thenReturn(bodySpec);
        when(bodySpec.body(any(PracticalAttemptCreationRequest.class))).thenReturn(bodySpec);
        when(bodySpec.retrieve()).thenReturn(responseSpec);
        when(responseSpec.toEntity(PracticalAttemptCreationResponse.class))
                .thenThrow(new RestClientResponseException("upstream " + upstreamStatus,
                        HttpStatusCode.valueOf(upstreamStatus), "upstream", headers,
                        body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
        GatewayPracticalAttemptProvisioningClient realClient = new GatewayPracticalAttemptProvisioningClient(
                restClient, tokens, new PracticalChallengeGatewayProperties(
                        path, path + "/{id}/provisioning-status", "practical-challenge-service", "practical-challenge.ping.read"));
        return new GatewayAttemptOpeningOperations(
                new RoadmapOpeningClients(roadmap, roadmapWindow), reservations, realClient,
                practicalStatus, practicalChallenge, theoretical,
                new PracticalProvisioningProperties(1, 0,
                        PracticalProvisioningProperties.DEFAULT_WORKSPACE_DEADLINE_HOURS));
    }

    @Test
    void studentGitPreflightDelegatesToTheGatewayClient() {
        operations.requireStudentGitEligibility(STUDENT, COURSE, CHALLENGE, ORGANIZATION);

        verify(practicalChallenge).requireStudentGitIdentity(STUDENT, COURSE, CHALLENGE, ORGANIZATION);
    }

    @Test
    void theoreticalContentExistsDelegatesToTheTema04ContentCheck() {
        when(theoretical.contentExists(CHALLENGE, ORGANIZATION)).thenReturn(true);

        assertThat(operations.theoreticalContentExists(CHALLENGE, ORGANIZATION)).isTrue();

        verify(theoretical).contentExists(CHALLENGE, ORGANIZATION);
    }

    @Test
    void practicalProvisioningThrowsTheLastFailureWhenEveryRetryStaysUnavailable() {
        GatewayAttemptOpeningOperations retrying = operationsWith(3, 0);
        Clock fixed = Clock.fixed(Instant.parse("2026-11-01T10:00:00Z"), ZoneOffset.UTC);
        retrying.setClock(fixed);
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        PracticalAttemptCreationRequest request = expectedFallbackRequest(fixed);
        PracticalAttemptProvisioningException failure = new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_UNAVAILABLE", HttpStatus.SERVICE_UNAVAILABLE, "still not ready");
        doThrow(failure).when(practicalStatus).verify(request, ORGANIZATION);

        assertThatThrownBy(() -> retrying.provision(context)).isSameAs(failure);

        verify(practicalStatus, times(3)).verify(request, ORGANIZATION);
    }

    @Test
    void aVerificationFailureThatIsNotTransientIsRaisedWithoutRetrying() {
        GatewayAttemptOpeningOperations retrying = operationsWith(3, 0);
        Clock fixed = Clock.fixed(Instant.parse("2026-11-01T10:00:00Z"), ZoneOffset.UTC);
        retrying.setClock(fixed);
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        PracticalAttemptCreationRequest request = expectedFallbackRequest(fixed);
        PracticalAttemptProvisioningException conflict = new PracticalAttemptProvisioningException(
                "PRACTICAL_ATTEMPT_EXISTS", HttpStatus.CONFLICT, "already created");
        doThrow(conflict).when(practicalStatus).verify(request, ORGANIZATION);

        assertThatThrownBy(() -> retrying.provision(context)).isSameAs(conflict);

        verify(practicalStatus, times(1)).verify(request, ORGANIZATION);
    }

    @Test
    void anInterruptedRetryWaitFailsInsteadOfSilentlyContinuing() {
        GatewayAttemptOpeningOperations slow = operationsWith(3, 60000L);
        Clock fixed = Clock.fixed(Instant.parse("2026-11-01T10:00:00Z"), ZoneOffset.UTC);
        slow.setClock(fixed);
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        PracticalAttemptCreationRequest request = expectedFallbackRequest(fixed);
        doThrow(new PracticalAttemptProvisioningException("PRACTICAL_ATTEMPT_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, "workspace not ready")).when(practicalStatus).verify(request, ORGANIZATION);
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> slow.provision(context))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("Interrupted while waiting");

            assertThat(Thread.interrupted())
                    .as("the interrupted flag must be restored for the caller")
                    .isTrue();
        } finally {
            Thread.interrupted();
        }
    }

    /**
     * Constructs an attempt provisioning context for tests.
     *
     * @param type challenge type (theoretical or practical)
     * @param category challenge category
     * @param lifeAtStake whether the attempt stakes a student life
     * @return populated context record
     */
    private AttemptProvisioningContext context(ChallengeType type, ChallengeCategory category, boolean lifeAtStake) {
        return new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, category, type, lifeAtStake, null,
                ItemReservationPolicy.unrestricted(), null, null, false, null, null, null, null, null, null);
    }

    /**
     * Builds the Tema 05 request carrying the technical fallback deadline.
     *
     * @param fixed fixed clock installed on the operations under test
     * @return expected creation request
     */
    private PracticalAttemptCreationRequest expectedFallbackRequest(Clock fixed) {
        return new PracticalAttemptCreationRequest(ATTEMPT, CHALLENGE, STUDENT, COURSE, COURSE,
                fixed.instant().plus(Duration.ofHours(
                        PracticalProvisioningProperties.DEFAULT_WORKSPACE_DEADLINE_HOURS)));
    }

    private static PracticalAttemptCreationRequest expectedAsyncRequest(Instant absoluteDeadline) {
        return new PracticalAttemptCreationRequest(ATTEMPT, CHALLENGE, STUDENT, COURSE, COURSE,
                null, false, null, null, null, null, true, absoluteDeadline, null, null);
    }

    private static String workspaceProvisioningProblem() {
        return """
                {
                  "timestamp": "2026-11-02T09:12:05Z",
                  "type": "https://tpi.utn.frc/errors/workspace-provisioning",
                  "status": 503,
                  "error": "Service Unavailable",
                  "message": "The workspace is still being prepared",
                  "detail": "The workspace is still being prepared",
                  "retry_after_seconds": 9,
                  "title": "Service Unavailable",
                  "instance": "/api/practical-challenge/attempts",
                  "code": "PRACTICAL_WORKSPACE_PROVISIONING",
                  "params": {},
                  "errors": []
                }
                """;
    }

    private static List<UUID> itemIds(ReservationOutcome outcome) {
        return outcome.reservedItems().stream()
                .map(ReservedItem::itemInstanceId)
                .filter(Objects::nonNull)
                .toList();
    }

    @Test
    void mapsTheStudentExceptionClosingInstantAndItsRetriesThroughTheGate() {
        Instant until = Instant.parse("2026-11-20T23:59:59Z");
        when(roadmap.check(STUDENT, COURSE, CHALLENGE)).thenReturn(new RoadmapEligibilityResponse(
                true, null, null, null, new RoadmapNodeParameters(null, 3, null, null), null, null,
                null, null, new RoadmapStudentException(until, 3), until));

        AttemptEligibility eligibility = operations.checkEligibility(STUDENT, COURSE, CHALLENGE);

        assertThat(eligibility.studentExceptionUntil()).isEqualTo(until);
        assertThat(eligibility.nodeParameters().allowedRetries()).isEqualTo(3);
    }

    @Test
    void ignoresTheExceptionClosingInstantWhenTheExceptionOnlyGrantsRetries() {
        Instant cohortCut = Instant.parse("2026-11-01T00:00:00Z");
        when(roadmap.check(STUDENT, COURSE, CHALLENGE)).thenReturn(new RoadmapEligibilityResponse(
                true, null, null, null, null, null, null, null, null,
                new RoadmapStudentException(null, 2), cohortCut));

        AttemptEligibility eligibility = operations.checkEligibility(STUDENT, COURSE, CHALLENGE);

        assertThat(eligibility.studentExceptionUntil()).isNull();
    }

    @Test
    void leavesTheExceptionClosingInstantAbsentWhenTheGateReportsNoException() {
        when(roadmap.check(STUDENT, COURSE, CHALLENGE))
                .thenReturn(new RoadmapEligibilityResponse(true, null, null, null, null, null, null));

        assertThat(operations.checkEligibility(STUDENT, COURSE, CHALLENGE).studentExceptionUntil()).isNull();
    }

    @Test
    void activateAndAbortPracticalDelegateToStatusClient() {
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        UUID key = UUID.randomUUID();
        Instant startedAt = Instant.parse("2026-11-12T10:00:00Z");
        Instant deadline = Instant.parse("2026-11-12T11:00:00Z");
        PracticalAttemptActivationResponse activation = mock(PracticalAttemptActivationResponse.class);
        PracticalAttemptAbortResponse abort = mock(PracticalAttemptAbortResponse.class);
        doReturn(activation).when(practicalStatus)
                .activate(any(PracticalAttemptActivationRequest.class), eq(ORGANIZATION));
        doReturn(abort).when(practicalStatus)
                .abort(any(PracticalAttemptAbortRequest.class), eq(ORGANIZATION));

        assertThat(operations.activatePractical(context, key, startedAt, deadline, "desktop-1"))
                .isSameAs(activation);
        assertThat(operations.abortPractical(context, key, "CANCELLED", "detail"))
                .isSameAs(abort);
    }

    @Test
    void retryWaitSleepsBrieflyAndRecoversWhenStatusBecomesReady() {
        GatewayAttemptOpeningOperations retrying = operationsWith(2, 1L);
        Clock fixed = Clock.fixed(Instant.parse("2026-11-01T10:00:00Z"), ZoneOffset.UTC);
        retrying.setClock(fixed);
        retrying.setClock(null);
        AttemptProvisioningContext context = context(ChallengeType.PRACTICAL, ChallengeCategory.NORMAL, false);
        PracticalAttemptCreationRequest request = expectedFallbackRequest(fixed);
        doThrow(new PracticalAttemptProvisioningException("PRACTICAL_ATTEMPT_UNAVAILABLE",
                HttpStatus.SERVICE_UNAVAILABLE, "not ready"))
                .doNothing()
                .when(practicalStatus).verify(request, ORGANIZATION);

        retrying.provision(context);

        verify(practicalStatus, times(2)).verify(request, ORGANIZATION);
    }

    @Test
    void nullPropertiesFallBackToSingleAttemptAndStudentExceptionUsesAvailableUntilFallback() {
        GatewayAttemptOpeningOperations defaults = new GatewayAttemptOpeningOperations(
                new RoadmapOpeningClients(roadmap, roadmapWindow), reservations, practicalProvisioning,
                practicalStatus, practicalChallenge, theoretical, null);
        Instant until = Instant.parse("2026-11-25T23:59:59Z");
        when(roadmap.check(STUDENT, COURSE, CHALLENGE)).thenReturn(new RoadmapEligibilityResponse(
                true, null, null, null, null, null, null, null, null,
                new RoadmapStudentException(until, 1), null));

        AttemptEligibility eligibility = defaults.checkEligibility(STUDENT, COURSE, CHALLENGE);

        assertThat(eligibility.studentExceptionUntil()).isEqualTo(until);
    }

    private AttemptProvisioningContext practicalWithTimeLimit(TimeLimitAction action) {
        return new AttemptProvisioningContext(
                ATTEMPT, ORGANIZATION, CHALLENGE, STUDENT, COURSE, ChallengeCategory.NORMAL, ChallengeType.PRACTICAL,
                false, null, ItemReservationPolicy.unrestricted(), action, null, false, null, null, null, null, null,
                null);
    }

    private PracticalAttemptActivationRequest sentActivation(GatewayAttemptOpeningOperations target,
            AttemptProvisioningContext context, Instant deadline) {
        target.activatePractical(context, UUID.randomUUID(), Instant.parse("2026-11-22T07:20:30Z"), deadline,
                "desktop-1");
        ArgumentCaptor<PracticalAttemptActivationRequest> sent =
                ArgumentCaptor.forClass(PracticalAttemptActivationRequest.class);
        verify(practicalStatus).activate(sent.capture(), eq(ORGANIZATION));
        return sent.getValue();
    }

    @Test
    void activationOfMarkLateSendsPolicyAndLateUntilFromAbandonParameter() {
        Instant deadline = Instant.parse("2026-11-22T07:35:30.983989Z");

        PracticalAttemptActivationRequest request = sentActivation(operations,
                practicalWithTimeLimit(TimeLimitAction.MARK_LATE), deadline);

        assertThat(request.onTimeLimit()).isEqualTo("MARK_LATE");
        assertThat(request.lateUntil()).isEqualTo(deadline.plus(Duration.ofHours(48)));
    }

    @Test
    void activationOfMarkLateUsesTheOrganizationAbandonHours() {
        GatewayAttemptOpeningOperations custom = operationsWith(1, 0);
        custom.setExpirationProperties(new AttemptExpirationProperties(24, 72, 168, 24));
        Instant deadline = Instant.parse("2026-11-22T07:35:30Z");

        PracticalAttemptActivationRequest request = sentActivation(custom,
                practicalWithTimeLimit(TimeLimitAction.MARK_LATE), deadline);

        assertThat(request.lateUntil()).isEqualTo(deadline.plus(Duration.ofHours(24)));
    }

    @Test
    void activationOfSubmitOrCloseSendsPolicyWithoutLateUntil() {
        Instant deadline = Instant.parse("2026-11-22T07:35:30Z");

        PracticalAttemptActivationRequest request = sentActivation(operations,
                practicalWithTimeLimit(TimeLimitAction.CLOSE), deadline);

        assertThat(request.onTimeLimit()).isEqualTo("CLOSE");
        assertThat(request.lateUntil()).isNull();
    }

    @Test
    void activationWithoutDeadlineSendsNoLateUntil() {
        PracticalAttemptActivationRequest request = sentActivation(operations,
                practicalWithTimeLimit(TimeLimitAction.MARK_LATE), null);

        assertThat(request.onTimeLimit()).isEqualTo("MARK_LATE");
        assertThat(request.lateUntil()).isNull();
    }

    @Test
    void activationRequestSerializesSnakeCaseAndOmitsNulls() throws Exception {
        ObjectMapper mapper = new ObjectMapper().findAndRegisterModules();
        PracticalAttemptActivationRequest late = new PracticalAttemptActivationRequest(ATTEMPT, STUDENT, COURSE,
                null, Instant.parse("2026-11-22T07:20:30Z"), Instant.parse("2026-11-22T07:35:30Z"), UUID.randomUUID(),
                "MARK_LATE", Instant.parse("2026-11-24T07:35:30Z"));
        PracticalAttemptActivationRequest plain = new PracticalAttemptActivationRequest(ATTEMPT, STUDENT, COURSE,
                null, Instant.parse("2026-11-22T07:20:30Z"), null, UUID.randomUUID(), null, null);

        assertThat(mapper.readTree(mapper.writeValueAsString(late)).has("on_time_limit")).isTrue();
        assertThat(mapper.readTree(mapper.writeValueAsString(late)).has("late_until")).isTrue();
        assertThat(mapper.readTree(mapper.writeValueAsString(plain)).has("on_time_limit")).isFalse();
        assertThat(mapper.readTree(mapper.writeValueAsString(plain)).has("late_until")).isFalse();
    }
}
