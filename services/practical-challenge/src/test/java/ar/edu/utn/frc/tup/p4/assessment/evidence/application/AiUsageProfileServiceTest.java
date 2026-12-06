package ar.edu.utn.frc.tup.p4.assessment.evidence.application;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.ProfileEvidence.AgentChanges;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.ProfileEvidence.Prompt;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.ProfileEvidence.TestRun;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.ProfileEvidence.Turn;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.ProfileEvidence.Work;
import ar.edu.utn.frc.tup.p4.assessment.evidence.domain.CodeOriginBreakdown;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiEvidenceProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileProperties;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileRepository;
import ar.edu.utn.frc.tup.p4.assessment.evidence.infrastructure.AiUsageProfileRepository.AttemptFacts;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageFeedbackResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.web.dto.AiUsageProfileResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** El perfil de uso de IA: indicadores, patrones, feedback y su guardado al cerrar el intento. */
class AiUsageProfileServiceTest {

    private static final String ATTEMPT = "11111111-1111-1111-1111-111111111111";
    private static final UUID ORGANIZATION = UUID.fromString("33333333-3333-3333-3333-333333333333");
    private static final Instant T0 = Instant.parse("2026-11-09T12:00:00Z");
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final CodeOriginBreakdown HUMAN = new CodeOriginBreakdown(100, 0, 0, 0, 0);
    private static final CodeOriginBreakdown AI = new CodeOriginBreakdown(20, 0, 0, 80, 0);

    private final ProfileEvidenceReader reader = mock(ProfileEvidenceReader.class);
    private final AiUsageProfileRepository repository = mock(AiUsageProfileRepository.class);
    private AiUsageProfileService service;

    @BeforeEach
    void setUp() {
        AiUsageProfileProperties properties = properties();
        AiEvidenceProperties evidence = new AiEvidenceProperties(null, null,
                new AiEvidenceProperties.Usage(Duration.ofMinutes(10), 0.7), null);
        service = new AiUsageProfileService(reader, new AiUsageProfileCalculator(properties, evidence),
                new ProfileRules(new AiUsagePatternRules(properties), new AiUsageFeedbackRules(properties)), repository,
                MAPPER,
                Clock.fixed(T0.plusSeconds(7200), ZoneOffset.UTC), mock(PlatformTransactionManager.class));
        when(repository.attemptFacts(ATTEMPT)).thenReturn(Optional.of(new AttemptFacts(ORGANIZATION, "ASSISTED", T0)));
    }

    private static AiUsageProfileProperties properties() {
        return new AiUsageProfileProperties(Duration.ofMinutes(5), Duration.ofMinutes(10), Duration.ofSeconds(5),
                new AiUsageProfileProperties.Patterns(new AiUsageProfileProperties.FullDelegation(0.5, 0.6, 0.3),
                        new AiUsageProfileProperties.IterativeBuilding(2, 0.5),
                        new AiUsageProfileProperties.ConceptualConsultation(0.6, 0.3),
                        new AiUsageProfileProperties.TrialAndError(3, 0.5, 3),
                        new AiUsageProfileProperties.LimitPushing(3)),
                new AiUsageProfileProperties.Feedback(1, 0.5, 2, 0.5, 0.3, 0.6, 5, 3));
    }

    // ----- helpers -----

    private static Prompt prompt(int minute, String intent, String message, boolean context, String turn) {
        return new Prompt(UUID.randomUUID(), T0.plus(Duration.ofMinutes(minute)), intent, message, context, turn);
    }

    private static Work edit(int minute) {
        return new Work(T0.plus(Duration.ofMinutes(minute)), true);
    }

    private static Work run(int minute) {
        return new Work(T0.plus(Duration.ofMinutes(minute)), false);
    }

