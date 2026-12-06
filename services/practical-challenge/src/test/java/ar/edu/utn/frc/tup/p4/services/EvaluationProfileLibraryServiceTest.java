package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationProfileLibraryRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricRequest;
import ar.edu.utn.frc.tup.p4.dtos.EvaluationRubricResponse;
import ar.edu.utn.frc.tup.p4.engine.EngineService;
import ar.edu.utn.frc.tup.p4.engine.dimension.DimensionType;
import ar.edu.utn.frc.tup.p4.engine.profile.EvaluationProfile;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.StaticAnalyzerRegistry;
import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaToolchainModule;
import ar.edu.utn.frc.tup.p4.engine.toolchain.ToolchainRegistry;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.EvaluationProfileEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileDimensionWeightEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import ar.edu.utn.frc.tup.p4.exceptions.EvaluationProfileInUseException;
import ar.edu.utn.frc.tup.p4.exceptions.EvaluationProfileNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.EvaluationProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileDimensionWeightJpaRepository;
import ar.edu.utn.frc.tup.p4.support.CriteriaSupportFixture;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Reusable, professor-owned evaluation profiles: saving, listing, retiring and selecting them. */
class EvaluationProfileLibraryServiceTest {

    private static final String CHALLENGE_ID = "challenge-1";
    private static final String OWNER = "professor-1";
    private static final String OTHER = "professor-2";

    private EvaluationProfileJpaRepository profiles;
    private ProfileDimensionWeightJpaRepository weights;
    private PracticalChallengeJpaRepository challenges;
    private EvaluationRubricService service;
    private EvaluationProfileEntity preset;
    private UUID presetId;
    private PracticalChallengeEntity challenge;

