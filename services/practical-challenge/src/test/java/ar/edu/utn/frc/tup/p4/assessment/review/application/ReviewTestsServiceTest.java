package ar.edu.utn.frc.tup.p4.assessment.review.application;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.RunnerResult;
import ar.edu.utn.frc.tup.p4.engine.runner.SuiteVisibility;
import ar.edu.utn.frc.tup.p4.entities.EngineCorrectionEntity;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.entities.ExecutionEntity;
import ar.edu.utn.frc.tup.p4.repositories.EngineCorrectionJpaRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Per-test detail of the correction, as the desktop review lists it. */
class ReviewTestsServiceTest {

    private static final String ATTEMPT = "attempt-1";

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private EngineCorrectionJpaRepository corrections;
    private ReviewTestsService service;

    @BeforeEach
    void setUp() {
        corrections = mock(EngineCorrectionJpaRepository.class);
        service = new ReviewTestsService(corrections);
    }

    @Test
    void listsTheVisibleCasesOfTheNewestCorrection() {
        when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(ATTEMPT,
                        EngineCorrectionStatus.PARTIAL))
                .thenReturn(Optional.of(correction(runnerJson())));

        List<ReviewTestCase> cases = service.casesOf(ATTEMPT);

        assertThat(cases).containsExactly(
                new ReviewTestCase("c1", "PASSED", 12L, null),
                new ReviewTestCase("calculates the total", "FAILED", 5L, "AssertionError"),
                new ReviewTestCase("c3", "SKIPPED", null, null));
    }

    @Test
    void anAttemptWithoutCorrectionHasNoCases() {
        when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(ATTEMPT,
                        EngineCorrectionStatus.PARTIAL)).thenReturn(Optional.empty());

        assertThat(service.casesOf(ATTEMPT)).isEmpty();
    }

    @Test
    void aCorrectionWithoutExecutionHasNoCases() {
        when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(ATTEMPT,
                        EngineCorrectionStatus.PARTIAL))
                .thenReturn(Optional.of(EngineCorrectionEntity.builder().build()));

        assertThat(service.casesOf(ATTEMPT)).isEmpty();
    }

    @Test
    void anUnreadableRunnerResultHasNoCases() {
        when(corrections.findFirstByAttemptIdAndStatusNotOrderByCreationDatetimeDesc(ATTEMPT,
                        EngineCorrectionStatus.PARTIAL))
                .thenReturn(Optional.of(correction("not json")));

        assertThat(service.casesOf(ATTEMPT)).isEmpty();
    }

    private static String runnerJson() {
        RunnerResult run = RunnerResult.of(null, List.of(
                CaseResult.builder().caseId("c1").visibility(SuiteVisibility.TESTS).passed(true)
                        .executionTimeMs(12).build(),
                CaseResult.builder().caseId("c2").displayName("calculates the total")
                        .visibility(SuiteVisibility.TESTS).passed(false).executionTimeMs(5)
                        .exceptionType("AssertionError").failureKind(CaseFailureKind.WRONG_OUTPUT).build(),
                CaseResult.builder().caseId("c3").visibility(SuiteVisibility.TESTS).notExecuted(true).timeUnknown(true).build(),
                CaseResult.builder().caseId("hidden").visibility(SuiteVisibility.SCORE).passed(false).build()));
        return JSON.writeValueAsString(run);
    }

    private static EngineCorrectionEntity correction(String runnerResult) {
        return EngineCorrectionEntity.builder()
                .execution(ExecutionEntity.builder().runnerResult(runnerResult).build())
                .build();
    }
}
