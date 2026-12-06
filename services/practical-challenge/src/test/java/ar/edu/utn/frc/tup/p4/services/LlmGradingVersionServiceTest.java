package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingPromptRenderer;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.LanguageEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.entities.ProfileEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;
import ar.edu.utn.frc.tup.p4.enums.GradingEvaluator;
import ar.edu.utn.frc.tup.p4.enums.ProvisioningStatus;
import ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeEditForbiddenException;
import ar.edu.utn.frc.tup.p4.exceptions.PracticalChallengeNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LlmGradingVersionJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=create-drop", "spring.jpa.show-sql=false"})
@Import({LlmGradingVersionService.class, LlmGradingPromptReviewService.class, LlmGradingPromptApprovalService.class,
        GradingPlanActivation.class, GradingPlanPromptApprovals.class, ChallengeAccessPolicy.class,
        RequestTeachingMemberships.class})
class LlmGradingVersionServiceTest {

    private static final String COHORT = "cohort-1";

    @MockitoBean
    private TeachingMembershipPort memberships;
    @Autowired
    private LlmGradingVersionService service;
    @Autowired
    private LlmGradingPromptReviewService reviews;
    @Autowired
    private PracticalChallengeJpaRepository challenges;
    @Autowired
    private AttemptJpaRepository attempts;
    @Autowired
    private LlmGradingVersionJpaRepository versions;
    @Autowired
    private GradingPlanPromptApprovals planApprovals;
    @Autowired
    private EntityManager em;
    private PracticalChallengeEntity challenge;

    @BeforeEach
    void prepare() {
        LanguageEntity language = LanguageEntity.builder().id(id()).name("JAVA").build();
        em.persist(language);
        ProfileEntity profile = ProfileEntity.builder().id(id()).name("technical").language(language).version(1).active(true).build();
        em.persist(profile);
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").profile(profile)
                .active(true).version(1).modificationDatetime(Instant.now()).build();
        em.persist(type);
        challenge = challenges.saveAndFlush(PracticalChallengeEntity.builder().id(id()).challengeType(type)
                .statement("Implement addition.").repositoryUrl("local://template").userCreatorId("teacher")
                .creationDatetime(Instant.now()).version(1).build());
    }

    @Test
    void storesPrivateContentAndReusesAnEquivalentSelectionWithoutAllocatingAnotherVersion() {
        var first = service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        var replay = service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        em.flush();
        em.clear();

        assertThat(replay).isEqualTo(first);
        assertThat(versions.count()).isEqualTo(1);
        assertThat(challenges.findById(challenge.getId()).orElseThrow().getLlmGradingVersionId()).isEqualTo(first.versionId());
        assertThat(service.find(first.versionId())).isEqualTo(first);
        assertThat(service.find(first.versionId()).rubric().instructionSections()).hasSize(3);
    }

    private PracticalChallengeEntity cohortChallenge() {
        return challenges.saveAndFlush(PracticalChallengeEntity.builder().id(id()).challengeType(challenge.getChallengeType())
                .statement("Cohort exercise.").repositoryUrl("local://cohort-template").userCreatorId("teacher")
                .courseCohortId(COHORT).creationDatetime(Instant.now()).version(1).build());
    }