    @BeforeEach
    void setUp() {
        profiles = mock(EvaluationProfileJpaRepository.class);
        weights = mock(ProfileDimensionWeightJpaRepository.class);
        challenges = mock(PracticalChallengeJpaRepository.class);
        EvaluationProfileMapper mapper = mock(EvaluationProfileMapper.class);
        EngineService engine = mock(EngineService.class);
        when(engine.isAsynchronous()).thenReturn(false);
        ToolchainRegistry registry = new ToolchainRegistry(List.of(new JavaToolchainModule()));
        service = new EvaluationRubricService(profiles, weights, challenges, mock(AttemptJpaRepository.class),
                mock(EngineCorrectionJpaRepository.class), mapper, new StaticAnalyzerRegistry(), engine, registry,
                CriteriaSupportFixture.support(new StaticAnalyzerRegistry(), registry),
                new ChallengeAccessPolicy(new RequestTeachingMemberships(mock(TeachingMembershipPort.class))));
        when(mapper.toProfile(any(), any())).thenReturn(EvaluationProfile.builder()
                .id("introductory").version(1).language(ProgrammingLanguage.JAVA).sandboxImageId("img")
                .correctnessThreshold(BigDecimal.valueOf(60))
                .weight(DimensionType.CORRECTNESS, BigDecimal.valueOf(40))
                .weight(DimensionType.PERFORMANCE, BigDecimal.valueOf(20))
                .weight(DimensionType.COMPLEXITY, BigDecimal.valueOf(20))
                .weight(DimensionType.STYLE, BigDecimal.valueOf(20)).build());
        presetId = UUID.randomUUID();
        preset = profile(presetId, "intro", ProgrammingLanguage.JAVA, true, null);
        challenge = challenge(OWNER);
        when(challenges.findByIdForReferenceUpdate(CHALLENGE_ID)).thenReturn(Optional.of(challenge));
        when(profiles.findByNameAndVersionAndOwnerChallengeIdIsNull("intro", 1)).thenReturn(Optional.of(preset));
        when(profiles.findById(presetId)).thenReturn(Optional.of(preset));
        when(profiles.save(any(EvaluationProfileEntity.class))).thenAnswer(call -> call.getArgument(0));
        when(weights.save(any(ProfileDimensionWeightEntity.class))).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void savesALibraryProfileOwnedByTheProfessorAndNoChallenge() {
        EvaluationRubricResponse response = service.createLibraryProfile(OWNER, request("  My profile ", 40, 20, 20, 20));

        ArgumentCaptor<EvaluationProfileEntity> saved = ArgumentCaptor.forClass(EvaluationProfileEntity.class);
        verify(profiles).save(saved.capture());
        EvaluationProfileEntity row = saved.getValue();
        assertThat(row.getOwnerProfessorId()).isEqualTo(OWNER);
        assertThat(row.getOwnerChallengeId()).isNull();
        assertThat(row.getLibraryName()).isEqualTo("My profile");
        assertThat(row.getName()).startsWith("library-");
        assertThat(row.getVersion()).isEqualTo(1);
        assertThat(row.getBaseProfileId()).isEqualTo(presetId);
        assertThat(row.getLanguage()).isEqualTo(ProgrammingLanguage.JAVA);
        assertThat(row.isActive()).isTrue();
        assertThat(response.mode()).isEqualTo("custom");
        assertThat(response.libraryName()).isEqualTo("My profile");
        verify(weights, org.mockito.Mockito.times(4)).save(any(ProfileDimensionWeightEntity.class));
    }

    @Test
    void twoProfessorsMayUseTheSameName() {
        when(profiles.existsByOwnerProfessorIdAndLibraryNameIgnoreCaseAndActiveTrue(OTHER, "Same")).thenReturn(false);
        service.createLibraryProfile(OTHER, request("Same", 40, 20, 20, 20));
        verify(profiles).existsByOwnerProfessorIdAndLibraryNameIgnoreCaseAndActiveTrue(OTHER, "Same");
        verify(profiles).save(any(EvaluationProfileEntity.class));
    }

    @Test
    void rejectsADuplicateActiveNameOfTheSameProfessor() {
        when(profiles.existsByOwnerProfessorIdAndLibraryNameIgnoreCaseAndActiveTrue(OWNER, "Taken")).thenReturn(true);

        assertInvalid(() -> service.createLibraryProfile(OWNER, request("Taken", 40, 20, 20, 20)));
        verify(profiles, never()).save(any(EvaluationProfileEntity.class));
    }

    @Test
    void aConcurrentDuplicateNameIsAnsweredLikeTheDuplicateCheck() {
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataIntegrityViolationException("duplicate",
                new RuntimeException("duplicate key value violates unique constraint \"uq_rubric_library_name\"")))
                .when(profiles).flush();

        Throwable error = catchThrowable(() -> service.createLibraryProfile(OWNER, request("Race", 40, 20, 20, 20)));

        assertThat(error).isInstanceOf(InvalidEvaluationRubricException.class)
                .hasMessage("You already have an active library profile named 'Race'");
    }

