package ar.edu.utn.frc.tup.p4.inline.application;

import ar.edu.utn.frc.tup.p4.assessment.session.domain.exception.AttemptNotActivatedException;
import ar.edu.utn.frc.tup.p4.enginestub.EngineStubDataResolver;
import ar.edu.utn.frc.tup.p4.enginestub.StubEngineChallengeEntity;
import ar.edu.utn.frc.tup.p4.engine.motor.MotorCorrectionPublisher;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineGradingVersionEntity;
import ar.edu.utn.frc.tup.p4.entities.InlineItemVerdictEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.AttemptAnswerSource;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.enums.EngineCorrectionStatus;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptAlreadyExecutedException;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.inline.domain.AnswerKey;
import ar.edu.utn.frc.tup.p4.inline.domain.BlankEntry;
import ar.edu.utn.frc.tup.p4.inline.domain.BlankKind;
import ar.edu.utn.frc.tup.p4.inline.domain.BugEntry;
import ar.edu.utn.frc.tup.p4.inline.domain.LineRange;
import ar.edu.utn.frc.tup.p4.inline.domain.ScoringMode;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerPayload;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerRequest;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAnswerSavedResponse;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineAttemptViewResponse;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineResultResponse;
import ar.edu.utn.frc.tup.p4.inline.web.dto.InlineReviewResponse;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.InlineItemVerdictJpaRepository;
import ar.edu.utn.frc.tup.p4.assessment.access.application.TeachingCourseAccessPolicy;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingMembership;
import ar.edu.utn.frc.tup.p4.assessment.evidence.application.TeachingMembershipPort.TeachingRole;
import ar.edu.utn.frc.tup.p4.services.AttemptFreezeService;
import ar.edu.utn.frc.tup.p4.parameters.OrganizationParameterReader;
import ar.edu.utn.frc.tup.p4.parameters.ParameterCatalog;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class InlineAttemptServiceTest {

    private static final String ATTEMPT = "attempt-1";
    private static final UUID ORGANIZATION = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private static final String STUDENT = "student-1";

    private static final String PROFESSOR = "teacher-1";
    private static final String CO_TEACHER = "teacher-2";
    private static final String COORDINATOR = "coordinator-1";
    private static final String READ_ONLY = "teacher-3";
    private static final String COHORT = "cohort-1";

    private static final UUID VERSION_ID = UUID.randomUUID();

    private static final String BUG_SOURCE = "a\nb\nc\nd\ne\nf\ng\n";

    private static final String COMPLETION_SOURCE = "if (/*@blank id=cond@*/) { /*@blank id=step@*/; }";

    private final AttemptJpaRepository attempts = mock(AttemptJpaRepository.class);

    private final InlineItemVerdictJpaRepository verdicts = mock(InlineItemVerdictJpaRepository.class);

    private final InlineGradingVersionService versions = mock(InlineGradingVersionService.class);

    private final AttemptFreezeService freezes = mock(AttemptFreezeService.class);

    private final MotorCorrectionPublisher motor = mock(MotorCorrectionPublisher.class);

    private final EngineStubDataResolver engine = mock(EngineStubDataResolver.class);

    private final TeachingMembershipPort membership = mock(TeachingMembershipPort.class);
    private final OrganizationParameterReader parameters = mock(OrganizationParameterReader.class);

    private final InlineAttemptService service = new InlineAttemptService(attempts,
            new InlineAttemptGrader(attempts, verdicts, versions, motor), versions, freezes, engine,
            new TeachingCourseAccessPolicy(membership));

    private final List<InlineItemVerdictEntity> savedVerdicts = new ArrayList<>();

    @BeforeEach
    void stubsTheCollaborators() {
        when(parameters.getOrganizationInteger(ORGANIZATION, ParameterCatalog.MAX_WRITTEN_ANSWER_KEY,
                ParameterCatalog.MAX_WRITTEN_ANSWER_MIN, ParameterCatalog.MAX_WRITTEN_ANSWER_MAX)).thenReturn(500);
        service.setOrganizationParameterReader(parameters);
        when(engine.resolveFromBatchOrFallback(any(), eq("challenge-1"))).thenReturn(
                StubEngineChallengeEntity.builder().id("challenge-1").title("Find the bug").build());
        when(attempts.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(verdicts.save(any())).thenAnswer(invocation -> {
            savedVerdicts.add(invocation.getArgument(0));
            return invocation.getArgument(0);
        });
        when(verdicts.findAllByAttemptId(ATTEMPT)).thenAnswer(invocation -> List.copyOf(savedVerdicts));
    }

    @Test
    void showsABugHuntingAttemptWithoutItsKey() {
        AttemptEntity attempt = attempt(null);
        bugHunting(attempt);

        InlineAttemptViewResponse view = service.view(ATTEMPT, STUDENT);

        assertThat(view.getChallengeType()).isEqualTo(ChallengeType.BUG_HUNTING);
        assertThat(view.getTitle()).isEqualTo("Find the bug");
        assertThat(view.getSource()).isEqualTo(BUG_SOURCE);
        assertThat(view.getLineCount()).isEqualTo(7);
        assertThat(view.getBlanks()).isEmpty();
        assertThat(view.getAnswer()).isEqualTo(InlineAnswerPayload.empty());
        assertThat(view.getRevision()).isZero();
        assertThat(view.getStatus()).isEqualTo("IN_PROGRESS");
    }

    @Test
    void showsACodeCompletionAttemptWithNumberedBlanksAndShuffledOptions() {
        AttemptEntity attempt = attempt(null);
        codeCompletion(attempt, ScoringMode.PROPORTIONAL);

        InlineAttemptViewResponse view = service.view(ATTEMPT, STUDENT);

        assertThat(view.getSource()).isEqualTo("if ([[1]]) { [[2]]; }");
        assertThat(view.getBlanks()).extracting("blankId", "number").containsExactly(
                org.assertj.core.groups.Tuple.tuple("cond", 1), org.assertj.core.groups.Tuple.tuple("step", 2));
        assertThat(view.getBlanks().get(0).options()).containsExactlyInAnyOrder("i < n", "i <= n", "i > n");
        assertThat(service.view(ATTEMPT, STUDENT).getBlanks().get(0).options()).isEqualTo(view.getBlanks().get(0).options());
    }

    @Test
    void refusesAnotherStudentAndAWorkspaceAttempt() {
        AttemptEntity attempt = attempt(null);
        bugHunting(attempt);
        assertThatThrownBy(() -> service.view(ATTEMPT, "someone-else"))
                .isInstanceOf(AttemptOwnerMismatchException.class);

        AttemptEntity workspace = AttemptEntity.builder().id("ws-1").studentId(STUDENT)
                .practicalChallenge(challenge()).repositoryUrl("https://git.test/repo").build();
        when(attempts.findById("ws-1")).thenReturn(Optional.of(workspace));
        assertThatThrownBy(() -> service.view("ws-1", STUDENT))
                .isInstanceOf(InlineAttemptConflictException.class)
                .satisfies(error -> assertThat(((InlineAttemptConflictException) error).getSlug())
                        .isEqualTo("not-inline-attempt"));
        when(attempts.findById("missing")).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.view("missing", STUDENT)).isInstanceOf(AttemptNotFoundException.class);
    }

    @Test
    void showsAnSqlAttemptAnsweredInGitWithoutOpeningItsBrowserAnswer() {
        version("SELECT 1", new AnswerKey(ChallengeType.SQL_QUERY, null, null, List.of(), List.of()));
        AttemptEntity answeredInGit = AttemptEntity.builder().id("sql-git").studentId(STUDENT)
                .practicalChallenge(challenge()).organizationId(ORGANIZATION)
                .inlineGradingVersionId(VERSION_ID).answerSource(AttemptAnswerSource.GIT)
                .creationDatetime(Instant.now()).build();
        when(attempts.findById("sql-git")).thenReturn(Optional.of(answeredInGit));

        // The generic screen still refuses it: a repository answer is not edited in the browser.
        assertThatThrownBy(() -> service.view("sql-git", STUDENT))
                .isInstanceOf(InlineAttemptConflictException.class)
                .satisfies(error -> assertThat(((InlineAttemptConflictException) error).getSlug())
                        .isEqualTo("not-inline-attempt"));

        // Its exercise is readable, which is what the desktop app needs to show and try the script.
        InlineAttemptViewResponse view = service.view("sql-git", STUDENT, true);
        assertThat(view.getChallengeType()).isEqualTo(ChallengeType.SQL_QUERY);
        assertThat(view.getAnswer()).isEqualTo(InlineAnswerPayload.empty());
        assertThat(view.getRevision()).isZero();
        assertThat(view.getStatus()).isEqualTo("IN_PROGRESS");
    }

    @Test
    void refusesAVpcrAttemptBecauseItHasNoInlineGradingVersion() {
        AttemptEntity vpcr = AttemptEntity.builder().id("vpcr-1").studentId(STUDENT)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-vpcr")
                        .challengeType(ChallengeTypeEntity.builder().id("java-virtual-code-review-v1").build())
                        .build())
                .vpcrContentVersionId(UUID.randomUUID())
                .build();
        when(attempts.findById("vpcr-1")).thenReturn(Optional.of(vpcr));

        assertThatThrownBy(() -> service.view("vpcr-1", STUDENT))
                .isInstanceOf(InlineAttemptConflictException.class)
                .satisfies(error -> assertThat(((InlineAttemptConflictException) error).getSlug())
                        .isEqualTo("not-inline-attempt"));
        verifyNoInteractions(versions);
    }

    @Test
    void savesTheWholeAnswerAndIncrementsTheRevision() {
        AttemptEntity attempt = attempt(null);
        bugHunting(attempt);

        InlineAnswerSavedResponse saved = service.saveAnswer(ATTEMPT, STUDENT,
                new InlineAnswerRequest(0, List.of(new LineRange(2, 3)), null));

        assertThat(saved.revision()).isEqualTo(1);
        assertThat(attempt.getAnswerJson()).contains("\"bug_ranges\":[{\"from\":2,\"to\":3}]");
        assertThat(service.view(ATTEMPT, STUDENT).getAnswer().bugRanges()).containsExactly(new LineRange(2, 3));
    }

    @Test
    void rejectsAStaleRevisionAFrozenAttemptAndAPassedDeadline() {
        AttemptEntity attempt = attempt(null);
        bugHunting(attempt);
        assertThatThrownBy(() -> service.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(3, List.of(), null)))
                .satisfies(error -> assertThat(((InlineAttemptConflictException) error).getSlug())
                        .isEqualTo("stale-answer"));

        AttemptEntity late = attempt(Instant.now().minus(1, ChronoUnit.MINUTES));
        bugHunting(late);
        assertThatThrownBy(() -> service.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, List.of(), null)))
                .satisfies(error -> assertThat(((InlineAttemptConflictException) error).getSlug())
                        .isEqualTo("deadline-passed"));

        AttemptEntity frozen = attempt(null);
        frozen.recordSubmission(null);
        bugHunting(frozen);
        assertThatThrownBy(() -> service.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, List.of(), null)))
                .satisfies(error -> assertThat(((InlineAttemptConflictException) error).getSlug())
                        .isEqualTo("attempt-frozen"));
    }

    @Test
    void keepsAnAsynchronouslyOpenedAttemptClosedUntilTheMotorActivatesIt() {
        AttemptEntity attempt = attempt(null);
        ReflectionTestUtils.setField(attempt, "activationRequired", true);
        bugHunting(attempt);

        assertThatThrownBy(() -> service.view(ATTEMPT, STUDENT)).isInstanceOf(AttemptNotActivatedException.class);
        assertThatThrownBy(() -> service.view(ATTEMPT, STUDENT, true))
                .isInstanceOf(AttemptNotActivatedException.class);
        assertThatThrownBy(() -> service.context(ATTEMPT, STUDENT, false))
                .isInstanceOf(AttemptNotActivatedException.class);
        assertThatThrownBy(() -> service.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, List.of(), null)))
                .isInstanceOf(AttemptNotActivatedException.class);
        assertThatThrownBy(() -> service.submit(ATTEMPT, STUDENT)).isInstanceOf(AttemptNotActivatedException.class);
        verify(freezes, never()).freezeInline(any(), any(), any());

        Instant start = Instant.now();
        Instant deadline = start.plus(90, ChronoUnit.MINUTES);
        attempt.applyActivation("activation-key", start, start, deadline, null);

        assertThat(service.view(ATTEMPT, STUDENT).getDeadline()).isEqualTo(deadline);
        assertThat(service.saveAnswer(ATTEMPT, STUDENT,
                new InlineAnswerRequest(0, List.of(new LineRange(2, 3)), null)).revision()).isEqualTo(1);
    }

    @Test
    void refusesAnswersAfterTheDeadlineTheActivationRecorded() {
        AttemptEntity attempt = attempt(null);
        ReflectionTestUtils.setField(attempt, "activationRequired", true);
        bugHunting(attempt);
        Instant start = Instant.now().minus(91, ChronoUnit.MINUTES);
        attempt.applyActivation("activation-key", start, start, start.plus(90, ChronoUnit.MINUTES), null);

        assertThatThrownBy(() -> service.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, List.of(), null)))
                .satisfies(error -> assertThat(((InlineAttemptConflictException) error).getSlug())
                        .isEqualTo("deadline-passed"));
    }

    @Test
    void rejectsAnswersThatDoNotFitTheChallenge() {
        AttemptEntity attempt = attempt(null);
        bugHunting(attempt);
        assertThatThrownBy(() -> service.saveAnswer(ATTEMPT, STUDENT,
                new InlineAnswerRequest(0, List.of(new LineRange(6, 9)), null)))
                .isInstanceOf(InvalidInlineAnswerException.class).hasMessageContaining("outside the code (1-7)");

        AttemptEntity completion = attempt(null);
        codeCompletion(completion, ScoringMode.PROPORTIONAL);
        assertThatThrownBy(() -> service.saveAnswer(ATTEMPT, STUDENT,
                new InlineAnswerRequest(0, null, Map.of("unknown", "x"))))
                .isInstanceOf(InvalidInlineAnswerException.class).hasMessageContaining("does not exist");
        assertThatThrownBy(() -> service.saveAnswer(ATTEMPT, STUDENT,
                new InlineAnswerRequest(0, null, Map.of("cond", "i != n"))))
                .isInstanceOf(InvalidInlineAnswerException.class).hasMessageContaining("does not offer");
    }

    @Test
    void submitsAndGradesABugHuntingAttemptAllOrNothing() {
        AttemptEntity attempt = attempt(null);
        bugHunting(attempt);
        attempt.saveAnswer("{\"bug_ranges\":[{\"from\":2,\"to\":3}],\"blanks\":{}}", Instant.now());
        when(freezes.freezeInline(ATTEMPT, null, null)).thenAnswer(invocation -> {
            attempt.recordSubmission(null);
            return attempt;
        });

        InlineResultResponse result = service.submit(ATTEMPT, STUDENT);

        assertThat(result.status()).isEqualTo("GRADED");
        assertThat(result.quality()).isEqualByComparingTo("100");
        assertThat(result.items()).containsExactly(new InlineResultResponse.InlineItemResult("bugs", true));
        verify(motor).publish(ATTEMPT, EngineCorrectionStatus.COMPLETED, new BigDecimal("100.00"), null);
    }

    @Test
    void gradesAWrongRangeAsZero() {
        AttemptEntity attempt = attempt(null);
        bugHunting(attempt);
        attempt.saveAnswer("{\"bug_ranges\":[{\"from\":2,\"to\":2}]}", Instant.now());
        when(freezes.freezeInline(ATTEMPT, null, null)).thenAnswer(invocation -> {
            attempt.recordSubmission(null);
            return attempt;
        });

        InlineResultResponse result = service.submit(ATTEMPT, STUDENT);

        assertThat(result.quality()).isEqualByComparingTo("0");
        assertThat(result.items()).containsExactly(new InlineResultResponse.InlineItemResult("bugs", false));
    }

    @Test
    void refusesASecondSubmit() {
        AttemptEntity attempt = attempt(null);
        attempt.recordSubmission(null);
        bugHunting(attempt);

        assertThatThrownBy(() -> service.submit(ATTEMPT, STUDENT)).isInstanceOf(AttemptAlreadyExecutedException.class);
        verify(freezes, never()).freezeInline(any(), any(), any());
    }

    @Test
    void closesACodeCompletionAttemptAtItsDeadlineWithTheLastAutosave() {
        AttemptEntity attempt = attempt(null);
        codeCompletion(attempt, ScoringMode.PROPORTIONAL);
        attempt.saveAnswer("{\"blanks\":{\"cond\":\"i < n\",\"step\":\"i--\"}}", Instant.now());
        Instant now = Instant.now();
        when(freezes.freezeInline(ATTEMPT, "AUTOSAVE", now)).thenAnswer(invocation -> {
            attempt.recordDeadlineFreeze(null, "AUTOSAVE", now);
            return attempt;
        });

        assertThat(service.closeAtDeadline(ATTEMPT, now)).isTrue();

        ArgumentCaptor<BigDecimal> quality = ArgumentCaptor.forClass(BigDecimal.class);
        verify(motor).publish(eq(ATTEMPT), eq(EngineCorrectionStatus.COMPLETED), quality.capture(), isNull());
        assertThat(quality.getValue()).isEqualByComparingTo("50");
        assertThat(savedVerdicts).extracting(InlineItemVerdictEntity::getItemId, InlineItemVerdictEntity::isCorrect)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("cond", true),
                        org.assertj.core.groups.Tuple.tuple("step", false));
    }

    @Test
    void showsWrittenBlanksWithoutOptionsAndGradesThemIgnoringExtraWhitespace() {
        AttemptEntity attempt = attempt(null);
        writtenCompletion();

        InlineAttemptViewResponse view = service.view(ATTEMPT, STUDENT);
        assertThat(view.getBlanks()).allSatisfy(blank -> {
            assertThat(blank.kind()).isEqualTo(BlankKind.FREE_TEXT);
            assertThat(blank.options()).isEmpty();
        });
        assertThatThrownBy(() -> service.saveAnswer(ATTEMPT, STUDENT,
                new InlineAnswerRequest(0, null, Map.of("cond", "x".repeat(501)))))
                .isInstanceOf(InvalidInlineAnswerException.class);

        attempt.saveAnswer("{\"blanks\":{\"cond\":\"i<n\",\"step\":\"i--\"}}", Instant.now());
        Instant now = Instant.now();
        when(freezes.freezeInline(ATTEMPT, "AUTOSAVE", now)).thenAnswer(invocation -> {
            attempt.recordDeadlineFreeze(null, "AUTOSAVE", now);
            return attempt;
        });
        assertThat(service.closeAtDeadline(ATTEMPT, now)).isTrue();

        assertThat(savedVerdicts).extracting(InlineItemVerdictEntity::getItemId, InlineItemVerdictEntity::isCorrect)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("cond", true),
                        org.assertj.core.groups.Tuple.tuple("step", false));
    }

    @Test
    void aFreeTextAnswerReadsTheParameterOfThePersistedOrganization() {
        attempt(null);
        writtenCompletion();

        service.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, null, Map.of("cond", "i < n")));

        verify(parameters).getOrganizationInteger(ORGANIZATION, ParameterCatalog.MAX_WRITTEN_ANSWER_KEY,
                ParameterCatalog.MAX_WRITTEN_ANSWER_MIN, ParameterCatalog.MAX_WRITTEN_ANSWER_MAX);
    }

    @Test
    void optionOnlyBugHuntingAndSqlAnswersNeverReadTheParameter() {
        AttemptEntity bug = attempt(null);
        bugHunting(bug);
        service.saveAnswer(ATTEMPT, STUDENT,
                new InlineAnswerRequest(0, List.of(new LineRange(2, 3)), null));

        AttemptEntity options = attempt(null);
        codeCompletion(options, ScoringMode.PROPORTIONAL);
        service.saveAnswer(ATTEMPT, STUDENT,
                new InlineAnswerRequest(0, null, Map.of("cond", "i < n", "step", "i++")));

        AttemptEntity sql = attempt(null);
        version("select 1;", new AnswerKey(ChallengeType.SQL_QUERY, ScoringMode.ALL_OR_NOTHING, null,
                List.of(), List.of()));
        service.saveAnswer(ATTEMPT, STUDENT, new InlineAnswerRequest(0, null, null, "select 1"));

        verify(parameters, never()).getOrganizationInteger(any(), any(), anyInt(), anyInt());
    }

    @Test
    void aStaleRevisionIsRejectedBeforeReadingTheParameter() {
        attempt(null);
        writtenCompletion();

        assertThatThrownBy(() -> service.saveAnswer(ATTEMPT, STUDENT,
                new InlineAnswerRequest(3, null, Map.of("cond", "i < n"))))
                .satisfies(error -> assertThat(((InlineAttemptConflictException) error).getSlug())
                        .isEqualTo("stale-answer"));
        verify(parameters, never()).getOrganizationInteger(any(), any(), anyInt(), anyInt());
    }

    @Test
    void missingOrganizationParameterFailsBeforeSavingTheAnswer() {
        attempt(null);
        writtenCompletion();
        when(parameters.getOrganizationInteger(ORGANIZATION, ParameterCatalog.MAX_WRITTEN_ANSWER_KEY,
                ParameterCatalog.MAX_WRITTEN_ANSWER_MIN, ParameterCatalog.MAX_WRITTEN_ANSWER_MAX))
                .thenThrow(new ResponseStatusException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,
                        "The organization parameter is not available"));

        assertThatThrownBy(() -> service.saveAnswer(ATTEMPT, STUDENT,
                new InlineAnswerRequest(0, null, Map.of("cond", "i < n"))))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("503 SERVICE_UNAVAILABLE");
        verify(attempts, never()).save(any());
    }

    @Test
    void doesNothingAtTheDeadlineWhenTheAttemptWasAlreadyFrozen() {
        when(freezes.freezeInline(eq(ATTEMPT), eq("AUTOSAVE"), any()))
                .thenThrow(new AttemptAlreadyExecutedException(ATTEMPT));

        assertThat(service.closeAtDeadline(ATTEMPT, Instant.now())).isFalse();
        verify(motor, never()).publish(any(), any(), any(), any());
    }

    @Test
    void showsTheResultToItsStudentAndToTheChallengeCreatorOnly() {
        AttemptEntity attempt = attempt(null);
        bugHunting(attempt);

        assertThat(service.result(ATTEMPT, STUDENT).status()).isEqualTo("IN_PROGRESS");
        assertThat(service.result(ATTEMPT, PROFESSOR).quality()).isNull();
        assertThatThrownBy(() -> service.result(ATTEMPT, "intruder")).isInstanceOf(AttemptOwnerMismatchException.class);
    }

    @Test
    void theResultOfACohortAttemptIsReadByItsActiveProfessorOnly() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT).courseCohortId(COHORT)
                .practicalChallenge(challenge()).inlineGradingVersionId(VERSION_ID).creationDatetime(Instant.now())
                .build();
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt));
        bugHunting(attempt);
        when(membership.teachingMembershipOf(COHORT, CO_TEACHER))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, CO_TEACHER, TeachingRole.PROFESSOR)));
        when(membership.teachingMembershipOf(COHORT, READ_ONLY))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, READ_ONLY, TeachingRole.PROFESSOR_READ_ONLY)));

        when(membership.teachingMembershipOf(COHORT, COORDINATOR))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, COORDINATOR, TeachingRole.GESTOR)));

        assertThat(service.result(ATTEMPT, CO_TEACHER).status()).isEqualTo("IN_PROGRESS");
        assertThat(service.result(ATTEMPT, READ_ONLY).status()).isEqualTo("IN_PROGRESS");
        assertThatThrownBy(() -> service.result(ATTEMPT, COORDINATOR)).isInstanceOf(AttemptOwnerMismatchException.class);
        assertThatThrownBy(() -> service.result(ATTEMPT, PROFESSOR)).isInstanceOf(AttemptOwnerMismatchException.class);
    }

    @Test
    void reviewsABugHuntingAttemptJudgingEveryMarkedRangeAgainstTheBugsOfTheKey() {
        cohortAttempt("{\"bug_ranges\":[{\"from\":5,\"to\":6},{\"from\":2,\"to\":3}],\"blanks\":{}}");
        version(BUG_SOURCE, new AnswerKey(ChallengeType.BUG_HUNTING, null, null, List.of(
                new BugEntry("b2", new LineRange(6, 6), null),
                new BugEntry("b1", new LineRange(2, 3), "Off by one")), List.of()));

        InlineReviewResponse review = service.review(ATTEMPT, CO_TEACHER);

        assertThat(review.challengeType()).isEqualTo(ChallengeType.BUG_HUNTING);
        assertThat(review.scoringMode()).isEqualTo(ScoringMode.ALL_OR_NOTHING);
        assertThat(review.source()).isEqualTo(BUG_SOURCE);
        assertThat(review.lineCount()).isEqualTo(7);
        assertThat(review.markedRanges()).containsExactly(new InlineReviewResponse.MarkedRange(2, 3, true),
                new InlineReviewResponse.MarkedRange(5, 6, false));
        assertThat(review.bugs()).containsExactly(
                new InlineReviewResponse.Bug("b1", new LineRange(2, 3), "Off by one"),
                new InlineReviewResponse.Bug("b2", new LineRange(6, 6), null));
        assertThat(review.blanks()).isEmpty();
    }

    @Test
    void reviewsACodeCompletionAttemptWithTheAnswerAndTheExpectedTextOfEveryBlank() {
        cohortAttempt("{\"bug_ranges\":[],\"blanks\":{\"cond\":\"i<n\"}}");
        writtenCompletion();

        InlineReviewResponse review = service.review(ATTEMPT, READ_ONLY);

        assertThat(review.source()).isEqualTo("if ([[1]]) { [[2]]; }");
        assertThat(review.scoringMode()).isEqualTo(ScoringMode.PROPORTIONAL);
        assertThat(review.markedRanges()).isEmpty();
        assertThat(review.bugs()).isEmpty();
        assertThat(review.blanks()).containsExactly(
                new InlineReviewResponse.Blank("cond", 1, BlankKind.FREE_TEXT, "i<n", true, "i < n", List.of()),
                new InlineReviewResponse.Blank("step", 2, BlankKind.FREE_TEXT, null, false, "i++", List.of("++i")));
    }

    @Test
    void neverServesTheReviewToTheStudentNorToACallerWhoDoesNotTeachTheCohort() {
        cohortAttempt(null);
        bugHunting(null);

        assertThatThrownBy(() -> service.review(ATTEMPT, STUDENT)).isInstanceOf(AttemptOwnerMismatchException.class);
        assertThatThrownBy(() -> service.review(ATTEMPT, COORDINATOR))
                .isInstanceOf(AttemptOwnerMismatchException.class);
        assertThatThrownBy(() -> service.review(ATTEMPT, PROFESSOR)).isInstanceOf(AttemptOwnerMismatchException.class);
        verifyNoInteractions(versions);
    }

    @Test
    void neverServesTheReviewToTheOwnerEvenWhenTheyAlsoTeachTheCohort() {
        cohortAttempt(null);
        bugHunting(null);
        when(membership.teachingMembershipOf(COHORT, STUDENT))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, STUDENT, TeachingRole.PROFESSOR)));

        assertThatThrownBy(() -> service.review(ATTEMPT, STUDENT)).isInstanceOf(AttemptOwnerMismatchException.class);
        verifyNoInteractions(versions);
    }

    @Test
    void neverServesTheReviewToTheCreatorOfAChallengeWithoutCohortWhoOwnsTheAttempt() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT).studentId(PROFESSOR).practicalChallenge(challenge())
                .inlineGradingVersionId(VERSION_ID).creationDatetime(Instant.now()).build();
        attempt.recordSubmission(null);
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt));
        bugHunting(null);

        assertThatThrownBy(() -> service.review(ATTEMPT, PROFESSOR)).isInstanceOf(AttemptOwnerMismatchException.class);
        verifyNoInteractions(versions);
    }

    private void cohortAttempt(String answerJson) {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT).courseCohortId(COHORT)
                .practicalChallenge(challenge()).inlineGradingVersionId(VERSION_ID).creationDatetime(Instant.now())
                .build();
        if (answerJson != null) {
            attempt.saveAnswer(answerJson, Instant.now());
        }
        attempt.recordSubmission(null);
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(membership.teachingMembershipOf(COHORT, CO_TEACHER))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, CO_TEACHER, TeachingRole.PROFESSOR)));
        when(membership.teachingMembershipOf(COHORT, READ_ONLY))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, READ_ONLY, TeachingRole.PROFESSOR_READ_ONLY)));
        when(membership.teachingMembershipOf(COHORT, COORDINATOR))
                .thenReturn(Optional.of(new TeachingMembership(COHORT, COORDINATOR, TeachingRole.GESTOR)));
    }

    @Test
    void tellsTheInlineTypeOfAChallenge() {
        assertThat(InlineAttemptService.inlineTypeOf(challenge())).isEqualTo(ChallengeType.BUG_HUNTING);
        assertThat(InlineAttemptService.inlineTypeOf(PracticalChallengeEntity.builder().id("c").build())).isNull();
        assertThat(InlineAttemptService.inlineTypeOf(PracticalChallengeEntity.builder().id("c")
                .challengeType(ChallengeTypeEntity.builder().id("java-algorithms-auto-tests-v1").build()).build()))
                .isNull();
    }

    @Test
    void retriesAPendingSqlCorrectionWhenTheSweeperCallsIt() {
        AttemptEntity attempt = frozenSqlAttempt();
        InlineAttemptGrader grader = mock(InlineAttemptGrader.class);
        InlineAttemptService sweeper = new InlineAttemptService(attempts, grader, versions, freezes, engine,
                new TeachingCourseAccessPolicy(membership));
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
        doAnswer(invocation -> {
            ((AttemptEntity) invocation.getArgument(0)).recordInlineQuality(BigDecimal.TEN);
            return null;
        }).when(grader).grade(attempt);

        assertThat(sweeper.retryPendingCorrection(ATTEMPT)).isTrue();

        verify(grader).grade(attempt);
    }

    @Test
    void theSweeperLeavesAnAttemptThatIsNotAPendingSqlCorrection() {
        AttemptEntity attempt = attempt(null);
        InlineAttemptGrader grader = mock(InlineAttemptGrader.class);
        InlineAttemptService sweeper = new InlineAttemptService(attempts, grader, versions, freezes, engine,
                new TeachingCourseAccessPolicy(membership));

        assertThat(sweeper.retryPendingCorrection(ATTEMPT)).isFalse();

        verifyNoInteractions(grader);
    }

    @Test
    void listsThePendingCorrectionsInABoundedWindow() {
        when(attempts.findPendingInlineCorrectionIds(any(), eq(org.springframework.data.domain.PageRequest.ofSize(10))))
                .thenReturn(List.of(ATTEMPT));

        assertThat(service.pendingCorrectionIds(Instant.now(), 10)).containsExactly(ATTEMPT);
    }

    private AttemptEntity frozenSqlAttempt() {
        return AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT)
                .practicalChallenge(PracticalChallengeEntity.builder().id("challenge-sql").userCreatorId(PROFESSOR)
                        .statement("Select it").challengeType(ChallengeTypeEntity.builder().id("sql-sql-query-v1")
                                .build())
                        .build())
                .inlineGradingVersionId(VERSION_ID).submissionDatetime(Instant.now()).build();
    }

    private AttemptEntity attempt(Instant deadline) {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT).practicalChallenge(challenge())
                .organizationId(ORGANIZATION).inlineGradingVersionId(VERSION_ID).deadline(deadline)
                .creationDatetime(Instant.now()).build();
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt));
        when(attempts.findByIdForUpdate(ATTEMPT)).thenReturn(Optional.of(attempt));
        return attempt;
    }

    private static PracticalChallengeEntity challenge() {
        return PracticalChallengeEntity.builder().id("challenge-1").userCreatorId(PROFESSOR).statement("Find it")
                .challengeType(ChallengeTypeEntity.builder().id("java-bug-hunting-v1").build()).build();
    }

    @Test
    void showsAVariantAttemptWithTheMotorIdAndItsTitleButItsOwnStatement() {
        AttemptEntity attempt = AttemptEntity.builder().id(ATTEMPT).studentId(STUDENT)
                .practicalChallenge(PracticalChallengeEntity.builder().id("variant-1").challengeId("challenge-1")
                        .userCreatorId(PROFESSOR).statement("Find it in the variant")
                        .challengeType(ChallengeTypeEntity.builder().id("java-bug-hunting-v1").build()).build())
                .inlineGradingVersionId(VERSION_ID).creationDatetime(Instant.now()).build();
        when(attempts.findById(ATTEMPT)).thenReturn(Optional.of(attempt));
        bugHunting(attempt);

        InlineAttemptViewResponse view = service.view(ATTEMPT, STUDENT);

        assertThat(view.getChallengeId()).isEqualTo("challenge-1");
        assertThat(view.getTitle()).isEqualTo("Find the bug");
        assertThat(view.getStatement()).isEqualTo("Find it in the variant");
        verify(engine).resolveBatch(List.of("challenge-1"));
    }

    private void bugHunting(AttemptEntity attempt) {
        version(BUG_SOURCE, new AnswerKey(ChallengeType.BUG_HUNTING, null, null,
                List.of(new BugEntry("b1", new LineRange(2, 3), null)), List.of()));
    }

    private void codeCompletion(AttemptEntity attempt, ScoringMode mode) {
        version(COMPLETION_SOURCE, new AnswerKey(ChallengeType.CODE_COMPLETION, mode, null, List.of(), List.of(
                new BlankEntry("cond", BlankKind.OPTIONS, List.of("i < n", "i <= n", "i > n"), "i < n", null),
                new BlankEntry("step", BlankKind.OPTIONS, List.of("i++", "i--"), "i++", null))));
    }

    private void writtenCompletion() {
        version(COMPLETION_SOURCE, new AnswerKey(ChallengeType.CODE_COMPLETION, ScoringMode.PROPORTIONAL, null,
                List.of(), List.of(
                        new BlankEntry("cond", BlankKind.FREE_TEXT, null, "i < n", null),
                        new BlankEntry("step", BlankKind.FREE_TEXT, null, "i++", List.of("++i")))));
    }

    private void version(String source, AnswerKey key) {
        InlineGradingVersionEntity version = InlineGradingVersionEntity.builder().id(VERSION_ID)
                .practicalChallengeId("challenge-1").templateCommitSha("sha").source(source).answerKey("{}")
                .createdAt(Instant.now()).build();
        when(versions.find(VERSION_ID)).thenReturn(version);
        when(versions.answerKey(version)).thenReturn(key);
    }
}
