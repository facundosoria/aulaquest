package ar.edu.utn.frc.tup.p4.services;

import ar.edu.utn.frc.tup.p4.criteria.catalog.CriterionDescriptorMessages;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class GradingPlanPublicationFeedbackTest {

    @Test
    void aCriterionThatScoredZeroIsNeverReportedAsAccepted() {
        assertThat(GradingPlanPublicationService.deterministicFeedback(new BigDecimal("0.000000000000")))
                .isEqualTo("El criterio no se cumple (0 de 100).")
                .doesNotContain("Accepted");
    }

    @Test
    void aFullyMetCriterionSaysSo() {
        assertThat(GradingPlanPublicationService.deterministicFeedback(new BigDecimal("100.000000000000")))
                .isEqualTo("El criterio se cumple plenamente (100 de 100).");
    }

    @Test
    void aPartialScoreIsShownWithAtMostTwoDecimals() {
        assertThat(GradingPlanPublicationService.deterministicFeedback(new BigDecimal("66.666666666667")))
                .isEqualTo("El criterio se cumple parcialmente (66.67 de 100).");
        assertThat(GradingPlanPublicationService.deterministicFeedback(new BigDecimal("50.0")))
                .isEqualTo("El criterio se cumple parcialmente (50 de 100).");
    }

    @Test
    void theLabelFollowsTheScoreAsShownSoItNeverContradictsTheNumber() {
        assertThat(GradingPlanPublicationService.deterministicFeedback(new BigDecimal("99.996")))
                .isEqualTo("El criterio se cumple plenamente (100 de 100).");
        assertThat(GradingPlanPublicationService.deterministicFeedback(new BigDecimal("0.004")))
                .isEqualTo("El criterio no se cumple (0 de 100).");
        assertThat(GradingPlanPublicationService.deterministicFeedback(new BigDecimal("0.005")))
                .isEqualTo("El criterio se cumple parcialmente (0.01 de 100).");
        assertThat(GradingPlanPublicationService.deterministicFeedback(new BigDecimal("99.994")))
                .isEqualTo("El criterio se cumple parcialmente (99.99 de 100).");
    }

    @Test
    void aMissingScoreFallsBackToAPlainStatement() {
        assertThat(GradingPlanPublicationService.deterministicFeedback(null)).isEqualTo("Se midió el criterio.");
    }

    @Test
    @SuppressWarnings("unchecked")
    void publishEmitsMixedCriteriaWithSourceLabelDescriptionFeedbackGuidanceAndLocalizesV5SummaryWhileKeepingV4Untagged() {
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        var attempts = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository.class);
        var runs = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository.class);
        var corrections = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository.class);
        var dimensions = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository.class);
        var items = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository.class);
        var versions = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository.class);
        var components = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmResultJpaRepository.class);
        var publications = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.GradingPlanPublicationJpaRepository.class);
        var feedback = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository.class);
        var teachers = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository.class);
        var inferences = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository.class);
        var owners = org.mockito.Mockito.mock(GradingFeedbackOwnerService.class);
        org.springframework.beans.factory.ObjectProvider<ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanMotorContract> contract =
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(contract.getIfAvailable()).thenReturn((a, r, g) -> { });
        var publishedGrades = org.mockito.Mockito.mock(
                ar.edu.utn.frc.tup.p4.engine.motor.PublishedGradeStore.class);
        var eventPublisher = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher.class);
        var motorDelivery = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryStore.class);
        var motor = new ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher(
                eventPublisher, motorDelivery, publishedGrades);
        var em = org.mockito.Mockito.mock(jakarta.persistence.EntityManager.class);
        var service = new GradingPlanPublicationService(attempts, runs, corrections, dimensions,
                new EngineCorrectionMapper(), items, versions, components, publications, feedback,
                teachers, inferences, owners, contract, motor, noMetrics(), em, java.time.Clock.systemUTC());

        java.util.UUID runId = java.util.UUID.randomUUID();
        java.util.UUID planVersionId = java.util.UUID.randomUUID();
        java.util.UUID executionId = java.util.UUID.randomUUID();
        var attempt = ar.edu.utn.frc.tup.p4.entities.AttemptEntity.builder()
                .id("attempt-1").submittedSha("a".repeat(40)).gradingMode("AUTOMATIC").build();
        attempt.recordFeedbackLanguage("en");
        org.mockito.Mockito.when(runs.findAttemptIdentity(runId)).thenReturn(java.util.Optional.of("attempt-1"));
        org.mockito.Mockito.when(attempts.findByIdWithChallengeForUpdate("attempt-1"))
                .thenReturn(java.util.Optional.of(attempt));

        var doc = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument(1,
                ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA, new BigDecimal("60"),
                java.util.List.of(
                        new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Item("short_functions",
                                ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.DETERMINISTIC,
                                ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.ReferenceType.CATALOG_CRITERION,
                                "short_functions", new BigDecimal("40"), 1, null,
                                new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Configuration(
                                        "Funciones cortas y simples", "Cada función tiene que ser corta.", java.util.Map.of())),
                        new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Item("code_quality",
                                ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC,
                                ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.ReferenceType.LLM_CRITERION,
                                "code_quality", new BigDecimal("60"), 1, null,
                                new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Configuration(
                                        "Code quality", "Assess naming and readability.", java.util.Map.of()))),
                java.util.List.of());
        var versionEntity = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity.class);
        org.mockito.Mockito.when(versionEntity.getDocumentContent()).thenReturn(json.writeValueAsString(doc));
        org.mockito.Mockito.when(versions.findById(planVersionId)).thenReturn(java.util.Optional.of(versionEntity));

        var run = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity.class);
        org.mockito.Mockito.when(run.getId()).thenReturn(runId);
        org.mockito.Mockito.when(run.getAttemptId()).thenReturn("attempt-1");
        org.mockito.Mockito.when(run.getPlanVersionId()).thenReturn(planVersionId);
        org.mockito.Mockito.when(run.getSubmittedSha()).thenReturn("a".repeat(40));
        org.mockito.Mockito.when(run.getExecutionId()).thenReturn(executionId);
        org.mockito.Mockito.when(run.getState())
                .thenReturn(ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity.State.READY_TO_PUBLISH);
        org.mockito.Mockito.when(runs.findLocked(runId)).thenReturn(java.util.Optional.of(run));

        var detRow = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity.class);
        org.mockito.Mockito.when(detRow.getItemId()).thenReturn("short_functions");
        org.mockito.Mockito.when(detRow.getState())
                .thenReturn(ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED);
        org.mockito.Mockito.when(detRow.getScore()).thenReturn(new BigDecimal("80"));
        org.mockito.Mockito.when(detRow.getStudentEvidence()).thenReturn("1 de 5 funciones supera el límite.");
        org.mockito.Mockito.when(detRow.result()).thenReturn(
                new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult(
                        "short_functions",
                        ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED,
                        new BigDecimal("80")));

        java.util.UUID llmOpId = java.util.UUID.randomUUID();
        var llmRow = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity.class);
        org.mockito.Mockito.when(llmRow.getId()).thenReturn(llmOpId);
        org.mockito.Mockito.when(llmRow.getItemId()).thenReturn("code_quality");
        org.mockito.Mockito.when(llmRow.getState())
                .thenReturn(ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED);
        org.mockito.Mockito.when(llmRow.getScore()).thenReturn(new BigDecimal("90"));
        org.mockito.Mockito.when(llmRow.result()).thenReturn(
                new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult(
                        "code_quality",
                        ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED,
                        new BigDecimal("90")));

        org.mockito.Mockito.when(items.findAllByRunIdOrderByItemId(runId))
                .thenReturn(java.util.List.of(detRow, llmRow));
        org.mockito.Mockito.when(inferences.findAllByPlanRunIdOrderById(runId)).thenReturn(java.util.List.of());
        org.mockito.Mockito.when(publishedGrades.planPinned("attempt-1")).thenReturn(true);
        org.mockito.Mockito.when(publishedGrades.globalPlanRegistered(
                org.mockito.ArgumentMatchers.eq("attempt-1"), org.mockito.ArgumentMatchers.eq(runId),
                org.mockito.ArgumentMatchers.any())).thenReturn(true);

        // v5 component generated in English
        var v5ComponentContent = new ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent(
                "Good structure overall.",
                java.util.List.of(new ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent.CriterionFeedback(
                        "code_quality", "Clear method names.", "Use descriptive names across all classes.")),
                java.util.List.of(), "en");
        var acceptedComponent = new ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmResultEntity(
                llmOpId, 90, json.writeValueAsString(v5ComponentContent), 0, java.time.Instant.now());
        org.mockito.Mockito.when(components.findById(llmOpId)).thenReturn(java.util.Optional.of(acceptedComponent));

        assertThat(service.publish(runId)).contains(runId);

        var persistedCaptor = org.mockito.ArgumentCaptor.forClass(Object.class);
        org.mockito.Mockito.verify(em, org.mockito.Mockito.atLeastOnce()).persist(persistedCaptor.capture());
        var persistedFeedback = persistedCaptor.getAllValues().stream()
                .filter(ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity.class::isInstance)
                .map(ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity.class::cast)
                .findFirst().orElseThrow();
        var decodedFeedback = json.readValue(persistedFeedback.getPublishedContent(),
                ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent.class);
        assertThat(decodedFeedback.language()).isEqualTo("en");
        assertThat(decodedFeedback.summary()).startsWith("The automatic evaluation has finished.");

        var eventCaptor = org.mockito.ArgumentCaptor.forClass(
                ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload.class);
        org.mockito.Mockito.verify(eventPublisher).publishChallengeCorrected(eventCaptor.capture());
        var criteria = eventCaptor.getValue().criteria();
        assertThat(criteria).hasSize(2);
        assertThat(criteria.get(0).criterionId()).isEqualTo("short_functions");
        assertThat(criteria.get(0).source()).isEqualTo("DETERMINISTIC");
        // The attempt is English: automatic criteria reach Motor in English, not in the stored authoring locale.
        assertThat(criteria.get(0).label()).isEqualTo("Short and simple functions");
        assertThat(criteria.get(0).description()).isEqualTo(
                CriterionDescriptorMessages.description("short_functions", "en"));
        assertThat(criteria.get(0).description()).startsWith("Each function (method or constructor) must be short");
        assertThat(criteria.get(0).feedback()).contains("El criterio se cumple parcialmente (80 de 100).");
        assertThat(criteria.get(0).scoringGuidance()).isEqualTo(
                CriterionDescriptorMessages.scoringGuidance("short_functions", "en"));
        assertThat(criteria.get(0).scoringGuidance()).startsWith("Keep every function or constructor within");

        assertThat(criteria.get(1).criterionId()).isEqualTo("code_quality");
        assertThat(criteria.get(1).source()).isEqualTo("NON_DETERMINISTIC");
        assertThat(criteria.get(1).label()).isEqualTo("Code quality");
        assertThat(criteria.get(1).description()).isEqualTo("Assess naming and readability.");
        assertThat(criteria.get(1).feedback()).isEqualTo("Clear method names.");
        assertThat(criteria.get(1).scoringGuidance()).isEqualTo("Use descriptive names across all classes.");
    }

    @Test
    @SuppressWarnings("unchecked")
    void mixedV4AndV5PlanPreservesNullLanguageAndDoesNotMarkV4CriterionWithV5Language() {
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        var attempts = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository.class);
        var runs = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunJpaRepository.class);
        var corrections = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository.class);
        var dimensions = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.CorrectionDimensionJpaRepository.class);
        var items = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository.class);
        var versions = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.GradingPlanVersionJpaRepository.class);
        var components = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.GradingPlanLlmResultJpaRepository.class);
        var publications = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.GradingPlanPublicationJpaRepository.class);
        var feedback = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository.class);
        var teachers = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository.class);
        var inferences = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository.class);
        var owners = org.mockito.Mockito.mock(GradingFeedbackOwnerService.class);
        org.springframework.beans.factory.ObjectProvider<ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanMotorContract> contract =
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class);
        org.mockito.Mockito.when(contract.getIfAvailable()).thenReturn((a, r, g) -> { });
        var publishedGrades = org.mockito.Mockito.mock(
                ar.edu.utn.frc.tup.p4.engine.motor.PublishedGradeStore.class);
        var eventPublisher = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.events.kafka.EventPublisher.class);
        var motorDelivery = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.llm.motor.MotorDeliveryStore.class);
        var motor = new ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher(
                eventPublisher, motorDelivery, publishedGrades);
        var em = org.mockito.Mockito.mock(jakarta.persistence.EntityManager.class);
        var service = new GradingPlanPublicationService(attempts, runs, corrections, dimensions,
                new EngineCorrectionMapper(), items, versions, components, publications, feedback,
                teachers, inferences, owners, contract, motor, noMetrics(), em, java.time.Clock.systemUTC());

        var runId = java.util.UUID.randomUUID();
        var planVersionId = java.util.UUID.randomUUID();
        var executionId = java.util.UUID.randomUUID();
        var v4OpId = java.util.UUID.randomUUID();
        var v5OpId = java.util.UUID.randomUUID();

        var orgId = java.util.UUID.fromString("7e570000-0000-4000-8000-000000000001");
        var challenge = ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity.builder()
                .id("challenge-1").challengeId("challenge-1").courseId("course-1").courseCohortId("cohort-1")
                .organizationId(orgId).build();
        var attempt = ar.edu.utn.frc.tup.p4.entities.AttemptEntity.builder()
                .id("attempt-mixed").submittedSha("a".repeat(40)).gradingMode("AUTOMATIC")
                .practicalChallenge(challenge).organizationId(orgId)
                .studentId("student-1").build();
        attempt.recordFeedbackLanguage("en");
        org.mockito.Mockito.when(runs.findAttemptIdentity(runId)).thenReturn(java.util.Optional.of("attempt-mixed"));
        org.mockito.Mockito.when(attempts.findByIdWithChallengeForUpdate("attempt-mixed"))
                .thenReturn(java.util.Optional.of(attempt));

        var document = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument(
                1, ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA, new BigDecimal("60"),
                java.util.List.of(
                        new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Item(
                                "item_complexity",
                                ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.DETERMINISTIC,
                                ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.ReferenceType.CATALOG_CRITERION,
                                "single_responsibility", new BigDecimal("20"), 1, null,
                                new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Configuration(
                                        "Custom complexity label", "Custom complexity description.",
                                        java.util.Map.of())),
                        new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Item(
                                "legacy_design",
                                ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC,
                                ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.ReferenceType.LLM_CRITERION,
                                "legacy_design", new BigDecimal("40"), 1, null,
                                new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Configuration(
                                        "Legacy design", "Assess modular structure.", java.util.Map.of())),
                        new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Item(
                                "code_quality",
                                ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.NON_DETERMINISTIC,
                                ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.ReferenceType.LLM_CRITERION,
                                "code_quality", new BigDecimal("40"), 1, null,
                                new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Configuration(
                                        "Code quality", "Assess naming and readability.", java.util.Map.of()))),
                java.util.List.of());
        var versionEntity = new ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity(
                planVersionId, "challenge-1", 1, json.writeValueAsString(document), "hash", "teacher-1", "v1");
        org.mockito.Mockito.when(versions.findById(planVersionId)).thenReturn(java.util.Optional.of(versionEntity));

        var run = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity.class);
        org.mockito.Mockito.when(run.getId()).thenReturn(runId);
        org.mockito.Mockito.when(run.getAttemptId()).thenReturn("attempt-mixed");
        org.mockito.Mockito.when(run.getPlanVersionId()).thenReturn(planVersionId);
        org.mockito.Mockito.when(run.getSubmittedSha()).thenReturn("a".repeat(40));
        org.mockito.Mockito.when(run.getExecutionId()).thenReturn(executionId);
        org.mockito.Mockito.when(run.getState())
                .thenReturn(ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity.State.READY_TO_PUBLISH);
        org.mockito.Mockito.when(runs.findLocked(runId)).thenReturn(java.util.Optional.of(run));

        var detRow = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity.class);
        org.mockito.Mockito.when(detRow.getItemId()).thenReturn("item_complexity");
        org.mockito.Mockito.when(detRow.getState())
                .thenReturn(ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED);
        org.mockito.Mockito.when(detRow.getScore()).thenReturn(new BigDecimal("100"));
        org.mockito.Mockito.when(detRow.result()).thenReturn(
                new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult(
                        "item_complexity",
                        ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED,
                        new BigDecimal("100")));

        var v4Row = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity.class);
        org.mockito.Mockito.when(v4Row.getId()).thenReturn(v4OpId);
        org.mockito.Mockito.when(v4Row.getItemId()).thenReturn("legacy_design");
        org.mockito.Mockito.when(v4Row.getState())
                .thenReturn(ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED);
        org.mockito.Mockito.when(v4Row.getScore()).thenReturn(new BigDecimal("75"));
        org.mockito.Mockito.when(v4Row.result()).thenReturn(
                new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult(
                        "legacy_design",
                        ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED,
                        new BigDecimal("75")));

        var v5Row = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.entities.GradingPlanRunItemEntity.class);
        org.mockito.Mockito.when(v5Row.getId()).thenReturn(v5OpId);
        org.mockito.Mockito.when(v5Row.getItemId()).thenReturn("code_quality");
        org.mockito.Mockito.when(v5Row.getState())
                .thenReturn(ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED);
        org.mockito.Mockito.when(v5Row.getScore()).thenReturn(new BigDecimal("90"));
        org.mockito.Mockito.when(v5Row.result()).thenReturn(
                new ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult(
                        "code_quality",
                        ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlanItemResult.State.EVALUATED,
                        new BigDecimal("90")));

        org.mockito.Mockito.when(items.findAllByRunIdOrderByItemId(runId))
                .thenReturn(java.util.List.of(detRow, v4Row, v5Row));
        org.mockito.Mockito.when(inferences.findAllByPlanRunIdOrderById(runId)).thenReturn(java.util.List.of());
        org.mockito.Mockito.when(publishedGrades.planPinned("attempt-mixed")).thenReturn(true);
        org.mockito.Mockito.when(publishedGrades.globalPlanRegistered(
                org.mockito.ArgumentMatchers.eq("attempt-mixed"), org.mockito.ArgumentMatchers.eq(runId),
                org.mockito.ArgumentMatchers.any())).thenReturn(true);

        var v4Content = new ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent(
                "Observacion general.",
                java.util.List.of(new ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent.CriterionFeedback(
                        "legacy_design", "Separar responsabilidades.")),
                java.util.List.of());
        var v5Content = new ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent(
                "Good naming.",
                java.util.List.of(new ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent.CriterionFeedback(
                        "code_quality", "Clear method names.", "Use descriptive names across all classes.")),
                java.util.List.of(), "en");
        org.mockito.Mockito.when(components.findById(v4OpId)).thenReturn(java.util.Optional.of(
                new ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmResultEntity(
                        v4OpId, 75, json.writeValueAsString(v4Content), 0, java.time.Instant.now())));
        org.mockito.Mockito.when(components.findById(v5OpId)).thenReturn(java.util.Optional.of(
                new ar.edu.utn.frc.tup.p4.entities.GradingPlanLlmResultEntity(
                        v5OpId, 90, json.writeValueAsString(v5Content), 0, java.time.Instant.now())));

        assertThat(service.publish(runId)).contains(runId);

        var persistedCaptor = org.mockito.ArgumentCaptor.forClass(Object.class);
        org.mockito.Mockito.verify(em, org.mockito.Mockito.atLeastOnce()).persist(persistedCaptor.capture());
        var persistedFeedback = persistedCaptor.getAllValues().stream()
                .filter(ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity.class::isInstance)
                .map(ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity.class::cast)
                .findFirst().orElseThrow();
        var decodedFeedback = json.readValue(persistedFeedback.getPublishedContent(),
                ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent.class);
        assertThat(decodedFeedback.language()).isNull();

        var persistedPlan = persistedCaptor.getAllValues().stream()
                .filter(ar.edu.utn.frc.tup.p4.entities.GradingPlanPublicationEntity.class::isInstance)
                .map(ar.edu.utn.frc.tup.p4.entities.GradingPlanPublicationEntity.class::cast)
                .findFirst().orElseThrow();
        var decodedPlan = json.readValue(persistedPlan.getResultContent(),
                ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.Result.class);
        assertThat(decodedPlan.items().get(0).itemId()).isEqualTo("item_complexity");
        assertThat(decodedPlan.items().get(0).refId()).isEqualTo("single_responsibility");

        var eventCaptor = org.mockito.ArgumentCaptor.forClass(
                ar.edu.utn.frc.tup.p4.events.kafka.ChallengeCorrectedPayload.class);
        org.mockito.Mockito.verify(eventPublisher).publishChallengeCorrected(eventCaptor.capture());
        var payload = ar.edu.utn.frc.tup.p4.events.kafka.AttemptEventPayloads.corrected(
                eventCaptor.getValue(), attempt);
        assertThat(payload.feedbackLanguage()).isNull();
        assertThat(payload.criteria()).hasSize(3);
        assertThat(payload.criteria().get(1).criterionId()).isEqualTo("legacy_design");
        assertThat(payload.criteria().get(1).scoringGuidance()).isNull();
        assertThat(payload.criteria().get(2).criterionId()).isEqualTo("code_quality");
        assertThat(payload.criteria().get(2).scoringGuidance()).isEqualTo("Use descriptive names across all classes.");
    }

    @Test
    void publishedForAttemptResolvesMissingRefIdFromPinnedPlanVersionOnRead() {
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        var runId = java.util.UUID.randomUUID();
        var planVersionId = java.util.UUID.randomUUID();
        var attempts = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository.class);
        var feedbackRepo = org.mockito.Mockito.mock(
                ar.edu.utn.frc.tup.p4.repositories.LlmGradingFeedbackJpaRepository.class);
        var inferences = org.mockito.Mockito.mock(
                ar.edu.utn.frc.tup.p4.repositories.LlmGradingInferenceJpaRepository.class);
        var teacherCorrections = org.mockito.Mockito.mock(
                ar.edu.utn.frc.tup.p4.repositories.TeacherCorrectionJpaRepository.class);
        var corrections = org.mockito.Mockito.mock(
                ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository.class);
        var em = org.mockito.Mockito.mock(jakarta.persistence.EntityManager.class);
        var owners = org.mockito.Mockito.mock(GradingFeedbackOwnerService.class);
        var adjustments = org.mockito.Mockito.mock(
                ar.edu.utn.frc.tup.p4.assessment.adjustment.application.AttemptGradeAdjustmentService.class);
        var feedbackService = new LlmGradingFeedbackService(
                null, attempts, feedbackRepo, null, inferences, teacherCorrections, corrections,
                null, null, em, java.time.Clock.systemUTC(), null, null, owners, adjustments,
                org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.repositories.GradingPlanRunItemJpaRepository.class));

        var run = org.mockito.Mockito.mock(ar.edu.utn.frc.tup.p4.entities.GradingPlanRunEntity.class);
        org.mockito.Mockito.when(run.getId()).thenReturn(runId);
        org.mockito.Mockito.when(run.getAttemptId()).thenReturn("attempt-legacy-plan");
        org.mockito.Mockito.when(run.getPlanVersionId()).thenReturn(planVersionId);

        var legacyPlanResult = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.Result(
                planVersionId, new BigDecimal("85.00"), true, java.util.List.of(),
                java.util.List.of(new ar.edu.utn.frc.tup.p4.dtos.GradingPlanViews.ItemResult(
                        "custom_item_1", null,
                        ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.DETERMINISTIC,
                        new BigDecimal("100.00"), new BigDecimal("100.00"), false, 1, null,
                        new BigDecimal("85.00"), new BigDecimal("85.00"), new BigDecimal("85.00"),
                        null, null, null, null, null, false, null)),
                true);
        var publication = new ar.edu.utn.frc.tup.p4.entities.GradingPlanPublicationEntity(
                run, new BigDecimal("85.00"), json.writeValueAsString(legacyPlanResult), java.time.Instant.now());
        var content = new ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent(
                "La evaluación automática terminó.",
                java.util.List.of(new ar.edu.utn.frc.tup.p4.engine.rubric.feedback.GradingFeedbackContent.CriterionFeedback(
                        "custom_item_1", "El criterio se cumple.")),
                java.util.List.of());
        var feedbackEntity = ar.edu.utn.frc.tup.p4.entities.LlmGradingFeedbackEntity.forPlan(
                run, new BigDecimal("85.00"), "[]", json.writeValueAsString(content), java.time.Instant.now());

        var document = new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument(
                1, ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage.JAVA, new BigDecimal("60"),
                java.util.List.of(new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Item(
                        "custom_item_1",
                        ar.edu.utn.frc.tup.p4.engine.rubric.plan.GradingPlan.Source.DETERMINISTIC,
                        ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.ReferenceType.CATALOG_CRITERION,
                        "single_responsibility", new BigDecimal("100"), 1, null,
                        new ar.edu.utn.frc.tup.p4.dtos.GradingPlanDocument.Configuration(
                                "Custom label", "Custom description", java.util.Map.of()))),
                java.util.List.of());
        var versionEntity = new ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity(
                planVersionId, "challenge-1", 1, json.writeValueAsString(document), "hash", "teacher-1", "v1");

        org.mockito.Mockito.when(feedbackRepo.findByAttemptId("attempt-legacy-plan"))
                .thenReturn(java.util.Optional.of(feedbackEntity));
        org.mockito.Mockito.when(teacherCorrections.findFirstByAttemptIdOrderByVersionDescCreationDatetimeDesc(
                "attempt-legacy-plan")).thenReturn(java.util.Optional.empty());
        org.mockito.Mockito.when(em.find(
                ar.edu.utn.frc.tup.p4.entities.GradingPlanPublicationEntity.class, runId)).thenReturn(publication);
        org.mockito.Mockito.when(em.find(
                ar.edu.utn.frc.tup.p4.entities.GradingPlanVersionEntity.class, planVersionId))
                .thenReturn(versionEntity);
        org.mockito.Mockito.when(adjustments.latest("attempt-legacy-plan")).thenReturn(java.util.Optional.empty());

        var published = feedbackService.publishedForAttempt("attempt-legacy-plan").orElseThrow();

        assertThat(published.gradingPlan().items()).hasSize(1);
        assertThat(published.gradingPlan().items().getFirst().itemId()).isEqualTo("custom_item_1");
        assertThat(published.gradingPlan().items().getFirst().refId()).isEqualTo("single_responsibility");
    }

    @SuppressWarnings("unchecked")
    private static ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingAiMetrics noMetrics() {
        return new ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingAiMetrics(
                org.mockito.Mockito.mock(org.springframework.beans.factory.ObjectProvider.class));
    }
}