    @Test
    void anyOtherIntegrityViolationIsNotMasqueradedAsADuplicateName() {
        org.mockito.Mockito.doThrow(new org.springframework.dao.DataIntegrityViolationException("other",
                new RuntimeException("violates foreign key constraint")))
                .when(profiles).flush();

        assertThatThrownBy(() -> service.createLibraryProfile(OWNER, request("Race", 40, 20, 20, 20)))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    @Test
    void rejectsMissingBlankAndTooLongNamesAndMissingRequest() {
        assertInvalid(() -> service.createLibraryProfile(OWNER, null));
        assertInvalid(() -> service.createLibraryProfile(OWNER, request(null, 40, 20, 20, 20)));
        assertInvalid(() -> service.createLibraryProfile(OWNER, request("   ", 40, 20, 20, 20)));
        assertInvalid(() -> service.createLibraryProfile(OWNER, request("x".repeat(101), 40, 20, 20, 20)));
    }

    @Test
    void reusesTheCustomValidationOfWeightsAndPresets() {
        assertInvalid(() -> service.createLibraryProfile(OWNER, request("Bad", 40, 20, 20, 10)));
        assertInvalid(() -> service.createLibraryProfile(OWNER, new EvaluationProfileLibraryRequest("Bad", "missing",
                BigDecimal.ONE, weights(40, 20, 20, 20), null)));
        assertInvalid(() -> service.createLibraryProfile(OWNER, new EvaluationProfileLibraryRequest("Bad", null,
                null, weights(40, 20, 20, 20), null)));
        verify(profiles, never()).save(any(EvaluationProfileEntity.class));
    }

    @Test
    void rejectsALanguageTheDeploymentDoesNotServe() {
        EvaluationProfileEntity typescript = profile(UUID.randomUUID(), "ts", ProgrammingLanguage.TYPESCRIPT, true, null);
        when(profiles.findByNameAndVersionAndOwnerChallengeIdIsNull("ts", 1)).thenReturn(Optional.of(typescript));

        assertInvalid(() -> service.createLibraryProfile(OWNER, new EvaluationProfileLibraryRequest("Ts", "ts",
                BigDecimal.ONE, weights(100, 0, 0, 0), null)));
    }

    @Test
    void listsOnlyTheActiveProfilesOfTheCallerWhoseLanguageIsServed() {
        EvaluationProfileEntity java = library(UUID.randomUUID(), OWNER, ProgrammingLanguage.JAVA, true);
        EvaluationProfileEntity typescript = library(UUID.randomUUID(), OWNER, ProgrammingLanguage.TYPESCRIPT, true);
        when(profiles.findAllByOwnerProfessorIdAndActiveTrueOrderByLibraryNameAsc(OWNER))
                .thenReturn(List.of(java, typescript));

        List<EvaluationRubricResponse> mine = service.libraryOf(OWNER);

        assertThat(mine).extracting(EvaluationRubricResponse::evaluationProfileId).containsExactly(java.getId());
        assertThat(service.libraryOf(OTHER)).isEmpty();
    }

    @Test
    void selectsAnOwnLibraryProfileByReferenceWithoutCreatingARow() {
        EvaluationProfileEntity mine = library(UUID.randomUUID(), OWNER, ProgrammingLanguage.JAVA, true);
        owned(mine, OWNER);

        EvaluationRubricResponse response = service.select(CHALLENGE_ID, OWNER, libraryRequest(mine.getId()));

        assertThat(challenge.getEvaluationProfileId()).isEqualTo(mine.getId());
        assertThat(response.evaluationProfileId()).isEqualTo(mine.getId());
        assertThat(response.libraryName()).isEqualTo("Shared by me");
        verify(profiles, never()).save(any(EvaluationProfileEntity.class));
    }

    @Test
    void anotherProfessorsOrUnknownProfileIsRejectedWithTheSameAnswer() {
        UUID foreign = UUID.randomUUID();
        UUID unknown = UUID.randomUUID();

        Throwable first = catchThrowable(() -> service.select(CHALLENGE_ID, OWNER, libraryRequest(foreign)));
        Throwable second = catchThrowable(() -> service.select(CHALLENGE_ID, OWNER, libraryRequest(unknown)));

        assertThat(first).isInstanceOf(InvalidEvaluationRubricException.class);
        assertThat(first.getMessage()).isEqualTo(second.getMessage());
        assertThat(challenge.getEvaluationProfileId()).isNull();
    }

    @Test
    void rejectsAnInactiveOrOtherLanguageLibraryProfile() {
        EvaluationProfileEntity inactive = library(UUID.randomUUID(), OWNER, ProgrammingLanguage.JAVA, false);
        EvaluationProfileEntity typescript = library(UUID.randomUUID(), OWNER, ProgrammingLanguage.TYPESCRIPT, true);
        owned(inactive, OWNER);
        owned(typescript, OWNER);

        assertInvalid(() -> service.select(CHALLENGE_ID, OWNER, libraryRequest(inactive.getId())));
        assertInvalid(() -> service.select(CHALLENGE_ID, OWNER, libraryRequest(typescript.getId())));
        assertThat(challenge.getEvaluationProfileId()).isNull();
    }

    @Test
    void libraryModeNeedsAnIdAndNothingElse() {
        UUID id = UUID.randomUUID();
        assertInvalid(() -> service.select(CHALLENGE_ID, OWNER,
                new EvaluationRubricRequest("library", null, null, null, null, null)));
        assertInvalid(() -> service.select(CHALLENGE_ID, OWNER,
                new EvaluationRubricRequest("library", "intro", BigDecimal.ONE, null, null, id)));
        assertInvalid(() -> service.select(CHALLENGE_ID, OWNER,
                new EvaluationRubricRequest("library", null, null, weights(40, 20, 20, 20), null, id)));
        assertInvalid(() -> service.select(CHALLENGE_ID, OWNER,
                new EvaluationRubricRequest("library", null, null, null, List.of("NAMING"), id)));
        assertInvalid(() -> service.select(CHALLENGE_ID, OWNER,
                new EvaluationRubricRequest("preset", "intro", BigDecimal.ONE, null, null, id)));
    }

    @Test
    void aLibraryProfileOnlyServesTheChallengesOfItsOwner() {
        EvaluationProfileEntity foreign = library(UUID.randomUUID(), OTHER, ProgrammingLanguage.JAVA, true);
        EvaluationProfileEntity mine = library(UUID.randomUUID(), OWNER, ProgrammingLanguage.JAVA, true);

        challenge.selectEvaluationProfile(foreign);
        when(profiles.findById(foreign.getId())).thenReturn(Optional.of(foreign));
        assertInvalid(() -> service.pinNewAttempt(mock(AttemptEntity.class), challenge));

        AttemptEntity attempt = mock(AttemptEntity.class);
        challenge.selectEvaluationProfile(mine);
        when(profiles.findById(mine.getId())).thenReturn(Optional.of(mine));
        service.pinNewAttempt(attempt, challenge);
        verify(attempt).pinEvaluationProfile(mine.getId());
    }

    @Test
    void aRetiredLibraryProfileStillResolvesForAnAttemptThatPinnedIt() {
        EvaluationProfileEntity retired = library(UUID.randomUUID(), OWNER, ProgrammingLanguage.JAVA, false);
        AttemptEntity attempt = mock(AttemptEntity.class);
        when(attempt.getEvaluationProfileId()).thenReturn(retired.getId());
        when(attempt.getPracticalChallenge()).thenReturn(challenge);
        when(profiles.findById(retired.getId())).thenReturn(Optional.of(retired));

        assertThat(service.pinBeforeSubmission(attempt)).isNotNull();
    }

    @Test
    void retiresAnOwnProfileThatNoChallengeSelects() {
        EvaluationProfileEntity mine = library(UUID.randomUUID(), OWNER, ProgrammingLanguage.JAVA, true);
        owned(mine, OWNER);

        service.deleteLibraryProfile(OWNER, mine.getId());

        verify(profiles).deactivateLibraryProfile(mine.getId());
    }

    @Test
    void retiringIsNotFoundForAnotherProfessorAnUnknownOrAlreadyRetiredProfile() {
        EvaluationProfileEntity retired = library(UUID.randomUUID(), OWNER, ProgrammingLanguage.JAVA, false);
        owned(retired, OWNER);

        assertThatThrownBy(() -> service.deleteLibraryProfile(OTHER, retired.getId()))
                .isInstanceOf(EvaluationProfileNotFoundException.class);
        assertThatThrownBy(() -> service.deleteLibraryProfile(OWNER, retired.getId()))
                .isInstanceOf(EvaluationProfileNotFoundException.class);
        verify(profiles, never()).deactivateLibraryProfile(any());
    }

    @Test
    void aProfileSelectedByAChallengeCannotBeRetired() {
        EvaluationProfileEntity mine = library(UUID.randomUUID(), OWNER, ProgrammingLanguage.JAVA, true);
        owned(mine, OWNER);
        when(challenges.existsByEvaluationProfileId(mine.getId())).thenReturn(true);

        assertThatThrownBy(() -> service.deleteLibraryProfile(OWNER, mine.getId()))
                .isInstanceOf(EvaluationProfileInUseException.class);
        verify(profiles, never()).deactivateLibraryProfile(any());
    }

    @Test
    void presetsAndChallengeProfilesAreNotLibraryProfilesInTheirResponse() {
        assertThat(service.catalog()).isEmpty();
        challenge.selectEvaluationProfile(preset);
        EvaluationRubricResponse response = service.read(CHALLENGE_ID, OWNER);
        assertThat(response.mode()).isEqualTo("preset");
        assertThat(response.libraryName()).isNull();
    }

    private void owned(EvaluationProfileEntity profile, String owner) {
        when(profiles.lockByIdAndOwnerProfessorId(profile.getId(), owner)).thenReturn(Optional.of(owner));
        when(profiles.findById(profile.getId())).thenReturn(Optional.of(profile));
    }

    private static Throwable catchThrowable(ThrowingCallable callable) {
        return org.assertj.core.api.Assertions.catchThrowable(callable);
    }

    private void assertInvalid(ThrowingCallable callable) {
        assertThatThrownBy(callable).isInstanceOf(InvalidEvaluationRubricException.class);
    }

    private static EvaluationRubricRequest libraryRequest(UUID id) {
        return new EvaluationRubricRequest("library", null, null, null, null, id);
    }

    private static EvaluationProfileLibraryRequest request(String name, int correctness, int performance,
            int complexity, int style) {
        return new EvaluationProfileLibraryRequest(name, "intro", BigDecimal.ONE,
                weights(correctness, performance, complexity, style), null);
    }

    private static Map<String, BigDecimal> weights(int correctness, int performance, int complexity, int style) {
        Map<String, BigDecimal> map = new LinkedHashMap<>();
        map.put("correctness", BigDecimal.valueOf(correctness));
        map.put("performance", BigDecimal.valueOf(performance));
        map.put("complexity", BigDecimal.valueOf(complexity));
        map.put("style", BigDecimal.valueOf(style));
        return map;
    }

    private EvaluationProfileEntity library(UUID id, String owner, ProgrammingLanguage language, boolean active) {
        return EvaluationProfileEntity.builder().id(id).name("library-" + id).version(1).language(language)
                .sandboxImageId("img").active(active).correctnessThreshold(60.0).ownerProfessorId(owner)
                .libraryName("Shared by me").baseProfileId(presetId).build();
    }

    private static EvaluationProfileEntity profile(UUID id, String name, ProgrammingLanguage language, boolean active,
            String ownerChallengeId) {
        return EvaluationProfileEntity.builder().id(id).name(name).version(1).language(language)
                .sandboxImageId("img").active(active).correctnessThreshold(60.0)
                .ownerChallengeId(ownerChallengeId).build();
    }

    private static PracticalChallengeEntity challenge(String creator) {
        LanguageEntity language = LanguageEntity.builder().id("java").name("JAVA").build();
        ProfileEntity profile = ProfileEntity.builder()
                .id("java-io-v1").name("java-input-output").language(language).version(1).active(true).build();
        ChallengeTypeEntity type = ChallengeTypeEntity.builder()
                .id("java-refactoring-v1").profile(profile).version(1).active(true).build();
        return PracticalChallengeEntity.builder().id(CHALLENGE_ID).challengeType(type).statement("statement")
                .versionCommitSha("0123456789abcdef0123456789abcdef01234567").userCreatorId(creator).build();
    }
}
