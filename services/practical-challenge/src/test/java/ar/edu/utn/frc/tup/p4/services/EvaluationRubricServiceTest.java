package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricResponse;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StyleCheck;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Unit tests of rubric selection: preset resolution, immutable custom
 * versions, applicability and attempt pinning.
 */
class EvaluationRubricServiceTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String CREATOR_ID = "professor-1";
    private static final String COHORT = "cohort-1";
    private static final String ATTEMPT_ID = "attempt-1";

    private EvaluationProfileJpaRepository profiles;
    private ProfileDimensionWeightJpaRepository weights;
    private PracticalChallengeJpaRepository challenges;
    private AttemptJpaRepository attempts;
    private EngineCorrectionJpaRepository corrections;
    private EvaluationProfileMapper mapper;
    private EngineService engine;
    private TeachingMembershipPort memberships;
    private ChallengeAccessPolicy access;

    private EvaluationRubricService service;
    private EvaluationProfile engineProfile;
    private EvaluationProfileEntity preset;
    private UUID presetId;
    private PracticalChallengeEntity challenge;

    @BeforeEach
    void setUp() {
        profiles = mock(EvaluationProfileJpaRepository.class);
        weights = mock(ProfileDimensionWeightJpaRepository.class);
        challenges = mock(PracticalChallengeJpaRepository.class);
        attempts = mock(AttemptJpaRepository.class);
        corrections = mock(EngineCorrectionJpaRepository.class);
        mapper = mock(EvaluationProfileMapper.class);
        engine = mock(EngineService.class);
        when(engine.isAsynchronous()).thenReturn(false);
        memberships = mock(TeachingMembershipPort.class);
        access = new ChallengeAccessPolicy(new RequestTeachingMemberships(memberships));

        service = new EvaluationRubricService(profiles, weights, challenges, attempts, corrections,
                mapper, new StaticAnalyzerRegistry(), engine,
                javaRegistry(), supportFor(new StaticAnalyzerRegistry()), access);

        engineProfile = EvaluationProfile.builder()
                .id("introductory").version(1).language(ProgrammingLanguage.JAVA).sandboxImageId("img")
                .correctnessThreshold(BigDecimal.valueOf(60))
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(40))
                .weight(DimensionType.PERFORMANCE, BigDecimal.valueOf(20))
                .weight(DimensionType.COMPLEXITY, BigDecimal.valueOf(20))
                .weight(DimensionType.STYLE, BigDecimal.valueOf(20))
                .build();
        when(mapper.toProfile(any(), any())).thenReturn(engineProfile);

        presetId = UUID.randomUUID();
        preset = presetProfile(presetId, "intro", 1, true);
        challenge = challenge(null, null, "JAVA");
        own(challenge);
    }

    // --- catalog -------------------------------------------------------------

    @Test
    void catalogKeepsTheLatestVersionOfEachPreset() {
        EvaluationProfileEntity oldVersion = presetProfile(UUID.randomUUID(), "intro", 1, true);
        EvaluationProfileEntity newVersion = presetProfile(UUID.randomUUID(), "intro", 2, true);
        EvaluationProfileEntity other = presetProfile(UUID.randomUUID(), "advanced", 1, true);
        when(profiles.findAllByOwnerChallengeIdIsNullAndActiveTrueOrderByNameAscVersionDesc())
                .thenReturn(List.of(newVersion, oldVersion, other));

        List<EvaluationRubricResponse> catalog = service.catalog();

        assertThat(catalog).hasSize(2);
        EvaluationRubricResponse intro = catalog.stream()
                .filter(response -> response.profileName().equals("intro")).findFirst().orElseThrow();
        assertThat(intro.profileVersion()).isEqualTo(2);
    }

    @Test
    void catalogIsEmptyWhenNoPresetIsPublished() {
        when(profiles.findAllByOwnerChallengeIdIsNullAndActiveTrueOrderByNameAscVersionDesc())
                .thenReturn(List.of());

        assertThat(service.catalog()).isEmpty();
    }

    // --- read ----------------------------------------------------------------

    @Test
    void readReturnsTheExactSelectedProfile() {
        challenge = challenge(presetId, null, "JAVA");
        own(challenge);
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));

        EvaluationRubricResponse response = service.read(CHALLENGE_ID, CREATOR_ID);

        assertThat(response.mode()).isEqualTo("preset");
        assertThat(response.evaluationProfileId()).isEqualTo(presetId);
    }

    @Test
    void readResolvesAndSelectsALegacyProfileByName() {
        challenge = challenge(null, "intro", "JAVA");
        own(challenge);
        when(profiles.findFirstByNameAndActiveTrueOrderByVersionDesc("intro")).thenReturn(Optional.of(preset));

        service.read(CHALLENGE_ID, CREATOR_ID);

        assertThat(challenge.getEvaluationProfileId()).isEqualTo(presetId);
    }

    @Test
    void readFallsBackToTheDefaultProfileWhenTheLegacyNameIsMissing() {
        challenge = challenge(null, "   ", "JAVA");
        own(challenge);
        when(profiles.findFirstByNameAndActiveTrueOrderByVersionDesc("introductory"))
                .thenReturn(Optional.of(preset));

        assertThat(service.read(CHALLENGE_ID, CREATOR_ID).profileName()).isEqualTo("intro");
    }

    @Test
    void readRejectsAnUnknownChallenge() {
        when(challenges.findByIdForReferenceUpdate(CHALLENGE_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.read(CHALLENGE_ID, CREATOR_ID))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void withoutACohortReadHidesChallengesFromCallersThatAreNotTheCreator() {
        assertThatThrownBy(() -> service.read(CHALLENGE_ID, "intruder"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void aProfessorOfTheCohortReadsAndSelectsTheRubricWhoeverCreatedTheChallenge() {
        challenge = challenge(null, "intro", "JAVA", COHORT);
        own(challenge);
        teach("co-teacher", TeachingRole.PROFESSOR);
        when(profiles.findFirstByNameAndActiveTrueOrderByVersionDesc("intro")).thenReturn(Optional.of(preset));
        stubPresetLookup();

        assertThat(service.read(CHALLENGE_ID, "co-teacher").mode()).isEqualTo("preset");
        var response = service.select(CHALLENGE_ID, "co-teacher",
                new EvaluationRubricRequest("preset", "intro", BigDecimal.ONE, null));

        assertThat(response.evaluationProfileId()).isEqualTo(presetId);
        assertThat(challenge.getEvaluationProfileId()).isEqualTo(presetId);
    }

    @Test
    void aReadOnlyTeacherOfTheCohortReadsWithoutWritingAndIsForbiddenToSelect() {
        challenge = challenge(null, "intro", "JAVA", COHORT);
        own(challenge);
        teach("reader", TeachingRole.PROFESSOR_READ_ONLY);
        when(profiles.findFirstByNameAndActiveTrueOrderByVersionDesc("intro")).thenReturn(Optional.of(preset));
        stubPresetLookup();

        assertThat(service.read(CHALLENGE_ID, "reader").profileName()).isEqualTo("intro");
        assertThat(challenge.getEvaluationProfileId()).isNull();
        assertThatThrownBy(() -> service.select(CHALLENGE_ID, "reader",
                new EvaluationRubricRequest("preset", "intro", BigDecimal.ONE, null)))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        verify(profiles, never()).save(any(EvaluationProfileEntity.class));
        assertThat(challenge.getEvaluationProfileId()).isNull();
    }

    @Test
    void aCallerOutsideTheCohortGetsNotFoundAndTheCreatorLosesItsAccess() {
        challenge = challenge(presetId, null, "JAVA", COHORT);
        own(challenge);

        assertThatThrownBy(() -> service.read(CHALLENGE_ID, "intruder"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.read(CHALLENGE_ID, CREATOR_ID))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("preset", "intro", BigDecimal.ONE, null)))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void readRejectsAProfileOutsideTheChallengeScope() {
        challenge = challenge(presetId, null, "JAVA");
        own(challenge);
        EvaluationProfileEntity foreign = customProfile(presetId, 1, "other-challenge", presetId);
        when(profiles.findById(presetId)).thenReturn(Optional.of(foreign));

        assertInvalid(() -> service.read(CHALLENGE_ID, CREATOR_ID));
    }

    @Test
    void readRejectsAProfileThatDoesNotMatchTheChallengeLanguage() {
        challenge = challenge(presetId, null, "PYTHON");
        own(challenge);
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));

        assertInvalid(() -> service.read(CHALLENGE_ID, CREATOR_ID));
    }

    @Test
    void readAcceptsAChallengeLanguageStoredWithOtherCaseAndBlanks() {
        challenge = challenge(presetId, null, " java ");
        own(challenge);
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));

        assertThat(service.read(CHALLENGE_ID, CREATOR_ID).language()).isEqualTo(ProgrammingLanguage.JAVA);
    }

    // --- select: preset ------------------------------------------------------

    @Test
    void selectPresetPinsThePublishedPreset() {
        stubPresetLookup();

        EvaluationRubricResponse response = service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("preset", "intro", BigDecimal.ONE, null));

        assertThat(response.mode()).isEqualTo("preset");
        assertThat(challenge.getEvaluationProfileId()).isEqualTo(presetId);
    }

    @Test
    void selectRejectsAPresetThatCarriesWeights() {
        stubPresetLookup();

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("preset", "intro", BigDecimal.ONE, weights(40, 20, 20, 20))));
    }

    @Test
    void selectRejectsAnUnknownMode() {
        stubPresetLookup();

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("weird", "intro", BigDecimal.ONE, null)));
    }

    @Test
    void selectRejectsAMissingPresetReference() {
        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("preset", null, BigDecimal.ONE, null)));
    }

    @Test
    void selectRejectsAFractionalPresetVersion() {
        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("preset", "intro", new BigDecimal("1.5"), null)));
    }

    @Test
    void selectRejectsAPresetVersionBelowOne() {
        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("preset", "intro", BigDecimal.ZERO, null)));
    }

    @Test
    void selectRejectsAnUnavailablePreset() {
        when(profiles.findByNameAndVersionAndOwnerChallengeIdIsNull("intro", 1)).thenReturn(Optional.empty());

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("preset", "intro", BigDecimal.ONE, null)));
    }

    @Test
    void selectRejectsAnInactivePreset() {
        EvaluationProfileEntity inactive = presetProfile(presetId, "intro", 1, false);
        when(profiles.findByNameAndVersionAndOwnerChallengeIdIsNull("intro", 1))
                .thenReturn(Optional.of(inactive));

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("preset", "intro", BigDecimal.ONE, null)));
    }

    // --- select: custom ------------------------------------------------------

    @Test
    void selectRejectsNullCustomWeights() {
        stubPresetLookup();

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, null)));
    }

    @Test
    void selectRejectsIncompleteCustomWeights() {
        stubPresetLookup();
        Map<String, BigDecimal> partial = new LinkedHashMap<>();
        partial.put("correctness", BigDecimal.valueOf(100));

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, partial)));
    }

    @Test
    void theWeightsErrorNamesTheMissingAndTheUnknownKeys() {
        stubPresetLookup();
        Map<String, BigDecimal> custom = weights(40, 20, 20, 20);
        custom.remove("style");
        custom.put("quality", BigDecimal.valueOf(20));

        assertThatThrownBy(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, custom)))
                .isInstanceOf(InvalidEvaluationRubricException.class)
                .hasMessageContaining("missing style").hasMessageContaining("unknown quality");
    }

    @Test
    void theWeightsErrorNamesTheOffendingDimensionAndTheTotal() {
        stubPresetLookup();
        Map<String, BigDecimal> fractional = weights(40, 20, 20, 20);
        fractional.put("style", new BigDecimal("10.5"));

        assertThatThrownBy(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, fractional)))
                .hasMessageContaining("style");
        assertThatThrownBy(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(10, 10, 10, 10))))
                .hasMessageContaining("they total 40");
    }

    @Test
    void selectRejectsAFractionalCustomWeight() {
        stubPresetLookup();
        Map<String, BigDecimal> custom = weights(40, 20, 20, 20);
        custom.put("style", new BigDecimal("10.5"));

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, custom)));
    }

    @Test
    void selectRejectsANegativeCustomWeight() {
        stubPresetLookup();

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(-1, 41, 30, 30))));
    }

    @Test
    void selectRejectsACustomWeightAboveOneHundred() {
        stubPresetLookup();

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(101, 0, 0, 0))));
    }

    @Test
    void selectRejectsCustomWeightsThatDoNotTotalOneHundred() {
        stubPresetLookup();

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(10, 10, 10, 10))));
    }

    @Test
    void selectCreatesTheFirstCustomVersion() {
        stubPresetLookup();
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));
        when(profiles.findFirstByOwnerChallengeIdOrderByVersionDesc(CHALLENGE_ID)).thenReturn(Optional.empty());
        when(profiles.save(any(EvaluationProfileEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(weights.save(any(ProfileDimensionWeightEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        EvaluationRubricResponse response = service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(50, 20, 20, 10)));

        ArgumentCaptor<EvaluationProfileEntity> captor = ArgumentCaptor.forClass(EvaluationProfileEntity.class);
        verify(profiles).save(captor.capture());
        assertThat(captor.getValue().getVersion()).isEqualTo(1);
        assertThat(captor.getValue().getOwnerChallengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(captor.getValue().getBaseProfileId()).isEqualTo(presetId);
        verify(weights, times(4)).save(any(ProfileDimensionWeightEntity.class));
        assertThat(response.mode()).isEqualTo("custom");
    }

    @Test
    void selectIncrementsTheVersionOfTheLatestCustomProfile() {
        stubPresetLookup();
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));
        EvaluationProfileEntity previous = customProfile(UUID.randomUUID(), 3, CHALLENGE_ID, presetId);
        when(profiles.findFirstByOwnerChallengeIdOrderByVersionDesc(CHALLENGE_ID))
                .thenReturn(Optional.of(previous));
        when(profiles.save(any(EvaluationProfileEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(weights.save(any(ProfileDimensionWeightEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(50, 20, 20, 10)));

        ArgumentCaptor<EvaluationProfileEntity> captor = ArgumentCaptor.forClass(EvaluationProfileEntity.class);
        verify(profiles).save(captor.capture());
        assertThat(captor.getValue().getVersion()).isEqualTo(4);
    }

    @Test
    void selectReusesAnEquivalentCustomVersion() {
        challenge = challenge(presetId, null, "JAVA");
        own(challenge);
        stubPresetLookup();
        EvaluationProfileEntity current = customProfile(presetId, 1, CHALLENGE_ID, presetId);
        when(profiles.findById(presetId)).thenReturn(Optional.of(current));

        EvaluationRubricResponse response = service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(40, 20, 20, 20)));

        verify(profiles, never()).save(any(EvaluationProfileEntity.class));
        assertThat(response.evaluationProfileId()).isEqualTo(presetId);
    }

    @Test
    void selectRejectsCustomWeightsWithNoApplicableDimension() {
        stubPresetLookup();
        EvaluationRubricService noAnalyzer = new EvaluationRubricService(profiles, weights, challenges, attempts,
                corrections, mapper, new StaticAnalyzerRegistry(List.of()), engine, javaRegistry(),
                supportFor(new StaticAnalyzerRegistry(List.of())), access);
        when(engine.isAsynchronous()).thenReturn(true);

        assertInvalid(() -> noAnalyzer.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(0, 100, 0, 0))));
    }

    // --- pinning -------------------------------------------------------------

    @Test
    void pinNewAttemptPinsTheChallengeProfile() {
        challenge = challenge(presetId, null, "JAVA");
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).build();

        service.pinNewAttempt(attempt, challenge);

        assertThat(attempt.getEvaluationProfileId()).isEqualTo(presetId);
    }

    @Test
    void pinNewAttemptRejectsAnInactiveProfile() {
        EvaluationProfileEntity inactive = presetProfile(presetId, "intro", 1, false);
        challenge = challenge(presetId, null, "JAVA");
        when(profiles.findById(presetId)).thenReturn(Optional.of(inactive));
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT_ID).build();

        assertInvalid(() -> service.pinNewAttempt(attempt, challenge));
    }

    @Test
    void pinnedProfileReadOnlyReturnsThePinnedProfileAndWritesNothing() {
        challenge = challenge(presetId, null, "JAVA");
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));
        when(weights.findAllByEvaluationProfileId(presetId)).thenReturn(List.of());
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID).evaluationProfileId(presetId).practicalChallenge(challenge).build();

        Optional<EvaluationProfile> result = service.pinnedProfileReadOnly(attempt);

        assertThat(result).containsSame(engineProfile);
        assertThat(attempt.getEvaluationProfileId()).isEqualTo(presetId);
        verify(attempts, never()).save(any());
        verify(profiles, never()).save(any());
        verifyNoInteractions(corrections);
    }

    @Test
    void pinnedProfileReadOnlyWithoutPinIsEmptyAndDoesNotPin() {
        challenge = challenge(presetId, null, "JAVA");
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID).evaluationProfileId(null).practicalChallenge(challenge).build();

        assertThat(service.pinnedProfileReadOnly(attempt)).isEmpty();

        assertThat(attempt.getEvaluationProfileId()).isNull();
        verify(attempts, never()).save(any());
        verifyNoInteractions(corrections, profiles);
    }

    @Test
    void pinBeforeSubmissionReturnsThePinnedEngineProfile() {
        challenge = challenge(presetId, null, "JAVA");
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));
        when(weights.findAllByEvaluationProfileId(presetId)).thenReturn(List.of());
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID).evaluationProfileId(presetId).practicalChallenge(challenge).build();

        EvaluationProfile result = service.pinBeforeSubmission(attempt);

        assertThat(result).isSameAs(engineProfile);
    }

    @Test
    void pinBeforeSubmissionFallsBackToTheLatestCorrection() {
        challenge = challenge(presetId, null, "JAVA");
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));
        EngineCorrectionEntity correction = EngineCorrectionEntity.builder().evaluationProfile(preset).build();
        when(corrections.findFirstByAttemptIdOrderByCreationDatetimeDesc(ATTEMPT_ID))
                .thenReturn(Optional.of(correction));
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID).evaluationProfileId(null).practicalChallenge(challenge).build();

        service.pinBeforeSubmission(attempt);

        assertThat(attempt.getEvaluationProfileId()).isEqualTo(presetId);
    }

    @Test
    void pinBeforeSubmissionFallsBackToTheChallengeProfile() {
        challenge = challenge(presetId, null, "JAVA");
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));
        when(corrections.findFirstByAttemptIdOrderByCreationDatetimeDesc(ATTEMPT_ID))
                .thenReturn(Optional.empty());
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID).evaluationProfileId(null).practicalChallenge(challenge).build();

        service.pinBeforeSubmission(attempt);

        assertThat(attempt.getEvaluationProfileId()).isEqualTo(presetId);
    }

    @Test
    void forEvaluationRejectsAnUnknownAttempt() {
        when(attempts.findByIdWithChallengeForUpdate("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.forEvaluation("missing", ProgrammingLanguage.JAVA))
                .isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void forEvaluationReturnsThePinnedProfile() {
        challenge = challenge(presetId, null, "JAVA");
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));
        AttemptEntity attempt = AttemptEntity.builder()
                .id(ATTEMPT_ID).evaluationProfileId(presetId).practicalChallenge(challenge).build();
        when(attempts.findByIdWithChallengeForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(attempt));

        assertThat(service.forEvaluation(ATTEMPT_ID, ProgrammingLanguage.JAVA)).isSameAs(engineProfile);
    }

    // --- helpers -------------------------------------------------------------

    // --- style checks --------------------------------------------------------

    @Test
    void aCustomSelectionWithoutStyleChecksEvaluatesAllOfThem() {
        stubNewCustom();

        EvaluationRubricResponse response = service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(40, 20, 20, 20)));

        assertThat(savedProfile().getStyleChecks()).isEqualTo("NAMING,LONG_METHOD,DUPLICATE_LITERAL");
        assertThat(response.styleChecks()).containsExactly("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");
    }

    @Test
    void aCustomSelectionStoresOnlyTheChosenStyleChecksInCatalogOrder() {
        stubNewCustom();
        stubRubricWithChecks(Set.of(StyleCheck.NAMING, StyleCheck.DUPLICATE_LITERAL));

        EvaluationRubricResponse response = service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(40, 20, 20, 20),
                        List.of("DUPLICATE_LITERAL", "NAMING", "NAMING")));

        assertThat(savedProfile().getStyleChecks()).isEqualTo("NAMING,DUPLICATE_LITERAL");
        assertThat(response.styleChecks()).containsExactly("NAMING", "DUPLICATE_LITERAL");
    }

    @Test
    void anUnknownStyleCheckIdIsRejectedWithTheAllowedOnes() {
        stubPresetLookup();

        assertThatThrownBy(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(40, 20, 20, 20),
                        List.of("NAMING", "LINE_LENGTH"))))
                .isInstanceOf(InvalidEvaluationRubricException.class)
                .hasMessageContaining("'LINE_LENGTH'")
                .hasMessageContaining("NAMING, LONG_METHOD, DUPLICATE_LITERAL, UNUSED_CODE")
                .hasMessageContaining("LARGE_CLASS");
        verify(profiles, never()).save(any(EvaluationProfileEntity.class));
    }

    @Test
    void nameNotDescriptiveIsNotSelectable() {
        stubPresetLookup();

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(40, 20, 20, 20),
                        List.of("NAME_NOT_DESCRIPTIVE"))));
    }

    @Test
    void aNullStyleCheckIdIsRejected() {
        stubPresetLookup();

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(40, 20, 20, 20),
                        Arrays.asList("NAMING", null))));
    }

    @Test
    void noStyleChecksWithAStyleWeightIsRejectedWithAClearDetail() {
        stubPresetLookup();

        assertThatThrownBy(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(40, 20, 20, 20), List.of())))
                .isInstanceOf(InvalidEvaluationRubricException.class)
                .hasMessageContaining("style_checks is empty")
                .hasMessageContaining("style weight is 20");
    }

    @Test
    void noStyleChecksWithAZeroStyleWeightIsValid() {
        stubNewCustom();
        stubRubricWithChecks(Set.of());

        EvaluationRubricResponse response = service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(40, 30, 30, 0), List.of()));

        assertThat(savedProfile().getStyleChecks()).isEmpty();
        assertThat(response.styleChecks()).isEmpty();
    }

    @Test
    void aPresetSelectionCannotCarryStyleChecks() {
        stubPresetLookup();

        assertInvalid(() -> service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("preset", "intro", BigDecimal.ONE, null, List.of("NAMING"))));
    }

    @Test
    void sameWeightsWithDifferentStyleChecksCreateANewVersion() {
        challenge = challenge(presetId, null, "JAVA");
        own(challenge);
        stubPresetLookup();
        EvaluationProfileEntity current = customProfile(presetId, 1, CHALLENGE_ID, presetId);
        when(profiles.findById(presetId)).thenReturn(Optional.of(current));
        when(profiles.findFirstByOwnerChallengeIdOrderByVersionDesc(CHALLENGE_ID)).thenReturn(Optional.of(current));
        when(profiles.save(any(EvaluationProfileEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(weights.save(any(ProfileDimensionWeightEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));

        service.select(CHALLENGE_ID, CREATOR_ID,
                new EvaluationRubricRequest("custom", "intro", BigDecimal.ONE, weights(40, 20, 20, 20),
                        List.of("NAMING")));

        assertThat(savedProfile().getVersion()).isEqualTo(2);
        assertThat(savedProfile().getStyleChecks()).isEqualTo("NAMING");
    }

    @Test
    void readReturnsAllThreeStyleChecksForARubricStoredBeforeTheyExisted() {
        challenge = challenge(presetId, null, "JAVA");
        own(challenge);
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));

        assertThat(service.read(CHALLENGE_ID, CREATOR_ID).styleChecks())
                .containsExactly("NAMING", "LONG_METHOD", "DUPLICATE_LITERAL");
    }

    @Test
    void readReturnsTheStyleChecksOfTheStoredRubric() {
        challenge = challenge(presetId, null, "JAVA");
        own(challenge);
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));
        stubRubricWithChecks(Set.of(StyleCheck.LONG_METHOD));

        assertThat(service.read(CHALLENGE_ID, CREATOR_ID).styleChecks()).containsExactly("LONG_METHOD");
    }

    private static ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry javaRegistry() {
        return new ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry(
                List.of(new ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule()));
    }

    private static CriteriaRubricSupport supportFor(StaticAnalyzerRegistry analyzers) {
        return ar.edu.utn.frc.tup.p4.support.CriteriaSupportFixture.support(analyzers, javaRegistry());
    }

    private void stubNewCustom() {
        stubPresetLookup();
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));
        when(profiles.findFirstByOwnerChallengeIdOrderByVersionDesc(CHALLENGE_ID)).thenReturn(Optional.empty());
        when(profiles.save(any(EvaluationProfileEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(weights.save(any(ProfileDimensionWeightEntity.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    private EvaluationProfileEntity savedProfile() {
        ArgumentCaptor<EvaluationProfileEntity> captor = ArgumentCaptor.forClass(EvaluationProfileEntity.class);
        verify(profiles).save(captor.capture());
        return captor.getValue();
    }

    private void stubRubricWithChecks(Set<StyleCheck> checks) {
        when(mapper.toProfile(any(), any())).thenReturn(EvaluationProfile.builder()
                .id("introductory").version(1).language(ProgrammingLanguage.JAVA).sandboxImageId("img")
                .correctnessThreshold(BigDecimal.valueOf(60))
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(40))
                .weight(DimensionType.PERFORMANCE, BigDecimal.valueOf(20))
                .weight(DimensionType.COMPLEXITY, BigDecimal.valueOf(20))
                .weight(DimensionType.STYLE, BigDecimal.valueOf(20))
                .styleChecks(checks).build());
    }

    private void own(PracticalChallengeEntity owned) {
        when(challenges.findByIdForReferenceUpdate(CHALLENGE_ID)).thenReturn(Optional.of(owned));
    }

    private void stubPresetLookup() {
        when(profiles.findByNameAndVersionAndOwnerChallengeIdIsNull("intro", 1)).thenReturn(Optional.of(preset));
    }

    private void assertInvalid(ThrowingCallable callable) {
        assertThatThrownBy(callable).isInstanceOf(InvalidEvaluationRubricException.class);
    }

    private static Map<String, BigDecimal> weights(int correctness, int performance, int complexity, int style) {
        Map<String, BigDecimal> map = new LinkedHashMap<>();
        map.put("correctness", BigDecimal.valueOf(correctness));
        map.put("performance", BigDecimal.valueOf(performance));
        map.put("complexity", BigDecimal.valueOf(complexity));
        map.put("style", BigDecimal.valueOf(style));
        return map;
    }

    private void teach(String userId, TeachingRole role) {
        when(memberships.teachingMembershipOf(COHORT, userId))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, userId, role)));
    }

    private static PracticalChallengeEntity challenge(UUID profileId, String profileName, String languageName) {
        return challenge(profileId, profileName, languageName, null);
    }

    private static PracticalChallengeEntity challenge(UUID profileId, String profileName, String languageName,
            String courseCohortId) {
        LanguageEntity language = LanguageEntity.builder().id("java").name(languageName).build();
        ProfileEntity profile = ProfileEntity.builder()
                .id("java-io-v1").name("java-input-output").language(language).version(1).active(true).build();
        ChallengeTypeEntity type = ChallengeTypeEntity.builder()
                .id("java-refactoring-v1").profile(profile).version(1).active(true).build();
        return PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .challengeType(type)
                .statement("statement")
                .versionCommitSha("0123456789abcdef0123456789abcdef01234567")
                .userCreatorId(CREATOR_ID)
                .courseCohortId(courseCohortId)
                .evaluationProfileId(profileId)
                .evaluationProfileName(profileName)
                .build();
    }

    private static EvaluationProfileEntity presetProfile(UUID id, String name, int version, boolean active) {
        return EvaluationProfileEntity.builder()
                .id(id).name(name).version(version).language(ProgrammingLanguage.JAVA)
                .sandboxImageId("img").active(active).correctnessThreshold(60.0).build();
    }

    private static EvaluationProfileEntity customProfile(UUID id, int version, String ownerChallengeId, UUID baseId) {
        return EvaluationProfileEntity.builder()
                .id(id).name("challenge-" + ownerChallengeId).version(version).language(ProgrammingLanguage.JAVA)
                .sandboxImageId("img").active(true).correctnessThreshold(60.0)
                .ownerChallengeId(ownerChallengeId).baseProfileId(baseId).build();
    }
}
