package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.TestRequestIdentity;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDisabledException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorInteractionNotAllowedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorProviderContractException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorUsageLimitReachedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorResultUncertainException;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorTranscriptRepository;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.mock.InMemoryTutorAiEventSink;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.CsvSource;
import ar.edu.utn.frc.tup.p4.tutor.web.dto.TutorEvidenceItem;
import org.junit.jupiter.params.provider.ValueSource;
import ar.edu.utn.frc.tup.p4.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.dtos.AttemptExecutionResponse;
import ar.edu.utn.frc.tup.p4.services.AttemptExecutionService;
import ar.edu.utn.frc.tup.p4.services.SubmitService;
import ar.edu.utn.frc.tup.p4.workspace.application.WorkspaceService;
import ar.edu.utn.frc.tup.p4.workspace.application.port.CourseGitConfigPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.CommitResult;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitCourseConfig;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderPort;
import ar.edu.utn.frc.tup.p4.workspace.domain.GitProviderType;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;
import ar.edu.utn.frc.tup.p4.workspace.infrastructure.git.GitProviderFactory;
import ar.edu.utn.frc.tup.p4.llm.outbox.LlmOutboxRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import java.net.SocketTimeoutException;
import java.util.UUID;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;

/** Real transactions prove pre-call evidence, failure replay and concurrent deduplication. */
@SpringBootTest(properties = {"spring.datasource.url=jdbc:h2:mem:tutor-ledger;DB_CLOSE_DELAY=-1",
        "spring.jpa.show-sql=false", "app.assessment.mock.enabled=true"})