    private void teach(String userId, TeachingRole role) {
        when(memberships.teachingMembershipOf(COHORT, userId))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, userId, role)));
    }

    @Test
    void refactoringSelectsTheRefactoringPromptTemplate() {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id("java-refactoring-v1")
                .profile(challenge.getChallengeType().getProfile()).active(true).version(1)
                .modificationDatetime(Instant.now()).build();
        em.persist(type);
        PracticalChallengeEntity refactoring = challenges.saveAndFlush(PracticalChallengeEntity.builder().id(id())
                .challengeType(type).statement("Refactor this.").repositoryUrl("local://refactoring-template")
                .userCreatorId("teacher").creationDatetime(Instant.now()).version(1).build());

        var selected = service.select(refactoring.getId(), "teacher", DefaultGradingRubric.create());
        var preview = service.prompt(refactoring.getId(), "teacher").orElseThrow();

        assertThat(selected.promptTemplateVersion()).isEqualTo(GradingPromptRenderer.REFACTORING_TEMPLATE);
        assertThat(preview.inputJson()).contains("refactoring_evidence", "{{refactoring.behavior_preserved}}");
    }

    @Test
    void decimalScaleDoesNotAllocateANewVersionButPrivateInstructionChangesDo() {
        var rubric = DefaultGradingRubric.create();
        var first = service.select(challenge.getId(), "teacher", rubric);
        var rescaled = rubric.criteria().stream().map(criterion -> new GradingRubric.Criterion(criterion.id(),
                criterion.label(), criterion.description(), criterion.weight().setScale(3))).toList();

        assertThat(service.select(challenge.getId(), "teacher", new GradingRubric(rescaled, rubric.instructionSections())))
                .isEqualTo(first);
        var edited = service.select(challenge.getId(), "teacher", new GradingRubric(rescaled,
                List.of(new GradingRubric.InstructionSection("feedback", "Feedback", "Changed private guidance."))));

        assertThat(edited.version()).isEqualTo(2);
        assertThat(service.find(first.versionId()).rubric().instructionSections()).isEqualTo(rubric.instructionSections());
    }

    @Test
    void laterAttemptsCaptureTeacherEditsWhileEarlierProvisioningAttemptsKeepTheirSnapshot() {
        var first = service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        approveCurrent();
        service.selectEvaluator(challenge.getId(), "teacher",
                ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        var early = service.persistNewAttempt(newAttempt());
        var custom = new GradingRubric(List.of(new GradingRubric.Criterion("design", "Design", "Maintainable code.",
                new BigDecimal("100"))), List.of(new GradingRubric.InstructionSection("private_rules", "Rules", "Private guidance.")));
        var second = service.select(challenge.getId(), "teacher", custom);
        approveCurrent();
        var later = service.persistNewAttempt(newAttempt());
        early.completeProvisioning("local://student", "submitted-head", Instant.now());
        em.flush();
        em.clear();

        assertThat(second.version()).isEqualTo(2);
        assertThat(second.versionId()).isNotEqualTo(first.versionId());
        assertThat(service.forAttempt(early.getId())).contains(first);
        assertThat(service.forAttempt(later.getId())).contains(second);
        assertThat(service.find(first.versionId()).rubric()).isEqualTo(DefaultGradingRubric.create());
    }

    @Test
    void neverBackfillsAnUnconfiguredAttemptWhenTheTeacherLaterAddsARubric() {
        var earlier = service.persistNewAttempt(newAttempt());
        service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        approveCurrent();
        service.selectEvaluator(challenge.getId(), "teacher",
                ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        var later = service.persistNewAttempt(newAttempt());
        em.clear();

        assertThat(service.forAttempt(earlier.getId())).isEmpty();
        assertThat(service.forAttempt(later.getId())).isPresent();
        assertThat(attempts.findById(earlier.getId()).orElseThrow().getEvaluationProfileId()).isNull();
    }

    @Test
    void anActivePlanMakesTheAttemptLlmOwnedAndPinsTheOriginalVersionAtCreation() {
        service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        approveCurrent();
        service.selectEvaluator(challenge.getId(), "teacher",
                ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        UUID planVersion = activePlan();

        var attempt = service.persistNewAttempt(newPlanAttempt());
        em.flush();
        em.clear();

        assertThat(service.evaluatorForAttempt(attempt.getId()))
                .isEqualTo(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        assertThat(em.createNativeQuery("select plan_version_id from grading_plan_attempt_pins where attempt_id=?",
                        UUID.class).setParameter(1, attempt.getId()).getSingleResult()).isEqualTo(planVersion);
    }

    @Test
    void anActiveDeterministicPlanOwnsTheAttemptWithoutAnyLegacyRubric() {
        UUID planVersion = activePlan();

        var attempt = service.persistNewAttempt(newPlanAttempt());
        em.flush();
        em.clear();

        var reloaded = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(reloaded.getGradingMode()).isEqualTo("AUTOMATIC");
        assertThat(reloaded.getLlmGradingVersionId()).as("a plan determines its own criteria").isNull();
        assertThat(reloaded.getFrozenStatement()).isEqualTo("Implement addition.");
        assertThat(reloaded.getFrozenLanguage()).isEqualTo("JAVA");
        assertThat(service.evaluatorForAttempt(attempt.getId())).isEqualTo(GradingEvaluator.LLM);
        assertThat(service.forAttempt(attempt.getId())).isEmpty();
        assertThat(challenges.findById(challenge.getId()).orElseThrow().getLlmGradingVersionId()).isNull();
        assertThat(em.createNativeQuery("select plan_version_id from grading_plan_attempt_pins where attempt_id=?",
                UUID.class).setParameter(1, attempt.getId()).getSingleResult()).isEqualTo(planVersion);
    }

    @Test
    void anActivePlanOwnsTheAttemptOfAChallengeWithoutStatement() {
        UUID planVersion = activePlan();
        challenge.updateStatement("");
        challenges.saveAndFlush(challenge);

        var attempt = service.persistNewAttempt(newPlanAttempt());
        em.flush();
        em.clear();

        var reloaded = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(reloaded.getFrozenStatement())
                .as("a challenge without a statement still freezes an empty requirements text").isEmpty();
        assertThat(reloaded.getFrozenLanguage()).isEqualTo("JAVA");
        assertThat(em.createNativeQuery("select plan_version_id from grading_plan_attempt_pins where attempt_id=?",
                UUID.class).setParameter(1, attempt.getId()).getSingleResult()).isEqualTo(planVersion);
    }

    @Test
    void anActiveMixedPlanOwnsTheAttemptWithoutAnyLegacyRubric() {
        UUID planVersion = activeMixedPlan();

        var attempt = service.persistNewAttempt(newPlanAttempt());
        em.flush();
        em.clear();

        var reloaded = attempts.findById(attempt.getId()).orElseThrow();
        assertThat(reloaded.getLlmGradingVersionId()).isNull();
        assertThat(reloaded.getFrozenStatement()).isEqualTo("Implement addition.");
        assertThat(service.evaluatorForAttempt(attempt.getId())).isEqualTo(GradingEvaluator.LLM);
        assertThat(service.forAttempt(attempt.getId())).isEmpty();
        assertThat(challenges.findById(challenge.getId()).orElseThrow().getLlmGradingVersionId()).isNull();
        assertThat(((Number) em.createNativeQuery(
                "select count(*) from grading_plan_llm_projections where plan_version_id=?")
                .setParameter(1, planVersion).getSingleResult()).longValue()).isEqualTo(1L);
    }

    @Test
    void anActiveMixedPlanWhoseApprovalWentStaleFailsClosedAndPinsNothing() {
        activeMixedPlan();
        var pinned = service.persistNewAttempt(newPlanAttempt());
        em.flush();
        long attemptsBefore = attempts.count();

        em.createNativeQuery("update llm_grading_prompt_approvals set preview_sha256=?")
                .setParameter(1, "0".repeat(64)).executeUpdate();
        em.clear();

        assertThatThrownBy(() -> service.persistNewAttempt(newPlanAttempt()))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException.class);
        assertThat(attempts.count()).as("no attempt row is left behind").isEqualTo(attemptsBefore);
        assertThat(((Number) em.createNativeQuery("select count(*) from grading_plan_attempt_pins")
                .getSingleResult()).longValue()).isEqualTo(1L);
        assertThat(attempts.findById(pinned.getId())).as("an attempt already opened is unaffected").isPresent();
    }

    @Test
    void aPlanWhoseTemplateIsNoLongerSupportedIsPendingInsteadOfFailingTheRead() {
        UUID version = activeMixedPlan();
        em.createNativeQuery("update llm_grading_versions set prompt_template_version=?")
                .setParameter(1, "retired-template-v0").executeUpdate();
        em.clear();

        assertThat(reviews.isApproved(challenge.getId(), projectionOf(version))).isFalse();
    }

    @Test
    void pendingItemsAreOnlyReadForAVersionOfTheSameChallenge() {
        UUID version = activeMixedPlan();
        var foreign = challenges.saveAndFlush(PracticalChallengeEntity.builder().id(id()).challengeType(challenge.getChallengeType())
                .userCreatorId("teacher").statement("Other challenge.").repositoryUrl("local://other-template")
                .creationDatetime(Instant.now()).version(1).build());

        assertThat(planApprovals.pendingItemIds(challenge.getId(), version)).isEmpty();
        assertThatThrownBy(() -> planApprovals.pendingItemIds(foreign.getId(), version))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPlanConflictException.class);
    }

    private UUID projectionOf(UUID planVersion) {
        return (UUID) em.createNativeQuery(
                "select llm_grading_version_id from grading_plan_llm_projections where plan_version_id=?", UUID.class)
                .setParameter(1, planVersion).getSingleResult();
    }

    @Test
    void activatingANewVersionLeavesAnInFlightAttemptPinnedToItsOriginalVersion() {
        UUID original = activePlan();
        var inFlight = service.persistNewAttempt(newPlanAttempt());
        em.flush();

        UUID replacement = UUID.randomUUID();
        em.persist(new ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity(replacement, challenge.getId(), 2,
                em.find(ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity.class, original).getDocumentContent(),
                "b".repeat(64), "teacher", "grading-plan-adapters-v1"));
        em.flush();
        em.find(ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity.class, challenge.getId()).activate(replacement);
        em.flush();
        var created = service.persistNewAttempt(newPlanAttempt());
        em.flush();
        em.clear();

        assertThat(pinnedVersion(inFlight.getId())).as("an attempt already opened keeps its plan").isEqualTo(original);
        assertThat(pinnedVersion(created.getId())).as("only later attempts use the new plan").isEqualTo(replacement);
    }

    private UUID pinnedVersion(String attemptId) {
        return (UUID) em.createNativeQuery("select plan_version_id from grading_plan_attempt_pins where attempt_id=?",
                UUID.class).setParameter(1, attemptId).getSingleResult();
    }

    @Test
    void aPlanOwnedAttemptWithoutAnExplicitAutomaticMotorGradingModeIsRejectedBeforeThePin() {
        activePlan();
        var attempt = newAttempt();

        assertThatThrownBy(() -> service.persistNewAttempt(attempt))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPlanModeUnsupportedException.class)
                .hasMessageContaining("automatic Motor grading mode");
        assertThat(((Number) em.createNativeQuery("select count(*) from grading_plan_attempt_pins where attempt_id=?")
                .setParameter(1, attempt.getId()).getSingleResult()).longValue()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"MANUAL", "MIXED"})
    void aPlanOwnedAttemptRejectsAMotorGradingModeThatCannotHonourTheOriginalGrade(String gradingMode) {
        activePlan();
        var attempt = newAttempt(gradingMode);

        assertThatThrownBy(() -> service.persistNewAttempt(attempt))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPlanModeUnsupportedException.class)
                .hasMessageContaining("automatic Motor grading mode");
        assertThat(((Number) em.createNativeQuery("select count(*) from grading_plan_attempt_pins where attempt_id=?")
                .setParameter(1, attempt.getId()).getSingleResult()).longValue()).isZero();
    }

    @Test
    void aChallengeWithoutAnActivePlanKeepsThePreviousBehaviourAndPinsNothing() {
        service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        approveCurrent();
        service.selectEvaluator(challenge.getId(), "teacher",
                ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        persistedPlanVersion();

        var attempt = service.persistNewAttempt(newAttempt());
        em.flush();

        assertThat(((Number) em.createNativeQuery("select count(*) from grading_plan_attempt_pins where attempt_id=?")
                .setParameter(1, attempt.getId()).getSingleResult()).longValue()).isZero();
    }

    @Test
    void aProfessorOfTheCohortSelectsAndApprovesTheRubricWhoeverCreatedTheChallenge() {
        var cohort = cohortChallenge();
        teach("co-teacher", TeachingRole.PROFESSOR);

        service.select(cohort.getId(), "co-teacher", DefaultGradingRubric.create());
        var preview = service.prompt(cohort.getId(), "co-teacher").orElseThrow();
        assertThat(preview.approvalStatus()).isEqualTo("PENDING");
        service.approvePrompt(cohort.getId(), "co-teacher",
                new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(preview.rubricVersionId(),
                        preview.previewSha256()));

        assertThat(service.prompt(cohort.getId(), "co-teacher").orElseThrow().approvalStatus()).isEqualTo("APPROVED");
    }

    @Test
    void aReadOnlyTeacherOfTheCohortReadsThePromptButIsForbiddenToEditIt() {
        var cohort = cohortChallenge();
        teach("co-teacher", TeachingRole.PROFESSOR);
        teach("reader", TeachingRole.PROFESSOR_READ_ONLY);
        var selected = service.select(cohort.getId(), "co-teacher", DefaultGradingRubric.create());
        var preview = service.prompt(cohort.getId(), "reader").orElseThrow();
        assertThat(preview.rubricVersionId()).isEqualTo(selected.versionId());

        assertThatThrownBy(() -> service.select(cohort.getId(), "reader", DefaultGradingRubric.create()))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        assertThatThrownBy(() -> service.selectEvaluator(cohort.getId(), "reader", GradingEvaluator.INTERNAL))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        assertThatThrownBy(() -> service.approvePrompt(cohort.getId(), "reader",
                new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(preview.rubricVersionId(),
                        preview.previewSha256())))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        assertThatThrownBy(() -> reviews.approve(cohort.getId(), "reader",
                new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(preview.rubricVersionId(),
                        preview.previewSha256())))
                .isInstanceOf(PracticalChallengeEditForbiddenException.class);
        assertThat(service.prompt(cohort.getId(), "reader").orElseThrow().approvalStatus()).isEqualTo("PENDING");
    }

    @Test
    void aCohortChallengeIsHiddenFromNonTeachersAndTheCreatorLosesItsPrivileges() {
        var cohort = cohortChallenge();
        teach("co-teacher", TeachingRole.PROFESSOR);
        service.select(cohort.getId(), "co-teacher", DefaultGradingRubric.create());

        for (String caller : List.of("stranger", "teacher")) {
            assertThatThrownBy(() -> service.prompt(cohort.getId(), caller))
                    .isInstanceOf(PracticalChallengeNotFoundException.class);
            assertThatThrownBy(() -> service.select(cohort.getId(), caller, DefaultGradingRubric.create()))
                    .isInstanceOf(PracticalChallengeNotFoundException.class);
            assertThatThrownBy(() -> service.selectEvaluator(cohort.getId(), caller, GradingEvaluator.INTERNAL))
                    .isInstanceOf(PracticalChallengeNotFoundException.class);
        }
    }

    @Test
    void withoutACohortOnlyTheCreatorCanEditTheRubric() {
        assertThatThrownBy(() -> service.select(challenge.getId(), "other", DefaultGradingRubric.create()))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.select(challenge.getId(), null, DefaultGradingRubric.create()))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThat(versions.count()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"java-code-completion-v1", "java-bug-hunting-v1", "java-sokoban-code-gates-v1"})
    void rejectsChallengesOutsideRepositoryProgrammingScope(String typeId) {
        ChallengeTypeEntity type = ChallengeTypeEntity.builder().id(typeId).profile(challenge.getChallengeType().getProfile())
                .active(true).version(1).modificationDatetime(Instant.now()).build();
        em.persist(type);
        var excluded = challenges.saveAndFlush(PracticalChallengeEntity.builder().id(id()).challengeType(type)
                .statement("Other modality.").repositoryUrl("local://other").userCreatorId("teacher")
                .creationDatetime(Instant.now()).version(1).build());

        assertThatThrownBy(() -> service.select(excluded.getId(), "teacher", DefaultGradingRubric.create()))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException.class);
    }

    @Test
    void cannotRepinAPersistedAttemptOrSubstituteAnotherChallengeVersion() {
        var first = service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        approveCurrent();
        service.selectEvaluator(challenge.getId(), "teacher",
                ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        var attempt = service.persistNewAttempt(newAttempt());

        assertThatIllegalStateException().isThrownBy(() -> attempt.pinLlmGradingVersion(first.versionId()));
        assertThatIllegalStateException().isThrownBy(() -> service.persistNewAttempt(attempt));
        var foreign = ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity.builder()
                .id(UUID.randomUUID()).practicalChallengeId("another").build();
        assertThatIllegalArgumentException().isThrownBy(() -> challenge.selectLlmGradingVersion(foreign));
    }

    @Test
    void configuringARubricDoesNotActivateLlmAndSelectingItRequiresContent() {
        service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        var conservative = service.persistNewAttempt(newAttempt());

        assertThat(service.currentEvaluator(challenge.getId()))
                .isEqualTo(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL);
        assertThat(service.evaluatorForAttempt(conservative.getId()))
                .isEqualTo(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL);
        assertThat(service.forAttempt(conservative.getId())).isEmpty();
    }

    @Test
    void llmSelectionWithoutRubricIsRejectedAndNeverAllocatesAnAttempt() {
        assertThatThrownBy(() -> service.selectEvaluator(challenge.getId(),
                "teacher", ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.InvalidEvaluationRubricException.class);
        assertThat(service.currentEvaluator(challenge.getId()))
                .isEqualTo(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL);
        assertThatThrownBy(() -> service.selectEvaluator(challenge.getId(), "other",
                ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
    }

    @Test
    void anAttemptPinsTheEvaluatorItSawAndLaterChangesDoNotReselectIt() {
        service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        approveCurrent();
        service.selectEvaluator(challenge.getId(), "teacher", ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        var llmAttempt = service.persistNewAttempt(newAttempt());
        service.selectEvaluator(challenge.getId(), "teacher", ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL);
        var laterInternal = service.persistNewAttempt(newAttempt());
        em.flush();
        em.clear();

        assertThat(service.evaluatorForAttempt(llmAttempt.getId()))
                .isEqualTo(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        assertThat(service.forAttempt(llmAttempt.getId())).isPresent();
        assertThat(service.evaluatorForAttempt(laterInternal.getId()))
                .isEqualTo(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL);
        assertThat(service.forAttempt(laterInternal.getId())).isEmpty();
        assertThatIllegalStateException().isThrownBy(() -> llmAttempt.pinGradingEvaluator(
                ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL));
    }

    @Test
    void savedRubricRequiresApprovalBeforeLlmActivationAndDoesNotAutoApproveOnRead() {
        var selected = service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        var preview = service.prompt(challenge.getId(), "teacher").orElseThrow();
        assertThat(preview.approvalStatus()).isEqualTo("PENDING");
        assertThat(preview.rubricVersionId()).isEqualTo(selected.versionId());
        assertThat(preview.inputJson()).contains("{{attempt.file_content}}", "{{sandbox.tests_total}}");
        assertThat(preview.outputSchemaJson()).contains("\"criteria\"", "\"summary\"");
        assertThatThrownBy(() -> service.selectEvaluator(challenge.getId(), "teacher",
                ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException.class);
        assertThat(attempts.count()).isZero();
        var approved = approveCurrent();
        em.flush();
        em.clear();
        assertThat(service.prompt(challenge.getId(), "teacher")).contains(approved);
        assertThat(approveCurrent()).isEqualTo(approved);
        assertThat(service.select(challenge.getId(), "teacher", DefaultGradingRubric.create())).isEqualTo(selected);
        assertThat(service.prompt(challenge.getId(), "teacher")).contains(approved);
        assertThat(approved.approvedBy()).isEqualTo("teacher");
        assertThat(approved.approvedAt()).isNotNull();
        assertThat(service.currentEvaluator(challenge.getId()))
                .isEqualTo(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL);
    }

    @Test
    void editsBlockNewStartsUntilNewApprovalButNeverChangeEarlierAttempts() {
        service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        var oldPreview = approveCurrent();
        service.selectEvaluator(challenge.getId(), "teacher", ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        var oldAttempt = service.persistNewAttempt(newAttempt());
        var changed = new GradingRubric(DefaultGradingRubric.create().criteria(), List.of());
        var edited = service.select(challenge.getId(), "teacher", changed);
        assertThat(service.prompt(challenge.getId(), "teacher").orElseThrow().approvalStatus()).isEqualTo("PENDING");
        assertThatThrownBy(() -> service.persistNewAttempt(newAttempt()))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException.class);
        assertThatThrownBy(() -> service.approvePrompt(challenge.getId(), "teacher",
                new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(oldPreview.rubricVersionId(), oldPreview.previewSha256())))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException.class);
        assertThat(attempts.count()).isEqualTo(1);
        assertThat(service.forAttempt(oldAttempt.getId()).orElseThrow().versionId()).isEqualTo(oldPreview.rubricVersionId());
        var fresh = approveCurrent();
        assertThat(fresh.previewSha256()).isNotEqualTo(oldPreview.previewSha256());
        assertThat(service.forAttempt(service.persistNewAttempt(newAttempt()).getId()).orElseThrow().versionId())
                .isEqualTo(edited.versionId());
    }

    @Test
    void rejectsWrongPreviewHashAndOtherCreatorsWithoutWritingAnApproval() {
        service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        var preview = service.prompt(challenge.getId(), "teacher").orElseThrow();
        var request = new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(preview.rubricVersionId(), "0".repeat(64));
        assertThatThrownBy(() -> service.approvePrompt(challenge.getId(), "teacher", request))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException.class);
        assertThatThrownBy(() -> service.prompt(challenge.getId(), "other"))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> service.approvePrompt(challenge.getId(), "other", request))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThat(service.prompt(challenge.getId(), "teacher").orElseThrow().approvalStatus()).isEqualTo("PENDING");
    }

    @Test
    void callerChangesAreAutoFlushedBeforeLockRefreshAcrossEveryAuthoringAndStartEntryPoint() {
        var current = em.find(PracticalChallengeEntity.class, challenge.getId());
        current.updateStatement("Changed before saving the rubric.");
        service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        assertThat(current.getStatement()).isEqualTo("Changed before saving the rubric.");
        current.updateStatement("Changed before approving.");
        approveCurrent();
        assertThat(current.getStatement()).isEqualTo("Changed before approving.");
        current.updateStatement("Changed before selecting LLM.");
        service.selectEvaluator(challenge.getId(), "teacher", ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.LLM);
        assertThat(current.getStatement()).isEqualTo("Changed before selecting LLM.");
        current.updateStatement("Changed before starting.");
        var attempt = service.persistNewAttempt(newAttempt());
        em.flush();
        em.clear();
        assertThat(challenges.findById(challenge.getId()).orElseThrow().getStatement()).isEqualTo("Changed before starting.");
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getFrozenStatement()).isEqualTo("Changed before starting.");
    }

    @Test
    void exactCandidateCanBeReviewedAndGuardedWithoutLegacySelectionOrActivation() {
        UUID candidate = storeCandidate(challenge.getId(), DefaultGradingRubric.create());
        assertThatThrownBy(() -> reviews.requireApproved(challenge.getId(), candidate))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException.class);
        var preview = reviews.preview(challenge.getId(), "teacher", candidate);
        var request = new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(candidate, preview.previewSha256());
        var approved = reviews.approve(challenge.getId(), "teacher", request);
        em.flush();
        em.clear();

        assertThat(reviews.approve(challenge.getId(), "teacher", request)).isEqualTo(approved);
        assertThat(reviews.requireApproved(challenge.getId(), candidate).versionId()).isEqualTo(candidate);
        assertThat(challenges.findById(challenge.getId()).orElseThrow().getLlmGradingVersionId()).isNull();
        assertThat(service.currentEvaluator(challenge.getId())).isEqualTo(ar.edu.utn.frc.tup.p4.enums.GradingEvaluator.INTERNAL);
        assertThat(service.prompt(challenge.getId(), "teacher")).isEmpty();
        assertThat(attempts.count()).isZero();
    }

    @Test
    void exactReviewKeepsItsIdentityAndApprovalWhenLegacySelectionChanges() {
        UUID candidate = storeCandidate(challenge.getId(), DefaultGradingRubric.create());
        var preview = reviews.preview(challenge.getId(), "teacher", candidate);
        var request = new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(candidate, preview.previewSha256());
        var approved = reviews.approve(challenge.getId(), "teacher", request);
        var changed = service.select(challenge.getId(), "teacher", new GradingRubric(DefaultGradingRubric.create().criteria(), List.of()));

        assertThat(reviews.preview(challenge.getId(), "teacher", candidate)).isEqualTo(approved);
        assertThat(reviews.requireApproved(challenge.getId(), candidate).versionId()).isEqualTo(candidate);
        assertThat(reviews.preview(challenge.getId(), "teacher", changed.versionId()).approvalStatus()).isEqualTo("PENDING");
        assertThatThrownBy(() -> service.approvePrompt(challenge.getId(), "teacher", request))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException.class);
        assertThat(reviews.approve(challenge.getId(), "teacher", request)).isEqualTo(approved);
        assertThat(challenges.findById(challenge.getId()).orElseThrow().getLlmGradingVersionId()).isEqualTo(changed.versionId());
    }

    @Test
    void exactReviewRejectsOtherCreatorsForeignAndMissingVersionsAndWrongHashes() {
        UUID candidate = storeCandidate(challenge.getId(), DefaultGradingRubric.create());
        var preview = reviews.preview(challenge.getId(), "teacher", candidate);
        var request = new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(candidate, preview.previewSha256());
        assertThatThrownBy(() -> reviews.preview(challenge.getId(), "other", candidate))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        assertThatThrownBy(() -> reviews.approve(challenge.getId(), "other", request))
                .isInstanceOf(PracticalChallengeNotFoundException.class);
        var foreign = challenges.saveAndFlush(PracticalChallengeEntity.builder().id(id()).challengeType(challenge.getChallengeType())
                .userCreatorId("teacher").statement("Other challenge.").repositoryUrl("local://other-template")
                .creationDatetime(Instant.now()).version(1).build());
        UUID foreignVersion = storeCandidate(foreign.getId(), DefaultGradingRubric.create());
        for (UUID unavailable : List.of(foreignVersion, UUID.randomUUID())) {
            assertThatThrownBy(() -> reviews.preview(challenge.getId(), "teacher", unavailable))
                    .isInstanceOf(PracticalChallengeNotFoundException.class);
            assertThatThrownBy(() -> reviews.approve(challenge.getId(), "teacher",
                    new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(unavailable, preview.previewSha256())))
                    .isInstanceOf(PracticalChallengeNotFoundException.class);
            assertThatThrownBy(() -> reviews.requireApproved(challenge.getId(), unavailable))
                    .isInstanceOf(PracticalChallengeNotFoundException.class);
        }
        assertThatThrownBy(() -> reviews.approve(challenge.getId(), "teacher",
                new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(candidate, "0".repeat(64))))
                .isInstanceOf(ar.edu.utn.frc.tup.p4.exceptions.GradingPromptApprovalException.class);
        assertThat(reviews.preview(challenge.getId(), "teacher", candidate).approvalStatus()).isEqualTo("PENDING");
    }

    @Test
    void explicitNullRolesKeepTheChallengeSelection() {
        prepareLlmChallenge();
        var attempt = service.persistNewAttempt(newAttempt(), null);

        assertThat(service.evaluatorForAttempt(attempt.getId())).isEqualTo(GradingEvaluator.LLM);
        assertThat(service.forAttempt(attempt.getId())).isPresent();
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getGradingEvaluator())
                .isEqualTo(GradingEvaluator.LLM);
    }

    @Test
    void roleListsWithoutCorrectorForceInternalEvenWhenTheChallengeSelectsLlm() {
        prepareLlmChallenge();
        for (List<String> roles : List.<List<String>>of(List.of(), List.of("TUTOR"), List.of("UNKNOWN"))) {
            var attempt = service.persistNewAttempt(newAttempt(), roles);

            assertThat(service.evaluatorForAttempt(attempt.getId()))
                    .as("roles %s", roles).isEqualTo(GradingEvaluator.INTERNAL);
            assertThat(service.forAttempt(attempt.getId())).isEmpty();
        }
        assertThat(service.currentEvaluator(challenge.getId())).isEqualTo(GradingEvaluator.LLM);
    }

    @Test
    void correctorEnablesLlmEvenWhenTheChallengeSelectionIsInternal() {
        var selected = service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        approveCurrent();

        var attempt = service.persistNewAttempt(newAttempt(), List.of("CORRECTOR"));

        assertThat(service.evaluatorForAttempt(attempt.getId())).isEqualTo(GradingEvaluator.LLM);
        assertThat(service.forAttempt(attempt.getId()).orElseThrow().versionId()).isEqualTo(selected.versionId());
    }

    @Test
    void correctorIsCaseInsensitiveAndUnknownRolesAreIgnored() {
        prepareLlmChallenge();

        var attempt = service.persistNewAttempt(newAttempt(), List.of("corrector", "UNKNOWN"));

        assertThat(service.evaluatorForAttempt(attempt.getId())).isEqualTo(GradingEvaluator.LLM);
        assertThat(service.forAttempt(attempt.getId())).isPresent();
    }

    @Test
    void correctorWithoutRubricPinsInternalWithoutFailing() {
        var attempt = service.persistNewAttempt(newAttempt(), List.of("CORRECTOR"));

        assertThat(attempt.getGradingEvaluator()).isEqualTo(GradingEvaluator.INTERNAL);
        assertThat(service.evaluatorForAttempt(attempt.getId())).isEqualTo(GradingEvaluator.INTERNAL);
        assertThat(service.forAttempt(attempt.getId())).isEmpty();
    }

    @Test
    void correctorWithoutAnApprovedPromptPinsInternalWithoutFailing() {
        service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());

        var attempt = service.persistNewAttempt(newAttempt(), List.of("CORRECTOR"));

        assertThat(service.evaluatorForAttempt(attempt.getId())).isEqualTo(GradingEvaluator.INTERNAL);
        assertThat(service.forAttempt(attempt.getId())).isEmpty();
    }

    @Test
    void rolesWithoutCorrectorOverrideAnActivePlanToInternal() {
        activePlan();
        var attempt = service.persistNewAttempt(newPlanAttempt(), List.of("TUTOR"));
        em.flush();
        em.clear();

        assertThat(service.evaluatorForAttempt(attempt.getId())).isEqualTo(GradingEvaluator.INTERNAL);
        assertThat(((Number) em.createNativeQuery(
                "select count(*) from grading_plan_attempt_pins where attempt_id=?")
                .setParameter(1, attempt.getId()).getSingleResult()).longValue()).isZero();
    }

    @Test
    void correctorKeepsTheActivePlanOwnership() {
        UUID planVersion = activePlan();
        var attempt = service.persistNewAttempt(newPlanAttempt(), List.of("CORRECTOR"));
        em.flush();
        em.clear();

        assertThat(service.evaluatorForAttempt(attempt.getId())).isEqualTo(GradingEvaluator.LLM);
        assertThat(pinnedVersion(attempt.getId())).isEqualTo(planVersion);
    }

    @Test
    void explicitNullRolesKeepTheActivePlan() {
        UUID planVersion = activePlan();
        var attempt = service.persistNewAttempt(newPlanAttempt(), null);
        em.flush();
        em.clear();

        assertThat(service.evaluatorForAttempt(attempt.getId())).isEqualTo(GradingEvaluator.LLM);
        assertThat(pinnedVersion(attempt.getId())).isEqualTo(planVersion);
    }

    @Test
    void rolesCannotChangeTheEvaluatorOfAnAlreadyInsertedAttempt() {
        prepareLlmChallenge();
        var attempt = service.persistNewAttempt(newAttempt(), List.of("TUTOR"));
        em.flush();
        em.clear();

        assertThatThrownBy(() -> service.persistNewAttempt(attempt, List.of("CORRECTOR")))
                .isInstanceOf(IllegalStateException.class);
        assertThat(service.evaluatorForAttempt(attempt.getId())).isEqualTo(GradingEvaluator.INTERNAL);
    }

    @Test
    void inlineAttemptsIgnoreCorrectorAndRemainInternal() {
        var attempt = service.persistNewInlineAttempt(newInlineAttempt(), List.of("CORRECTOR"));
        em.flush();
        em.clear();

        assertThat(service.evaluatorForAttempt(attempt.getId())).isEqualTo(GradingEvaluator.INTERNAL);
    }

    private void prepareLlmChallenge() {
        service.select(challenge.getId(), "teacher", DefaultGradingRubric.create());
        approveCurrent();
        service.selectEvaluator(challenge.getId(), "teacher", GradingEvaluator.LLM);
    }

    private UUID storeCandidate(String challengeId, GradingRubric rubric) {
        return versions.saveAndFlush(ar.edu.utn.frc.tup.p4.entities.LlmGradingVersionEntity.builder().id(UUID.randomUUID())
                .practicalChallengeId(challengeId).version(1).promptTemplateVersion(DefaultGradingRubric.PROMPT_TEMPLATE_VERSION)
                .rubricContent(tools.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(rubric))
                .createdAt(Instant.now()).build()).getId();
    }

    private ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptResponse approveCurrent() {
        var preview = service.prompt(challenge.getId(), "teacher").orElseThrow();
        return service.approvePrompt(challenge.getId(), "teacher",
                new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(preview.rubricVersionId(), preview.previewSha256()));
    }

    /**
     * Writes the activation datum directly: the product still has no activation endpoint, so this
     * fixture proves the attempt wiring, not a productive activation path.
     * @return active plan version
     */
    private UUID activePlan() {
        return activate(persistedPlanVersion());
    }

    /**
     * Activates an already stored plan version.
     * @param version plan version to activate
     * @return the activated plan version
     */
    private UUID activate(UUID version) {
        var selection = em.find(ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity.class, challenge.getId());
        em.createNativeQuery("update grading_plan_selections set active_version_id=? where challenge_id=?")
                .setParameter(1, version).setParameter(2, challenge.getId()).executeUpdate();
        em.refresh(selection);
        em.flush();
        return version;
    }

    /**
     * Activates a mixed plan and stores the projection authoring would have created for its
     * language model criterion. No legacy rubric selection is written, exactly as saving a
     * {@code GradingPlanDocument} only allocates plan versions and projections.
     * @return active mixed plan version
     */
    private UUID activeMixedPlan() {
        UUID version = persistedPlanVersion();
        var plan = em.find(ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity.class, version);
        UUID projection = storeCandidate(challenge.getId(), DefaultGradingRubric.create());
        em.persist(new ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmProjectionEntity(plan, "quality",
                projection));
        em.flush();
        approveProjection(projection);
        return activate(version);
    }

    private void approveProjection(UUID projection) {
        var preview = reviews.preview(challenge.getId(), "teacher", projection);
        reviews.approve(challenge.getId(), "teacher",
                new ar.edu.utn.frc.tup.p4.dtos.LlmGradingPromptApprovalRequest(projection, preview.previewSha256()));
    }

    private UUID persistedPlanVersion() {
        UUID versionId = UUID.randomUUID();
        String document = "{\"schema_version\":1,\"language\":\"JAVA\",\"passing_threshold\":70,"
                + "\"items\":[{\"item_id\":\"tests\",\"source\":\"DETERMINISTIC\",\"ref_type\":\"DIMENSION\","
                + "\"ref_id\":\"CORRECTNESS\",\"weight\":100,\"priority\":100,\"configuration\":{\"params\":{}}}],"
                + "\"instruction_sections\":[]}";
        em.persist(new ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity(versionId, challenge.getId(), 1, document,
                "a".repeat(64), "teacher", "grading-plan-adapters-v1"));
        em.persist(new ar.edu.utn.frc.tup.p4.entities.GradingPlanSelectionEntity(challenge.getId(), versionId));
        em.flush();
        return versionId;
    }

    private AttemptEntity newAttempt() {
        return newAttempt(null);
    }

    /** A plan-owned attempt always carries the Motor mode that honours the plan minimum fact. */
    private AttemptEntity newPlanAttempt() {
        return newAttempt("AUTOMATIC");
    }

    private AttemptEntity newAttempt(String gradingMode) {
        return AttemptEntity.builder().id(id()).practicalChallenge(challenge).creationDatetime(Instant.now())
                .provisioningStatus(ProvisioningStatus.PROVISIONING).gradingMode(gradingMode).build();
    }

    private AttemptEntity newInlineAttempt() {
        return AttemptEntity.builder().id(id()).practicalChallenge(challenge).creationDatetime(Instant.now())
                .answerSource(AttemptAnswerSource.INLINE).inlineGradingVersionId(UUID.randomUUID())
                .provisioningStatus(ProvisioningStatus.READY).build();
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