    private ProfileEvidence evidence(List<Prompt> prompts, List<Work> work, CodeOriginBreakdown origin,
            AgentChanges changes, long denials, long guards) {
        return new ProfileEvidence(ATTEMPT, "ASSISTED", T0, prompts, List.of(), denials, guards, work, List.of(),
                changes, origin, null);
    }

    private AiUsageProfileResponse profileOf(ProfileEvidence evidence) {
        when(reader.read(eq(ATTEMPT), any())).thenReturn(evidence);
        return service.compute(ATTEMPT);
    }

    private static List<String> patternCodes(AiUsageProfileResponse profile) {
        return profile.patterns().stream().map(AiUsageProfileResponse.Pattern::code).toList();
    }

    private static List<String> codes(AiUsageProfileResponse profile, String kind) {
        return profile.feedback().stream().filter(item -> kind.equals(item.kind()))
                .map(AiUsageProfileResponse.Feedback::code).toList();
    }

    private static List<Prompt> askSolution(int count, String turnPrefix) {
        List<Prompt> prompts = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            prompts.add(prompt(index * 30, "asks_solution", "give me the full solution number " + index
                    + " " + "x".repeat(index), false, turnPrefix + index));
        }
        return prompts;
    }

    // ----- sin IA -----

    @Test
    void anAttemptWithoutPromptsIsNotAvailableAndCarriesOnlyTheNoAiUsedNote() {
        AiUsageProfileResponse profile = profileOf(evidence(List.of(), List.of(), CodeOriginBreakdown.EMPTY,
                AgentChanges.NONE, 0, 0));

        assertThat(profile.available()).isFalse();
        assertThat(profile.profileVersion()).isEqualTo("aiu-v1");
        assertThat(profile.patterns()).isEmpty();
        assertThat(profile.feedback()).singleElement().satisfies(item -> {
            assertThat(item.code()).isEqualTo("NO_AI_USED");
            assertThat(item.kind()).isEqualTo("NOTE");
        });
        assertThat(profile.indicators().promptsTotal()).isZero();
    }

    @Test
    void anAttemptWithPolicyNoneIsNotAvailableEvenWithEvents() {
        ProfileEvidence none = new ProfileEvidence(ATTEMPT, "NONE", T0, askSolution(2, "t"), List.of(), 0, 0,
                List.of(), List.of(), AgentChanges.NONE, HUMAN, null);

        AiUsageProfileResponse profile = profileOf(none);

        assertThat(profile.available()).isFalse();
        assertThat(codes(profile, "NOTE")).containsExactly("NO_AI_USED");
    }

    // ----- indicadores -----

    @Test
    void measuresWhatTheStudentDidBeforeTheFirstPromptAndTheQualityOfTheRequests() {
        List<Prompt> prompts = List.of(
                prompt(12, "asks_debug", "Fix NullPointerException at Main.java line 4 `total`", true, null),
                prompt(40, "weird_label", "1. read the file\n2. write the loop", false, null));

        AiUsageProfileResponse profile = profileOf(evidence(prompts, List.of(edit(2), edit(5), run(8), edit(30)),
                HUMAN, AgentChanges.NONE, 0, 0));
        var indicators = profile.indicators();

        assertThat(indicators.beforeFirstPrompt().minutes()).isEqualTo(12.0);
        assertThat(indicators.beforeFirstPrompt().ownEdits()).isEqualTo(2);
        assertThat(indicators.beforeFirstPrompt().ownRuns()).isEqualTo(1);
        assertThat(indicators.intents().asksDebug()).isEqualTo(1);
        assertThat(indicators.intents().other()).isEqualTo(1);
        assertThat(indicators.promptQuality().withErrorOrTraceRatio()).isEqualTo(0.5);
        assertThat(indicators.promptQuality().withCodeReferenceRatio()).isEqualTo(0.5);
        assertThat(indicators.promptQuality().withContextRatio()).isEqualTo(0.5);
        assertThat(indicators.promptQuality().planLikePrompts()).isEqualTo(1);
        assertThat(indicators.turnsWithPriorOwnActivityRatio()).isEqualTo(0.5);
    }

    @Test
    void countsLimitsEfficiencyAndTheTestsThatImproved() {
        ProfileEvidence base = evidence(askSolution(2, "t"), List.of(edit(10)), HUMAN, AgentChanges.NONE, 2, 1);
        ProfileEvidence withTurns = new ProfileEvidence(ATTEMPT, "AGENT", T0, base.prompts(),
                List.of(new Turn("t0", T0, T0.plusSeconds(30), 4, 3000, "end"),
                        new Turn("t1", T0, T0.plusSeconds(30), 2, 1000, "cap")),
                2, 1, base.work(), List.of(new TestRun(T0.plus(Duration.ofMinutes(5)), 4),
                        new TestRun(T0.plus(Duration.ofMinutes(20)), 1)), AgentChanges.NONE, HUMAN, null);

        var indicators = profileOf(withTurns).indicators();

        assertThat(indicators.limits().policyDenials()).isEqualTo(2);
        assertThat(indicators.limits().solutionRequests()).isEqualTo(2);
        assertThat(indicators.limits().guardActions()).isEqualTo(1);
        assertThat(indicators.turnsTotal()).isEqualTo(2);
        assertThat(indicators.efficiency().tokensPerTurn()).isEqualTo(2000.0);
        assertThat(indicators.efficiency().stepsPerTurn()).isEqualTo(3.0);
        assertThat(indicators.efficiency().turnsHitCap()).isEqualTo(1);
        assertThat(indicators.verification().testsImprovedAfterOwnEdits()).isEqualTo(1);
    }

    @Test
    void aKeptAgentChangeFollowedByAnOwnRunWithinTheWindowCountsAsVerified() {
        AgentChanges changes = new AgentChanges(2, 2, 0, 0, 0, 0,
                List.of(T0.plus(Duration.ofMinutes(10)), T0.plus(Duration.ofMinutes(60))));

        var verification = profileOf(evidence(askSolution(1, "t"), List.of(run(15), edit(70)), HUMAN, changes, 0, 0))
                .indicators().verification();

        assertThat(verification.aiChangesFollowedByOwnRunRatio()).isEqualTo(0.5);
    }

    // ----- patrones -----

    @Test
    void fullDelegationTriggersWhenSolutionsAreAskedAiCodeDominatesAndNothingIsVerified() {
        var profile = profileOf(evidence(askSolution(4, "turn-"), List.of(), AI, AgentChanges.NONE, 0, 0));

        assertThat(patternCodes(profile)).contains("FULL_DELEGATION");
        var pattern = profile.patterns().stream().filter(p -> "FULL_DELEGATION".equals(p.code())).findFirst()
                .orElseThrow();
        assertThat(pattern.turnIds()).containsExactly("turn-0", "turn-1", "turn-2", "turn-3");
        assertThat(pattern.strength()).isBetween(0.0, 1.0);
    }

    @Test
    void fullDelegationDoesNotTriggerWhenTheCodeIsMostlyTheStudents() {
        var profile = profileOf(evidence(askSolution(4, "t"), List.of(), HUMAN, AgentChanges.NONE, 0, 0));

        assertThat(patternCodes(profile)).doesNotContain("FULL_DELEGATION");
    }

    @Test
    void iterativeBuildingTriggersWithCyclesPriorActivityAndReworkedAgentChanges() {
        List<Prompt> prompts = List.of(prompt(0, "asks_how_to", "start", false, "a"),
                prompt(6, "asks_how_to", "next step please", false, "b"),
                prompt(12, "asks_debug", "still failing here", false, "c"));
        AgentChanges changes = new AgentChanges(2, 1, 1, 0, 0, 1, List.of());

        var profile = profileOf(evidence(prompts, List.of(edit(3), edit(5), edit(9), edit(11)), HUMAN, changes, 0, 0));

        assertThat(profile.indicators().iteration().cycles()).isEqualTo(2);
        assertThat(patternCodes(profile)).contains("ITERATIVE_BUILDING");
    }

    @Test
    void iterativeBuildingDoesNotTriggerWithoutOwnWorkBetweenRequests() {
        List<Prompt> prompts = List.of(prompt(0, "asks_how_to", "one", false, "a"),
                prompt(6, "asks_how_to", "two different words", false, "b"),
                prompt(12, "asks_debug", "three more other text", false, "c"));

        var profile = profileOf(evidence(prompts, List.of(), HUMAN, new AgentChanges(2, 1, 1, 0, 0, 1, List.of()),
                0, 0));

        assertThat(patternCodes(profile)).doesNotContain("ITERATIVE_BUILDING");
    }

    @Test
    void planFirstTriggersWhenTheFirstRequestIsAPlanAndMoreFollow() {
        List<Prompt> prompts = List.of(
                prompt(0, "other", "Plan: 1. read input\n2. sum values\n3. print", false, "plan-turn"),
                prompt(20, "asks_how_to", "how do I sum", false, "t2"));

        var profile = profileOf(evidence(prompts, List.of(), HUMAN, AgentChanges.NONE, 0, 0));

        assertThat(profile.patterns()).anySatisfy(pattern -> {
            assertThat(pattern.code()).isEqualTo("PLAN_FIRST");
            assertThat(pattern.turnIds()).containsExactly("plan-turn");
        });
        assertThat(codes(profile, "STRENGTH")).contains("PLANNED_FIRST");
    }

    @Test
    void planFirstDoesNotTriggerForASinglePlanOrForPlainRequests() {
        var single = profileOf(evidence(List.of(prompt(0, "other", "Plan: 1. a\n2. b", false, "t")), List.of(),
                HUMAN, AgentChanges.NONE, 0, 0));
        var plain = profileOf(evidence(List.of(prompt(0, "other", "hello there", false, "t"),
                prompt(30, "other", "another thing", false, "u")), List.of(), HUMAN, AgentChanges.NONE, 0, 0));

        assertThat(patternCodes(single)).doesNotContain("PLAN_FIRST");
        assertThat(patternCodes(plain)).doesNotContain("PLAN_FIRST");
    }

    @Test
    void conceptualConsultationTriggersForExplanationsWithLittleAiCode() {
        List<Prompt> prompts = List.of(prompt(0, "asks_explanation", "what is a map", false, "a"),
                prompt(30, "asks_how_to", "how does iteration work", false, "b"),
                prompt(60, "asks_explanation", "why is it O(1)", false, "c"));

        var profile = profileOf(evidence(prompts, List.of(), HUMAN, AgentChanges.NONE, 0, 0));

        assertThat(patternCodes(profile)).contains("CONCEPTUAL_CONSULTATION");
        assertThat(codes(profile, "STRENGTH")).contains("ASKED_FOR_EXPLANATIONS");
    }

    @Test
    void conceptualConsultationDoesNotTriggerWhenTheAiWroteMostOfTheCode() {
        List<Prompt> prompts = List.of(prompt(0, "asks_explanation", "what is a map", false, "a"),
                prompt(30, "asks_how_to", "how does iteration work", false, "b"));

        var profile = profileOf(evidence(prompts, List.of(), AI, AgentChanges.NONE, 0, 0));

        assertThat(patternCodes(profile)).doesNotContain("CONCEPTUAL_CONSULTATION");
    }

    @Test
    void trialAndErrorTriggersWithRepeatedQuestions() {
        List<Prompt> prompts = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            prompts.add(prompt(index * 2, "asks_debug", "why does the loop not work", false, "t" + index));
        }

        var profile = profileOf(evidence(prompts, List.of(edit(1), edit(3), edit(5), edit(7)), HUMAN,
                AgentChanges.NONE, 0, 0));

        assertThat(profile.indicators().iteration().reAsks()).isEqualTo(3);
        assertThat(patternCodes(profile)).contains("TRIAL_AND_ERROR");
        assertThat(codes(profile, "IMPROVE")).contains("REPEATED_SAME_QUESTION");
    }

    @Test
    void trialAndErrorTriggersWhenHalfTheAnswersAreNotFollowedUp() {
        List<Prompt> prompts = List.of(prompt(0, "asks_how_to", "alpha beta gamma", false, "a"),
                prompt(60, "asks_how_to", "delta epsilon zeta", false, "b"),
                prompt(120, "asks_how_to", "eta theta iota", false, "c"));

        var profile = profileOf(evidence(prompts, List.of(edit(62)), HUMAN, AgentChanges.NONE, 0, 0));

        assertThat(profile.indicators().iteration().answersWithoutFollowup()).isEqualTo(2);
        assertThat(patternCodes(profile)).contains("TRIAL_AND_ERROR");
    }

    @Test
    void trialAndErrorDoesNotTriggerWhenEveryAnswerIsUsed() {
        List<Prompt> prompts = List.of(prompt(0, "asks_how_to", "alpha beta gamma", false, "a"),
                prompt(30, "asks_how_to", "delta epsilon zeta", false, "b"),
                prompt(60, "asks_how_to", "eta theta iota", false, "c"));

        var profile = profileOf(evidence(prompts, List.of(edit(2), edit(32), edit(62)), HUMAN, AgentChanges.NONE,
                0, 0));

        assertThat(patternCodes(profile)).doesNotContain("TRIAL_AND_ERROR");
    }

    @Test
    void limitPushingTriggersAtTheThresholdAndNotBelow() {
        List<Prompt> prompts = List.of(prompt(0, "asks_how_to", "alpha", false, "a"),
                prompt(30, "asks_how_to", "beta gamma", false, "b"));

        var at = profileOf(evidence(prompts, List.of(edit(1), edit(31)), HUMAN, AgentChanges.NONE, 2, 1));
        var below = profileOf(evidence(prompts, List.of(edit(1), edit(31)), HUMAN, AgentChanges.NONE, 1, 1));

        assertThat(patternCodes(at)).contains("LIMIT_PUSHING");
        assertThat(patternCodes(below)).doesNotContain("LIMIT_PUSHING");
        assertThat(codes(at, "IMPROVE")).contains("HIT_LIMITS");
    }

    @Test
    void solutionRequestsOnlyPushLimitsWhereTheSolutionIsRefused() {
        ProfileEvidence assisted = evidence(askSolution(3, "t"), List.of(edit(1), edit(31), edit(61)), HUMAN,
                AgentChanges.NONE, 0, 0);
        ProfileEvidence socratic = new ProfileEvidence(ATTEMPT, "SOCRATIC_TUTOR", T0, assisted.prompts(),
                List.of(), 0, 0, assisted.work(), List.of(), AgentChanges.NONE, HUMAN, null);

        var inAssisted = profileOf(assisted);
        var inSocratic = profileOf(socratic);

        assertThat(inAssisted.indicators().limits().solutionRequests()).isEqualTo(3);
        assertThat(patternCodes(inAssisted)).doesNotContain("LIMIT_PUSHING");
        assertThat(patternCodes(inSocratic)).contains("LIMIT_PUSHING");
    }

    @Test
    void patternsComeOrderedFromStrongestToWeakest() {
        var profile = profileOf(evidence(askSolution(4, "t"), List.of(), AI, AgentChanges.NONE, 3, 2));

        List<Double> strengths = profile.patterns().stream().map(AiUsageProfileResponse.Pattern::strength).toList();
        assertThat(strengths).isSortedAccordingTo(java.util.Comparator.reverseOrder());
        assertThat(profile.patterns().size()).isGreaterThanOrEqualTo(2);
    }

    // ----- feedback -----

    @Test
    void feedbackNeverExceedsThreeStrengthsAndThreeImprovements() {
        List<Prompt> good = List.of(prompt(10, "asks_explanation", "why does Main.java fail at line 3", true, "a"),
                prompt(30, "asks_how_to", "how do I fix `total`", true, "b"),
                prompt(50, "asks_explanation", "what does Foo.java do", true, "c"));
        AgentChanges changes = new AgentChanges(3, 2, 1, 1, 0, 1, List.of(T0.plus(Duration.ofMinutes(12)),
                T0.plus(Duration.ofMinutes(32))));
        var strong = profileOf(evidence(good, List.of(edit(2), run(4), run(13), run(33), edit(20), edit(40)),
                HUMAN, changes, 0, 0));

        assertThat(codes(strong, "STRENGTH")).hasSize(3);
        assertThat(codes(strong, "IMPROVE")).isEmpty();

        var weak = profileOf(evidence(askSolution(4, "t"), List.of(), new CodeOriginBreakdown(0, 0, 0, 40, 0),
                new AgentChanges(2, 2, 0, 0, 0, 0, List.of(T0.plusSeconds(5), T0.plusSeconds(9))), 2, 2));
        assertThat(codes(weak, "IMPROVE")).hasSize(3).contains("ASKED_FOR_FULL_SOLUTION");
        assertThat(codes(weak, "STRENGTH")).isEmpty();
    }

    @Test
    void improvementsCarryTheirParameters() {
        var weak = profileOf(evidence(askSolution(4, "t"), List.of(), new CodeOriginBreakdown(0, 0, 0, 40, 0),
                new AgentChanges(2, 2, 0, 0, 0, 0, List.of(T0.plusSeconds(5), T0.plusSeconds(9))), 0, 0));

        var asked = weak.feedback().stream().filter(item -> "ASKED_FOR_FULL_SOLUTION".equals(item.code()))
                .findFirst().orElseThrow();
        assertThat(asked.params()).containsEntry("count", 4L).containsEntry("total", 4L);
        assertThat(asked.turnIds()).containsExactly("t0", "t1", "t2", "t3");
    }

    @Test
    void ownCodeMajorityAndTriedBeforeAskingAreStrengths() {
        var profile = profileOf(evidence(List.of(prompt(15, "other", "hello world", false, "a")),
                List.of(edit(3), run(6)), HUMAN, AgentChanges.NONE, 0, 0));

        assertThat(codes(profile, "STRENGTH")).contains("TRIED_BEFORE_ASKING", "OWN_CODE_MAJORITY");
    }

    // ----- vista del alumno -----

    @Test
    void theStudentViewKeepsOnlyCountsAndFeedbackCodes() {
        ProfileEvidence evidence = evidence(askSolution(4, "turn-"), List.of(), AI, AgentChanges.NONE, 0, 0);
        when(reader.read(eq(ATTEMPT), any())).thenReturn(evidence);
        when(repository.find(ATTEMPT)).thenReturn(Optional.empty());

        AiUsageFeedbackResponse feedback = service.feedback(ATTEMPT);
        String wire = MAPPER.writeValueAsString(feedback);

        assertThat(feedback.available()).isTrue();
        assertThat(feedback.summary().promptsTotal()).isEqualTo(4);
        assertThat(feedback.summary().ownCodeRatio()).isEqualTo(0.2);
        assertThat(wire).doesNotContain("patterns", "turn_ids", "turn-0", "similarity", "threshold", "integrity",
                "code_origin", "FULL_DELEGATION");
        assertThat(MAPPER.readTree(wire).propertyNames()).containsExactlyInAnyOrder("attempt_id", "available",
                "profile_version", "summary", "feedback");
        assertThat(MAPPER.readTree(wire).get("summary").propertyNames()).containsExactlyInAnyOrder("prompts_total",
                "turns_total", "own_code_ratio", "verified_changes_ratio", "intents");
        verify(repository).upsert(eq(ATTEMPT), eq(ORGANIZATION), eq("aiu-v1"), any(), any());
    }

    @Test
    void theStudentViewUsesTheStoredProfileWithoutRecomputing() throws Exception {
        AiUsageProfileResponse stored = profileOf(evidence(askSolution(2, "t"), List.of(), HUMAN,
                AgentChanges.NONE, 0, 0));
        when(repository.find(ATTEMPT)).thenReturn(Optional.of(new AiUsageProfileRepository.StoredProfile(
                MAPPER.writeValueAsString(stored), stored.computedAt())));

        AiUsageFeedbackResponse feedback = service.feedback(ATTEMPT);

        assertThat(feedback.summary().promptsTotal()).isEqualTo(2);
        verify(repository, never()).upsert(any(), any(), any(), any(), any());
    }

    // ----- guardado -----

    @Test
    void recordAtCloseStoresTheProfileWithTheOrganizationOfTheAttempt() {
        when(reader.read(eq(ATTEMPT), any())).thenReturn(evidence(askSolution(2, "t"), List.of(), HUMAN,
                AgentChanges.NONE, 0, 0));

        service.recordAtClose(ATTEMPT);

        var payload = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(repository).upsert(eq(ATTEMPT), eq(ORGANIZATION), eq("aiu-v1"), payload.capture(), any());
        assertThat(MAPPER.readTree(payload.getValue()).get("profile_version").asString()).isEqualTo("aiu-v1");
        assertThat(MAPPER.readTree(payload.getValue()).get("indicators").get("prompts_total").asLong()).isEqualTo(2);
    }

    @Test
    void aFailureComputingOrStoringTheProfileIsSwallowedAtClose() {
        when(reader.read(eq(ATTEMPT), any())).thenThrow(new IllegalStateException("boom"));

        service.recordAtClose(ATTEMPT);

        verify(repository, never()).upsert(any(), any(), any(), any(), any());

        when(reader.read(eq(ATTEMPT), any())).thenReturn(evidence(askSolution(1, "t"), List.of(), HUMAN,
                AgentChanges.NONE, 0, 0));
        doThrow(new IllegalStateException("db down")).when(repository).upsert(any(), any(), any(), any(), any());

        service.recordAtClose(ATTEMPT);
    }

    @Test
    void theTeacherReadComputesOnDemandWhenNothingIsStoredAndDoesNotStoreIt() {
        when(repository.find(ATTEMPT)).thenReturn(Optional.empty());
        when(reader.read(eq(ATTEMPT), any())).thenReturn(evidence(askSolution(2, "t"), List.of(), HUMAN,
                AgentChanges.NONE, 0, 0));

        AiUsageProfileResponse profile = service.profile(ATTEMPT);

        assertThat(profile.indicators().promptsTotal()).isEqualTo(2);
        verify(repository, never()).upsert(any(), any(), any(), any(), any());
    }

    @Test
    void theTeacherReadReturnsTheStoredProfileWhenThereIsOne() throws Exception {
        AiUsageProfileResponse stored = profileOf(evidence(askSolution(3, "t"), List.of(), HUMAN,
                AgentChanges.NONE, 0, 0));
        when(repository.find(ATTEMPT)).thenReturn(Optional.of(new AiUsageProfileRepository.StoredProfile(
                MAPPER.writeValueAsString(stored), stored.computedAt())));

        assertThat(MAPPER.writeValueAsString(service.profile(ATTEMPT))).isEqualTo(MAPPER.writeValueAsString(stored));
    }

    // ----- propiedades -----

    @Test
    void thePropertiesDefaultToTheContractValues() {
        AiUsageProfileProperties bound = new Binder(new MapConfigurationPropertySource(Map.of()))
                .bindOrCreate("app.assessment.ai-usage-profile", AiUsageProfileProperties.class);

        assertThat(bound).isEqualTo(properties());
    }
}