class TutorInteractionPersistenceIntegrationTest {
    private static final String STUDENT = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    private static final String CONVERSATION = "349f7278-563e-45e6-8013-60158b129a65";
    @Autowired protected TutorMessageService service;
    @Autowired protected TutorInteractionStore store;
    @Autowired protected TutorInteractionRepository interactions;
    @Autowired private TutorTranscriptRepository transcripts;
    @Autowired private AttemptJpaRepository attempts;
    @Autowired private LanguageJpaRepository languages;
    @Autowired private ProfileJpaRepository profiles;
    @Autowired private ChallengeTypeJpaRepository types;
    @Autowired private PracticalChallengeJpaRepository challenges;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private TutorEvidenceQueryService evidenceQuery;
    @Autowired private JdbcTemplate evidenceJdbc;
    @Autowired private InMemoryTutorAiEventSink aiEvents;
    @MockitoBean protected TutorMessageClient client;
    @MockitoBean private PracticalChallengeCatalog catalog;
    @MockitoSpyBean private TutorTranscriptService transcriptService;
    @Autowired private WorkspaceService workspace;
    @Autowired private SubmitService submit;
    @Autowired private LlmOutboxRepository outbox;
    @MockitoBean private GitProviderFactory gitProviders;
    @MockitoBean private CourseGitConfigPort gitCourses;
    @MockitoBean private AttemptExecutionService execution;
    private AttemptEntity attempt;
    protected TutorInteractionRequest request;
    private TestRequestIdentity requestIdentity;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void saveAndSubmitFinishWhileTheSameAttemptWaitsForTutor(boolean providerFails) throws Exception {
        String savedSha = "a".repeat(40);
        String submittedSha = "b".repeat(40);
        List<WorkspaceFile> files = List.of(new WorkspaceFile("template/Main.java", "class Main {}"));
        GitProviderPort git = mock(GitProviderPort.class);
        when(gitCourses.findByCohortId(any(), any())).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.LOCAL, "test", "https://git.test")));
        when(gitCourses.findByCohortId(any())).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.LOCAL, "test", "https://git.test")));
        when(gitProviders.getProvider(any())).thenReturn(git);
        when(git.commitCode(any(), any(), any())).thenReturn(new CommitResult(savedSha, "main", Instant.now()),
                new CommitResult(submittedSha, "main", Instant.now()));
        when(git.getFiles(any(), any(), any(), anyBoolean())).thenReturn(files);
        when(execution.execute(any(), any(), any())).thenReturn(AttemptExecutionResponse.builder().build());
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(client.sendMessage(any(), any(UUID.class))).thenAnswer(invocation -> {
            started.countDown();
            assertThat(release.await(15, TimeUnit.SECONDS)).isTrue();
            if (providerFails) {
                throw new TutorServiceUnavailableException("Synthetic provider failure");
            }
            return new TutorMessage("Late answer", TutorState.COMPLETED, CONVERSATION,
                    "guardrail_output", "fuga_solucion");
        });
        String frozenEvent;
        try (var executor = Executors.newFixedThreadPool(2)) {
            var tutor = executor.submit(() -> service.sendMessage(request));
            try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                var delivery = executor.submit(() -> {
                    assertThat(workspace.sync(attempt.getId(), STUDENT, files).commitSha()).isEqualTo(savedSha);
                    assertThat(attempts.findById(attempt.getId()).orElseThrow().getHeadSha()).isEqualTo(savedSha);
                    return submit.submit(attempt.getId(), STUDENT, files);
                });
                assertThat(delivery.get(3, TimeUnit.SECONDS).commitSha()).isEqualTo(submittedSha);
                assertThat(tutor.isDone()).isFalse();
                assertThat(attempts.findById(attempt.getId()).orElseThrow().getStatus())
                        .isEqualTo(AttemptStatus.SUBMITTED);
                assertThat(transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).isEmpty();
                frozenEvent = outbox.findAll().stream().filter(event -> event.getAggregateId().equals(attempt.getId()))
                        .findFirst().orElseThrow().getEventBody();
            } finally {
                release.countDown();
            }
            assertThatThrownBy(() -> tutor.get(5, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
                    .hasCauseInstanceOf(TutorServiceUnavailableException.class);
        }
        var interaction = interactions.findById(request.upstreamKey()).orElseThrow();
        assertThat(interaction.getOutcome()).isEqualTo(TutorInteractionOutcome.UNAVAILABLE);
        assertThat(interaction.getFinishedAt()).isNotNull();
        assertThat(interaction.getResponseMessage()).isNull();
        assertThat(interaction.getOrigin()).isNull();
        assertThat(interaction.getIncidentReason()).isNull();
        assertThat(interaction.getResponseConversationId()).isNull();
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getHeadSha()).isEqualTo(savedSha);
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getSubmittedSha()).isEqualTo(submittedSha);
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getLlmConversationId()).isNull();
        assertThat(transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).isEmpty();
        assertThat(outbox.findAll().stream().filter(event -> event.getAggregateId().equals(attempt.getId()))
                .map(event -> event.getEventBody()).toList()).containsExactly(frozenEvent);
        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorInteractionNotAllowedException.class);
        verify(client, times(1)).sendMessage(any(), any(UUID.class));
    }

    @ParameterizedTest
    @EnumSource(TutorInteractionOutcome.class)
    void readsEveryOutcomeWithoutCallingProviderOrChangingStoredEvidence(TutorInteractionOutcome outcome) {
        store.reserve(request);
        TutorInteractionEntity row = interactions.findById(request.upstreamKey()).orElseThrow();
        if (outcome == TutorInteractionOutcome.COMPLETED || outcome == TutorInteractionOutcome.BLOCKED) {
            row.complete(new TutorMessage("Retained answer", TutorState.valueOf(outcome.name()), CONVERSATION));
        } else if (outcome != TutorInteractionOutcome.PENDING) {
            row.fail(outcome, outcome == TutorInteractionOutcome.QUOTA_REJECTED ? "30" : null);
        }
        interactions.saveAndFlush(row);
        row = interactions.findById(request.upstreamKey()).orElseThrow();
        var page = evidenceQuery.read(request.attemptId(), null, 20);
        assertThat(page.items()).hasSize(1);
        var item = page.items().getFirst();
        assertThat(item.id()).isEqualTo(request.upstreamKey());
        assertThat(item.question()).isEqualTo("Help");
        assertThat(item.outcome()).isEqualTo(outcome);
        assertThat(item.response()).isEqualTo(row.getResponseMessage());
        assertThat(item.finishedAt()).isEqualTo(row.getFinishedAt());
        assertThat(item.retryAfter()).isEqualTo(row.getRetryAfter());
        assertThat(page.nextCursor()).isNull();
        verifyNoInteractions(client);
        assertThat(transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).isEmpty();
    }

    @Test
    void paginatesTimestampTiesAndRejectsCrossAttemptOrMissingCursors() {
        var command = new TutorMessageCommand(attempt.getId(), attempt.getPracticalChallenge().getId(),
                null, STUDENT, ChallengeType.BUG_HUNTING, TutorRiskLevel.HIGH, "Question", null, null);
        var first = new TutorInteractionRequest(attempt.getId(), STUDENT, "Question",
                UUID.fromString("10000000-0000-0000-0000-000000000001"), null, null);
        var last = new TutorInteractionRequest(attempt.getId(), STUDENT, "Question",
                UUID.fromString("f0000000-0000-0000-0000-000000000001"), null, null);
        interactions.saveAndFlush(new TutorInteractionEntity(last, command));
        interactions.saveAndFlush(new TutorInteractionEntity(first, command));
        evidenceJdbc.update("UPDATE tutor_interactions SET created_at = ? WHERE attempt_id = ?",
                java.sql.Timestamp.from(java.time.Instant.parse("2026-10-01T00:00:00Z")), attempt.getId());
        var page = evidenceQuery.read(attempt.getId(), null, 1);
        assertThat(page.items()).extracting(item -> item.id()).containsExactly(first.upstreamKey());
        assertThat(page.nextCursor()).isEqualTo(first.upstreamKey());
        var next = evidenceQuery.read(attempt.getId(), page.nextCursor(), 1);
        assertThat(next.items()).extracting(item -> item.id()).containsExactly(last.upstreamKey());
        assertThat(next.nextCursor()).isNull();
        assertThat(evidenceQuery.read(attempt.getId(), last.upstreamKey(), 1).items()).isEmpty();
        assertThat(evidenceQuery.read("another-attempt", null, 20).items()).isEmpty();
        assertThatThrownBy(() -> evidenceQuery.read("another-attempt", first.upstreamKey(), 20))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> evidenceQuery.read(attempt.getId(), UUID.randomUUID(), 20))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(client);
    }

    @Test
    void boundsEvidencePageSize() {
        assertThatThrownBy(() -> evidenceQuery.read(attempt.getId(), null, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> evidenceQuery.read(attempt.getId(), null, 101)).isInstanceOf(IllegalArgumentException.class);
        assertThat(evidenceQuery.read(attempt.getId(), null, 100).items()).isEmpty();
        verifyNoInteractions(client);
    }

    @BeforeEach
    void createsAnOwnedAttempt() {
        attempt = new AttemptFixture(languages, profiles, types, challenges, attempts).createAttempt(STUDENT);
        requestIdentity = TestRequestIdentity.inheritableService(attempt.getOrganizationId());
        request = new TutorInteractionRequest(attempt.getId(), STUDENT, "Help", UUID.randomUUID(),
                UUID.randomUUID(), UUID.randomUUID());
        when(catalog.typeOf(any())).thenReturn(ChallengeType.BUG_HUNTING);
    }

    @AfterEach
    void restoresRequestIdentity() {
        requestIdentity.close();
    }

    @ParameterizedTest
    @EnumSource(TutorState.class)
    void commitsTheQuestionBeforeCallingAndReplaysEveryProviderState(TutorState state) {
        TutorMessage response = new TutorMessage("Safe tutor notice", state, CONVERSATION);
        when(client.sendMessage(any(), any(UUID.class))).thenAnswer(invocation -> {
            TransactionTemplate independent = new TransactionTemplate(transactionManager);
            independent.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            TutorInteractionEntity reserved = independent.execute(status ->
                    interactions.findById(request.upstreamKey()).orElseThrow());
            assertThat(reserved).isNotNull();
            assertThat(reserved.getOutcome()).isEqualTo(TutorInteractionOutcome.PENDING);
            assertThat(reserved.getContext().getContent()).isEqualTo("Help");
            assertThat(reserved.getContext().getRiskLevel()).isEqualTo(TutorRiskLevel.HIGH);
            assertThat(reserved.getSessionId()).isEqualTo(request.sessionId());
            return response;
        });
        assertThat(service.sendMessage(request)).isEqualTo(response);
        TutorMessageService recreated = new TutorMessageService(attempts, store);
        assertThat(recreated.sendMessage(request)).isEqualTo(response);
        verify(client, times(1)).sendMessage(any(), any(UUID.class));
        TutorInteractionEntity saved = interactions.findById(request.upstreamKey()).orElseThrow();
        assertThat(saved.getOutcome().name()).isEqualTo(state.name());
        assertThat(saved.getFinishedAt()).isAfterOrEqualTo(saved.getCreatedAt());
        assertThat(saved.getResponseConversationId()).isEqualTo(CONVERSATION);
        assertThat(transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId()))
                .hasSize(state == TutorState.COMPLETED ? 2 : 0);
    }

    @Test
    void aDisabledAttemptNeverReachesTheProviderAndLeavesNoEvidence() {
        evidenceJdbc.update("UPDATE attempts SET llm_allowed = false WHERE attempt_id = ?", attempt.getId());

        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorDisabledException.class);

        verifyNoInteractions(client);
        assertThat(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(attempt.getId())).isEmpty();
        assertThat(transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).isEmpty();
    }

    @Test
    void recordsTheRequestAndTheCompletedResponseAsAttestedAiEvents() {
        when(client.sendMessage(any(), any(UUID.class)))
                .thenReturn(new TutorMessage("Safe answer", TutorState.COMPLETED, CONVERSATION));

        service.sendMessage(request);

        var events = aiEvents.eventsOf(request.sessionId());
        assertThat(events).extracting(InMemoryTutorAiEventSink.RecordedEvent::type)
                .containsExactly("AI_REQUEST", "AI_RESPONSE");
        assertThat(events.get(0).payload().get("interactionKey").asString())
                .isEqualTo(request.upstreamKey().toString());
        assertThat(events.get(0).payload().get("message").asString()).isEqualTo("Help");
        assertThat(events.get(0).payload().get("clientRequestId").asString())
                .isEqualTo(request.clientRequestId().toString());
        assertThat(events.get(1).payload().get("state").asString()).isEqualTo("completed");
        assertThat(events.get(1).payload().get("message").asString()).isEqualTo("Safe answer");
        assertThat(events.get(1).payload().get("conversationId").asString()).isEqualTo(CONVERSATION);
        assertThat(events.get(1).payload().has("latencyMs")).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"model,,COMPLETED", "guardrail_input,intent_manipulation,COMPLETED",
        "guardrail_output,codigo_reemplazado,COMPLETED", "guardrail_output,fuga_solucion,COMPLETED",
        "model,codigo_oculto,COMPLETED", "guardrail_output,unclassified,COMPLETED",
        "unavailable,provider_unavailable,UNAVAILABLE", "rules,provider_unavailable,COMPLETED"})
    void retainsMetadataForTeacherReadAndDurableReplay(String origin, String reason, TutorState state) {
        var response = new TutorMessage("Safe provider reply", state, CONVERSATION, origin, reason);
        when(client.sendMessage(any(), any(UUID.class))).thenReturn(response);
        assertThat(service.sendMessage(request)).isEqualTo(response);
        var recreated = new TutorMessageService(attempts, store);
        assertThat(recreated.sendMessage(request)).isEqualTo(response);
        var saved = interactions.findById(request.upstreamKey()).orElseThrow();
        assertThat(saved.replay()).isEqualTo(response);
        assertThat(saved.getContext().getContent()).isEqualTo(request.content());
        var evidence = TutorEvidenceItem.from(saved);
        assertThat(evidence.origin()).isEqualTo(origin);
        assertThat(evidence.incidentReason()).isEqualTo(reason);
        assertThat(evidence.outcome().name()).isEqualTo(state.name());
        verify(client, times(1)).sendMessage(any(), any(UUID.class));
    }

    @Test
    void retainsQuotaMetadataAndDoesNotInvokeAgainOnReplay() {
        when(client.sendMessage(any(), any(UUID.class)))
                .thenThrow(new TutorUsageLimitReachedException("30", new IllegalStateException("private body")));
        for (int replay = 0; replay < 2; replay++) {
            assertThatThrownBy(() -> service.sendMessage(request))
                    .isInstanceOfSatisfying(TutorUsageLimitReachedException.class,
                            failure -> assertThat(failure.retryAfter()).isEqualTo("30"));
        }
        verify(client, times(1)).sendMessage(any(), any(UUID.class));
        assertThat(interactions.findById(request.upstreamKey()).orElseThrow().getOutcome())
                .isEqualTo(TutorInteractionOutcome.QUOTA_REJECTED);
        assertThat(transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).isEmpty();
    }

    @Test
    void keepsTheQuestionAfterATransportTimeoutWithoutStoringSensitiveErrorText() {
        when(client.sendMessage(any(), any(UUID.class))).thenThrow(new TutorServiceUnavailableException(
                "private upstream details", new SocketTimeoutException("private URL")));
        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorServiceUnavailableException.class);
        assertThatThrownBy(() -> service.sendMessage(request)).hasMessage("The LLM tutor call failed");
        TutorInteractionEntity saved = interactions.findById(request.upstreamKey()).orElseThrow();
        assertThat(saved.getOrigin()).isNull();
        assertThat(saved.getIncidentReason()).isNull();
        assertThat(saved.getOutcome()).isEqualTo(TutorInteractionOutcome.PENDING);
        assertThat(saved.getContext().getContent()).isEqualTo("Help");
        assertThat(saved.getResponseMessage()).isNull();
        verify(client, times(2)).sendMessage(any(), org.mockito.ArgumentMatchers.eq(request.upstreamKey()));
    }

    @Test
    void recoversAnUncertainResultWithTheFrozenKeyAndOneLogicalRequestEvidence() {
        when(client.sendMessage(any(), any(UUID.class))).thenThrow(new TutorResultUncertainException(null))
                .thenReturn(new TutorMessage("Recovered answer", TutorState.COMPLETED, CONVERSATION,
                        "model", "codigo_oculto"));
        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorResultUncertainException.class);
        TutorInteractionRequest other = new TutorInteractionRequest(attempt.getId(), STUDENT, "Other question",
                UUID.randomUUID(), request.sessionId(), UUID.randomUUID());
        assertThatThrownBy(() -> service.sendMessage(other)).isInstanceOf(TutorInteractionNotAllowedException.class);
        assertThat(service.sendMessage(request).message()).isEqualTo("Recovered answer");
        assertThat(service.sendMessage(request).message()).isEqualTo("Recovered answer");
        assertThat(service.sendMessage(request).origin()).isEqualTo("model");
        assertThat(service.sendMessage(request).incidentReason()).isEqualTo("codigo_oculto");
        verify(client, times(2)).sendMessage(any(), org.mockito.ArgumentMatchers.eq(request.upstreamKey()));
        assertThat(aiEvents.eventsOf(request.sessionId())).extracting(event -> event.type())
                .containsExactly("AI_REQUEST", "AI_RESPONSE");
        assertThat(transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).hasSize(2);
    }

    @Test
    void refusesUncertainRecoveryAfterAttemptClosure() {
        when(client.sendMessage(any(), any(UUID.class))).thenThrow(new TutorResultUncertainException(null));
        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorResultUncertainException.class);
        attempt = attempts.findById(attempt.getId()).orElseThrow();
        attempt.recordSubmission("a".repeat(40));
        attempts.saveAndFlush(attempt);
        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorInteractionNotAllowedException.class);
        verify(client, times(1)).sendMessage(any(), any(UUID.class));
        assertThat(transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).isEmpty();
    }

    @Test
    void persistsUnavailableTransportAndUnexpectedProviderFailures() {
        when(client.sendMessage(any(), any(UUID.class))).thenThrow(new TutorServiceUnavailableException("private"));
        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorServiceUnavailableException.class);
        assertThat(interactions.findById(request.upstreamKey()).orElseThrow().getOutcome())
                .isEqualTo(TutorInteractionOutcome.UNAVAILABLE);
        TutorInteractionRequest next = new TutorInteractionRequest(attempt.getId(), STUDENT, "Next",
                UUID.randomUUID(), request.sessionId(), UUID.randomUUID());
        when(client.sendMessage(any(), any(UUID.class))).thenThrow(new IllegalStateException("private provider body"));
        assertThatThrownBy(() -> service.sendMessage(next)).isInstanceOf(TutorServiceUnavailableException.class);
        assertThat(interactions.findById(next.upstreamKey()).orElseThrow().getOutcome())
                .isEqualTo(TutorInteractionOutcome.ERROR);
        assertThat(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(attempt.getId())).hasSize(2);
    }

    @Test
    void persistsInvalidResponsesAndRejectsContentCollisions() {
        when(client.sendMessage(any(), any(UUID.class))).thenReturn(null);
        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorProviderContractException.class);
        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorProviderContractException.class);
        TutorInteractionRequest changed = new TutorInteractionRequest(attempt.getId(), STUDENT, "Different",
                request.upstreamKey(), request.sessionId(), request.clientRequestId());
        assertThatThrownBy(() -> service.sendMessage(changed)).isInstanceOf(IllegalArgumentException.class);
        assertThat(interactions.findById(request.upstreamKey()).orElseThrow().getOutcome())
                .isEqualTo(TutorInteractionOutcome.INVALID_RESPONSE);
        verify(client, times(1)).sendMessage(any(), any(UUID.class));
    }

    @Test
    void resumesAReservedRequestWithTheFrozenPayloadAndOriginalUpstreamKey() {
        store.reserve(request);
        when(catalog.typeOf(any())).thenReturn(ChallengeType.TIMED_HACKATHON);
        when(client.sendMessage(any(), any(UUID.class))).thenAnswer(invocation -> {
            TutorMessageCommand command = invocation.getArgument(0);
            assertThat(command.riskLevel()).isEqualTo(TutorRiskLevel.HIGH);
            assertThat(command.conversationId()).isNull();
            assertThat((UUID) invocation.getArgument(1)).isEqualTo(request.upstreamKey());
            return new TutorMessage("Safe answer", TutorState.COMPLETED, CONVERSATION);
        });
        service.sendMessage(request);
        assertThat(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(attempt.getId())).hasSize(1);
    }

    @Test
    void refusesANewQuestionWhileAnEarlierReservationIsUnresolved() {
        store.reserve(request);
        TutorInteractionRequest next = new TutorInteractionRequest(attempt.getId(), STUDENT, "Next",
                UUID.randomUUID(), request.sessionId(), UUID.randomUUID());
        assertThatThrownBy(() -> service.sendMessage(next)).isInstanceOf(TutorInteractionNotAllowedException.class);
        verifyNoInteractions(client);
        assertThat(interactions.findById(next.upstreamKey())).isEmpty();
    }

    @Test
    void validatesOwnershipAndLifecycleEvenForAnAlreadyCompletedRequest() {
        when(client.sendMessage(any(), any(UUID.class)))
                .thenReturn(new TutorMessage("Safe answer", TutorState.COMPLETED, CONVERSATION));
        service.sendMessage(request);
        TutorInteractionRequest foreign = new TutorInteractionRequest(attempt.getId(), "another-student", "Help",
                request.upstreamKey(), request.sessionId(), request.clientRequestId());
        assertThatThrownBy(() -> service.sendMessage(foreign)).isInstanceOf(AttemptOwnerMismatchException.class);
        attempt = attempts.findById(attempt.getId()).orElseThrow();
        attempt.recordSubmission("a".repeat(40));
        attempts.save(attempt);
        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorInteractionNotAllowedException.class);
        verify(client, times(1)).sendMessage(any(), any(UUID.class));
    }

    @Test
    void rollsBackTranscriptAndFinalizationTogetherWhileRetainingTheCommittedQuestion() {
        when(client.sendMessage(any(), any(UUID.class)))
                .thenReturn(new TutorMessage("Safe answer", TutorState.COMPLETED, CONVERSATION));
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("Simulated local commit failure");
        }).when(transcriptService).appendExchange(any(), any(), any());
        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(IllegalStateException.class);
        assertThat(interactions.findById(request.upstreamKey()).orElseThrow().getOutcome())
                .isEqualTo(TutorInteractionOutcome.PENDING);
        assertThat(transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).isEmpty();
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getLlmConversationId()).isNull();
        doCallRealMethod().when(transcriptService).appendExchange(any(), any(), any());
        service.sendMessage(request);
        verify(client, times(2)).sendMessage(any(), org.mockito.ArgumentMatchers.eq(request.upstreamKey()));
        assertThat(transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).hasSize(2);
    }

    @Test
    void aConcurrentDifferentQuestionUsesTheConversationEstablishedByTheActiveCall() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        TutorInteractionRequest next = new TutorInteractionRequest(attempt.getId(), STUDENT, "Next",
                UUID.randomUUID(), request.sessionId(), UUID.randomUUID());
        when(client.sendMessage(any(), any(UUID.class))).thenAnswer(invocation -> {
            TutorMessageCommand command = invocation.getArgument(0);
            if (request.upstreamKey().equals(invocation.getArgument(1))) {
                assertThat(command.conversationId()).isNull();
                started.countDown();
                assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            } else {
                assertThat(command.conversationId()).isEqualTo(CONVERSATION);
            }
            return new TutorMessage("Safe answer", TutorState.COMPLETED, CONVERSATION);
        });
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> service.sendMessage(request));
            try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                var second = executor.submit(() -> new TutorMessageService(attempts, store).sendMessage(next));
                release.countDown();
                assertThat(second.get(5, TimeUnit.SECONDS).conversationId()).isEqualTo(CONVERSATION);
                assertThat(first.get(5, TimeUnit.SECONDS).conversationId()).isEqualTo(CONVERSATION);
            } finally {
                release.countDown();
            }
        }
        verify(client, times(1)).sendMessage(any(), org.mockito.ArgumentMatchers.eq(request.upstreamKey()));
        verify(client, times(1)).sendMessage(any(), org.mockito.ArgumentMatchers.eq(next.upstreamKey()));
        assertThat(transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).hasSize(4);
        assertThat(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(attempt.getId())).hasSize(2);
    }

    @Test
    void simultaneousRetriesAcrossOrchestratorsProduceOneCallAndOneExchange() throws Exception {
        String savedSha = "c".repeat(40);
        List<WorkspaceFile> files = List.of(new WorkspaceFile("template/Main.java", "class Main {}"));
        GitProviderPort git = mock(GitProviderPort.class);
        when(gitCourses.findByCohortId(any(), any())).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.LOCAL, "test", "https://git.test")));
        when(gitCourses.findByCohortId(any())).thenReturn(Optional.of(
                new GitCourseConfig(GitProviderType.LOCAL, "test", "https://git.test")));
        when(gitProviders.getProvider(any())).thenReturn(git);
        when(git.commitCode(any(), any(), any())).thenReturn(new CommitResult(savedSha, "main", Instant.now()));
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(client.sendMessage(any(), any(UUID.class))).thenAnswer(invocation -> {
            started.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return new TutorMessage("Safe answer", TutorState.COMPLETED, CONVERSATION);
        });
        try (var executor = Executors.newFixedThreadPool(3)) {
            var first = executor.submit(() -> service.sendMessage(request));
            try {
                assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
                TutorMessageService another = new TutorMessageService(attempts, store);
                var second = executor.submit(() -> another.sendMessage(request));
                var save = executor.submit(() -> workspace.sync(attempt.getId(), STUDENT, files));
                assertThat(save.get(3, TimeUnit.SECONDS).commitSha()).isEqualTo(savedSha);
                assertThat(first.isDone()).isFalse();
                release.countDown();
                assertThat(second.get(5, TimeUnit.SECONDS)).isEqualTo(first.get(5, TimeUnit.SECONDS));
            } finally {
                release.countDown();
            }
        }
        verify(client, times(1)).sendMessage(any(), any(UUID.class));
        assertThat(transcripts.findAllByAttemptIdOrderByPositionAsc(attempt.getId())).hasSize(2);
        assertThat(interactions.findAllByContextAttemptIdOrderByCreatedAtAsc(attempt.getId())).hasSize(1);
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getHeadSha()).isEqualTo(savedSha);
        assertThat(attempts.findById(attempt.getId()).orElseThrow().getLlmConversationId()).isEqualTo(CONVERSATION);
    }
}
