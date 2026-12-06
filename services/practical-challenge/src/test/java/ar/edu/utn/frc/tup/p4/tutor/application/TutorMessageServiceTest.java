package ar.edu.utn.frc.tup.p4.tutor.application;

import ar.edu.utn.frc.tup.p4.config.OrganizationAccess;
import ar.edu.utn.frc.tup.p4.entities.AttemptEntity;
import ar.edu.utn.frc.tup.p4.entities.ChallengeTypeEntity;
import ar.edu.utn.frc.tup.p4.entities.PracticalChallengeEntity;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import ar.edu.utn.frc.tup.p4.exceptions.AttemptNotFoundException;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorAiEventSink;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorDocumentSelection;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionOutcome;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorInteractionRequest;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterial;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMaterialsQuery;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorChallengeContext;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorRiskLevel;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionEntity;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.TutorInteractionRepository;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDisabledException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorDocumentSelectionInvalidException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorInteractionNotAllowedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorProviderContractException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorServiceUnavailableException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorSessionNotInitializedException;
import ar.edu.utn.frc.tup.p4.tutor.domain.exception.TutorUsageLimitReachedException;
import ar.edu.utn.frc.tup.p4.workspace.domain.exception.AttemptOwnerMismatchException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import jakarta.persistence.EntityManager;
import tools.jackson.databind.node.ObjectNode;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TutorMessageServiceTest {

    private static final String ATTEMPT_ID = "b1e2c3d4-0001-4a00-8000-000000000001";
    private static final String CHALLENGE_ID = "b1e2c3d4-0002-4a00-8000-000000000002";
    private static final String COHORT_ID = "b1e2c3d4-0003-4a00-8000-000000000003";
    private static final String STUDENT_ID = "b1e2c3d4-0004-4a00-8000-000000000004";
    private static final String CONVERSATION_ID = "b1e2c3d4-0005-4a00-8000-000000000005";
    private static final UUID SESSION_ID = UUID.fromString("b1e2c3d4-0006-4a00-8000-000000000006");

    private AttemptJpaRepository repository;
    private TutorMessageClient client;
    private TutorTranscriptService transcriptService;
    private PracticalChallengeCatalog challengeCatalog;
    private Map<UUID, TutorInteractionEntity> records;
    private RecordingSink sink;
    private TutorChallengeContextBuilder contextBuilder;
    private TutorMessageService service;

    @BeforeEach
    void setUp() {
        repository = mock(AttemptJpaRepository.class);
        client = mock(TutorMessageClient.class);
        transcriptService = mock(TutorTranscriptService.class);
        challengeCatalog = mock(PracticalChallengeCatalog.class);
        when(challengeCatalog.typeOf(any())).thenReturn(ChallengeType.BUG_HUNTING);
        TutorInteractionRepository interactions = mock(TutorInteractionRepository.class);
        records = new HashMap<>();
        when(interactions.findById(any())).thenAnswer(invocation ->
                Optional.ofNullable(records.get(invocation.getArgument(0))));
        when(interactions.findByIdForUpdate(any())).thenAnswer(invocation ->
                Optional.ofNullable(records.get(invocation.getArgument(0))));
        when(repository.findByIdWithChallenge(any())).thenAnswer(invocation ->
                repository.findByIdWithChallengeForUpdate(invocation.getArgument(0)));
        when(repository.findByIdForUpdate(any())).thenAnswer(invocation ->
                repository.findByIdWithChallengeForUpdate(invocation.getArgument(0)));
        when(interactions.saveAndFlush(any())).thenAnswer(invocation -> {
            TutorInteractionEntity record = invocation.getArgument(0);
            records.put(record.getId(), record);
            return record;
        });
        when(interactions.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        TutorReferenceSolutionResolver references = mock(TutorReferenceSolutionResolver.class);
        when(references.resolve(any())).thenAnswer(invocation -> invocation.getArgument(0));
        sink = new RecordingSink();
        contextBuilder = mock(TutorChallengeContextBuilder.class);
        OrganizationAccess organizationAccess = mock(OrganizationAccess.class);
        when(organizationAccess.missingResource(any())).thenAnswer(invocation -> invocation.getArgument(0));
        service = new TutorMessageService(repository, new TutorInteractionStore(repository, interactions,
                challengeCatalog, client, transcriptService, references, new TutorAiEvidenceRecorder(sink),
                Clock.systemUTC(), mock(EntityManager.class), organizationAccess, hintLadder(),
                contextBuilder));
    }

    @Test
    void firstMessageOpensConversationAndPersistsExchange() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        TutorMessage expected = new TutorMessage("Think about the base case.",
                TutorState.COMPLETED, CONVERSATION_ID);
        when(client.sendMessage(any(), any(java.util.UUID.class))).thenReturn(expected);

        TutorMessage result = service.sendMessage(ATTEMPT_ID, STUDENT_ID, "  How do I start?  ");

        assertThat(result).isEqualTo(expected);
        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(client).sendMessage(command.capture(), any(java.util.UUID.class));
        assertThat(command.getValue().attemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(command.getValue().challengeId()).isEqualTo(CHALLENGE_ID);
        assertThat(command.getValue().courseCohortId()).isEqualTo(COHORT_ID);
        assertThat(command.getValue().learnerId()).isEqualTo(STUDENT_ID);
        assertThat(command.getValue().modality()).isEqualTo(ChallengeType.BUG_HUNTING);
        assertThat(command.getValue().content()).isEqualTo("How do I start?");
        assertThat(command.getValue().conversationId()).isNull();
        assertThat(command.getValue().acceptLanguage()).isNull();
        verify(transcriptService).appendExchange(ATTEMPT_ID, "How do I start?", expected);
    }

    @Test
    void forwardsTheExerciseContextAndEvidencesTheCodeAsPathAndHashOnly() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        var code = new TutorChallengeContext.CodeFile("src/Calc.java", "int sum(int a, int b) { return 0; }");
        var context = new TutorChallengeContext("Implement sum.", "Java", List.of(code));
        when(contextBuilder.build(any(), any(), any())).thenReturn(context);
        when(client.sendMessage(any(), any(UUID.class))).thenReturn(
                new TutorMessage("Think about what sum receives.", TutorState.COMPLETED, CONVERSATION_ID));
        var request = new TutorInteractionRequest(ATTEMPT_ID, STUDENT_ID, "How do I start?", UUID.randomUUID(),
                SESSION_ID, UUID.randomUUID(), null, null, List.of(code));

        service.sendMessage(request);

        var payload = sink.events.get(0).payload();
        assertThat(payload.get("contextFiles").get(0).get("path").asString()).isEqualTo("src/Calc.java");
        assertThat(payload.get("contextFiles").get(0).toString()).doesNotContain("return 0");
        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(client).sendMessage(command.capture(), any(UUID.class));
        assertThat(command.getValue().challengeContext()).isEqualTo(context);
    }

    @Test
    void forwardsLanguagePreferenceWhenSpecified() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        TutorMessage expected = new TutorMessage("Think about the base case.",
                TutorState.COMPLETED, CONVERSATION_ID);
        when(client.sendMessage(any(), any(UUID.class))).thenReturn(expected);

        TutorMessage result = service.sendMessage(ATTEMPT_ID, STUDENT_ID, "How do I start?", "en");

        assertThat(result).isEqualTo(expected);
        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(client).sendMessage(command.capture(), any(UUID.class));
        assertThat(command.getValue().acceptLanguage()).isEqualTo("en");
    }

    @ParameterizedTest
    @CsvSource({
        "CODE_COMPLETION,HIGH",
        "BUG_HUNTING,HIGH",
        "ALGORITHMS_WITH_AUTOMATIC_TESTS,MEDIUM",
        "REFACTORING,MEDIUM",
        "ARCHITECTURE_AND_MICROSERVICES_MODELING,MEDIUM",
        "TIMED_HACKATHON,MEDIUM",
        "VIRTUAL_PEER_CODE_REVIEW,LOW"
    })
    void associatesChallengeModalityWithTutorRisk(ChallengeType modality, TutorRiskLevel risk) {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(challengeCatalog.typeOf(any())).thenReturn(modality);
        when(client.sendMessage(any(), any(java.util.UUID.class))).thenReturn(
                new TutorMessage("Consider the constraints.", TutorState.COMPLETED, CONVERSATION_ID));

        service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question");

        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(client).sendMessage(command.capture(), any(java.util.UUID.class));
        assertThat(command.getValue().modality()).isEqualTo(modality);
        assertThat(command.getValue().riskLevel()).isEqualTo(risk);
    }

    @Test
    void rejectsMissingModalityBeforeCallingTutor() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(challengeCatalog.typeOf(any())).thenReturn(null);

        assertThatThrownBy(() -> service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Challenge modality is required to determine tutor risk");
        verifyNoInteractions(client, transcriptService);
    }

    @Test
    void subsequentMessageReusesConversation() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(CONVERSATION_ID, null, STUDENT_ID)));
        when(client.sendMessage(any(), any(java.util.UUID.class))).thenReturn(
                new TutorMessage("Next question", TutorState.COMPLETED, CONVERSATION_ID));

        service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question");

        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(client).sendMessage(command.capture(), any(java.util.UUID.class));
        assertThat(command.getValue().conversationId()).isEqualTo(CONVERSATION_ID);
    }

    @Test
    void rejectsUnknownOrForeignAttempt() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question"))
                .isInstanceOf(AttemptNotFoundException.class);

        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, "another-student")));
        assertThatThrownBy(() -> service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question"))
                .isInstanceOf(AttemptOwnerMismatchException.class);
        verifyNoInteractions(client);
    }

    @Test
    void aDisabledAttemptIsRejectedBeforeTheProviderAndLeavesNoReservation() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID, false)));

        assertThatThrownBy(() -> service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question"))
                .isInstanceOf(TutorDisabledException.class);

        verifyNoInteractions(client, transcriptService);
        assertThat(records).isEmpty();
        assertThat(sink.events).isEmpty();
    }

    @Test
    void rejectsSubmittedAttempt() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID)).thenReturn(Optional.of(
                attempt(null, Instant.parse("2026-09-24T12:00:00Z"), STUDENT_ID)));

        assertThatThrownBy(() -> service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question"))
                .isInstanceOf(TutorInteractionNotAllowedException.class);
        verifyNoInteractions(client);
    }

    @Test
    void rejectsChangedConversationResponse() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(CONVERSATION_ID, null, STUDENT_ID)));
        when(client.sendMessage(any(), any(java.util.UUID.class))).thenReturn(new TutorMessage("Answer", TutorState.COMPLETED,
                "a1e2c3d4-0005-4a00-8000-000000000099"));

        assertThatThrownBy(() -> service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question"))
                .isInstanceOf(TutorProviderContractException.class)
                .hasMessageContaining("invalid message");
    }

    @Test
    void postSessionDoesNotInventAProviderSession() {
        when(repository.findByIdWithChallenge(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));

        assertThatThrownBy(() -> service.createOrGetSession(ATTEMPT_ID, STUDENT_ID))
                .isInstanceOf(TutorSessionNotInitializedException.class);
        verifyNoInteractions(client);
    }

    @Test
    void getSessionReturnsEstablishedConversation() {
        when(repository.findByIdWithChallenge(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(CONVERSATION_ID, null, STUDENT_ID)));

        var response = service.getSession(ATTEMPT_ID, STUDENT_ID);

        assertThat(response.attemptId()).isEqualTo(ATTEMPT_ID);
        assertThat(response.sessionId()).isEqualTo(CONVERSATION_ID);
    }

    @Test
    void recordsTheRequestBeforeCallingAndTheResponseAfterCompleting() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        TutorMessage expected = new TutorMessage("Think about the base case.",
                TutorState.COMPLETED, CONVERSATION_ID);
        when(client.sendMessage(any(), any(java.util.UUID.class))).thenAnswer(invocation -> {
            assertThat(sink.events).extracting(AiEvent::type).containsExactly("AI_REQUEST");
            return expected;
        });
        TutorInteractionRequest request = assessmentRequest("How do I start?");

        assertThat(service.sendMessage(request)).isEqualTo(expected);

        assertThat(sink.events).hasSize(2);
        AiEvent requestEvent = sink.events.get(0);
        assertThat(requestEvent.type()).isEqualTo("AI_REQUEST");
        assertThat(requestEvent.sessionId()).isEqualTo(SESSION_ID);
        assertThat(requestEvent.payload().get("interactionKey").asString())
                .isEqualTo(request.upstreamKey().toString());
        assertThat(requestEvent.payload().get("message").asString()).isEqualTo("How do I start?");
        assertThat(requestEvent.payload().get("clientRequestId").asString())
                .isEqualTo(request.clientRequestId().toString());
        AiEvent responseEvent = sink.events.get(1);
        assertThat(responseEvent.type()).isEqualTo("AI_RESPONSE");
        assertThat(responseEvent.payload().get("interactionKey").asString())
                .isEqualTo(request.upstreamKey().toString());
        assertThat(responseEvent.payload().get("state").asString()).isEqualTo("completed");
        assertThat(responseEvent.payload().get("message").asString()).isEqualTo("Think about the base case.");
        assertThat(responseEvent.payload().get("conversationId").asString()).isEqualTo(CONVERSATION_ID);
        assertThat(responseEvent.payload().has("latencyMs")).isTrue();
    }

    @Test
    void recordsTheTokensTheProviderReportedInTheResponseEvent() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(client.sendMessage(any(), any(java.util.UUID.class))).thenReturn(
                new TutorMessage("Think about the base case.", TutorState.COMPLETED, CONVERSATION_ID, "model", null,
                        new TutorMessage.Usage(812L, 64L)));

        service.sendMessage(assessmentRequest("How do I start?"));

        var payload = sink.events.get(1).payload();
        assertThat(sink.events.get(1).type()).isEqualTo("AI_RESPONSE");
        assertThat(payload.get("promptTokens").asLong()).isEqualTo(812L);
        assertThat(payload.get("completionTokens").asLong()).isEqualTo(64L);
    }

    @ParameterizedTest
    @EnumSource(TutorState.class)
    void recordsEveryProviderStateAsItsWireValue(TutorState state) {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(client.sendMessage(any(), any(java.util.UUID.class))).thenReturn(
                new TutorMessage("Safe tutor notice", state, CONVERSATION_ID));

        service.sendMessage(assessmentRequest("Question"));

        assertThat(sink.events.get(1).payload().get("state").asString()).isEqualTo(state.toWire());
    }

    @Test
    void refusesTheProviderWhenTheRequestEvidenceCannotBeStored() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        sink.failOn("AI_REQUEST");
        TutorInteractionRequest request = assessmentRequest("Question");

        assertThatThrownBy(() -> service.sendMessage(request))
                .isInstanceOf(TutorServiceUnavailableException.class);

        verifyNoInteractions(client);
        assertThat(sink.events).isEmpty();
        assertThat(records.get(request.upstreamKey()).getOutcome()).isEqualTo(TutorInteractionOutcome.ERROR);
    }

    @Test
    void recordsAQuotaRejectionAsLimit() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(client.sendMessage(any(), any(java.util.UUID.class)))
                .thenThrow(new TutorUsageLimitReachedException("30", null));
        TutorInteractionRequest request = assessmentRequest("Question");

        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorUsageLimitReachedException.class);

        assertThat(sink.events).extracting(AiEvent::type).containsExactly("AI_REQUEST", "AI_REJECTED");
        assertThat(sink.events.get(1).payload().get("reasonCode").asString()).isEqualTo("LIMIT");
        assertThat(records.get(request.upstreamKey()).getOutcome()).isEqualTo(TutorInteractionOutcome.QUOTA_REJECTED);
    }

    @Test
    void recordsAnUpstreamFailureAsUpstreamError() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(client.sendMessage(any(), any(java.util.UUID.class)))
                .thenThrow(new TutorServiceUnavailableException("private"));
        TutorInteractionRequest request = assessmentRequest("Question");

        assertThatThrownBy(() -> service.sendMessage(request)).isInstanceOf(TutorServiceUnavailableException.class);

        assertThat(sink.events).extracting(AiEvent::type).containsExactly("AI_REQUEST", "AI_REJECTED");
        assertThat(sink.events.get(1).payload().get("reasonCode").asString()).isEqualTo("UPSTREAM_ERROR");
        assertThat(records.get(request.upstreamKey()).getOutcome()).isEqualTo(TutorInteractionOutcome.UNAVAILABLE);
    }

    @Test
    void keepsTheAnswerWhenTheOutcomeEvidenceCannotBeStored() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        TutorMessage expected = new TutorMessage("Think about the base case.", TutorState.COMPLETED, CONVERSATION_ID);
        when(client.sendMessage(any(), any(java.util.UUID.class))).thenReturn(expected);
        sink.failOn("AI_RESPONSE");
        TutorInteractionRequest request = assessmentRequest("Question");

        assertThat(service.sendMessage(request)).isEqualTo(expected);

        assertThat(sink.events).extracting(AiEvent::type).containsExactly("AI_REQUEST");
        assertThat(records.get(request.upstreamKey()).getOutcome()).isEqualTo(TutorInteractionOutcome.COMPLETED);
    }

    @Test
    void recordsNothingForLegacyRequestsWithoutAnAssessmentSession() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(client.sendMessage(any(), any(java.util.UUID.class))).thenReturn(
                new TutorMessage("Answer", TutorState.COMPLETED, CONVERSATION_ID));

        service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question");

        assertThat(sink.events).isEmpty();
    }

    @Test
    void sendsTheAttemptSectionAndTheSelectedMaterialTogether() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID, true, ATTEMPT_SECTION)));
        when(client.sendMessage(any(), any(UUID.class))).thenReturn(
                new TutorMessage("Answer", TutorState.COMPLETED, CONVERSATION_ID));

        service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question", "es", List.of("doc-1"));

        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(client).sendMessage(command.capture(), any(UUID.class));
        assertThat(command.getValue().courseSectionId()).isEqualTo(ATTEMPT_SECTION);
        assertThat(command.getValue().documentIds()).containsExactly("doc-1");
        assertThat(command.getValue().toString()).doesNotContain("doc-1");
    }

    @Test
    void sendsTheSelectedMaterialToTheProviderButNeverStoresIt() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(client.sendMessage(any(), any(UUID.class))).thenReturn(
                new TutorMessage("Answer", TutorState.COMPLETED, CONVERSATION_ID));

        service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question", "es", List.of("doc-1", "doc-2"));

        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(client).sendMessage(command.capture(), any(UUID.class));
        assertThat(command.getValue().documentIds()).containsExactly("doc-1", "doc-2");
        assertThat(records.values()).allSatisfy(record ->
                assertThat(record.getContext().command().documentIds()).isNull());
    }

    @Test
    void sendsNoSelectionWhenTheLearnerPickedNoMaterial() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(client.sendMessage(any(), any(UUID.class))).thenReturn(
                new TutorMessage("Answer", TutorState.COMPLETED, CONVERSATION_ID));

        service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question", "es");

        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(client).sendMessage(command.capture(), any(UUID.class));
        assertThat(command.getValue().documentIds()).isNull();
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("invalidSelections")
    void rejectsAnEmptyOversizedOrBlankSelectionBeforeAnyWork(List<String> selection) {
        assertThatThrownBy(() -> service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question", "es", selection))
                .isInstanceOf(TutorDocumentSelectionInvalidException.class);

        verifyNoInteractions(client);
        assertThat(records).isEmpty();
    }

    static java.util.stream.Stream<List<String>> invalidSelections() {
        List<String> tooMany = java.util.stream.IntStream.rangeClosed(0, 100).mapToObj(i -> "doc-" + i).toList();
        List<String> withNull = new ArrayList<>();
        withNull.add(null);
        List<String> tooLong = List.of("d".repeat(TutorDocumentSelection.MAX_DOCUMENT_ID_LENGTH + 1));
        return java.util.stream.Stream.of(List.of(), tooMany, withNull, List.of(" "), tooLong);
    }

    @Test
    void acceptsExactlyOneHundredDocuments() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(client.sendMessage(any(), any(UUID.class))).thenReturn(
                new TutorMessage("Answer", TutorState.COMPLETED, CONVERSATION_ID));
        List<String> hundred = java.util.stream.IntStream.range(0, 100).mapToObj(i -> "doc-" + i).toList();

        service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question", "es", hundred);

        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(client).sendMessage(command.capture(), any(UUID.class));
        assertThat(command.getValue().documentIds()).hasSize(100);
    }

    @Test
    void acceptsADocumentIdAtTheLengthLimit() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(client.sendMessage(any(), any(UUID.class))).thenReturn(
                new TutorMessage("Answer", TutorState.COMPLETED, CONVERSATION_ID));
        String atLimit = "d".repeat(TutorDocumentSelection.MAX_DOCUMENT_ID_LENGTH);

        service.sendMessage(ATTEMPT_ID, STUDENT_ID, "Question", "es", List.of(atLimit));

        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(client).sendMessage(command.capture(), any(UUID.class));
        assertThat(command.getValue().documentIds()).containsExactly(atLimit);
    }

    @Test
    void reportsAProviderRejectedSelectionAndReplaysTheSameControlledError() {
        when(repository.findByIdWithChallengeForUpdate(ATTEMPT_ID))
                .thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(client.sendMessage(any(), any(UUID.class)))
                .thenThrow(new TutorDocumentSelectionInvalidException("none in scope"));
        TutorInteractionRequest request = new TutorInteractionRequest(ATTEMPT_ID, STUDENT_ID, "Question",
                UUID.randomUUID(), null, null, null, List.of("gone"), null);

        assertThatThrownBy(() -> service.sendMessage(request))
                .isInstanceOf(TutorDocumentSelectionInvalidException.class);
        assertThatThrownBy(() -> service.sendMessage(request))
                .isInstanceOf(TutorDocumentSelectionInvalidException.class);

        assertThat(records.values()).extracting(TutorInteractionEntity::getOutcome)
                .containsExactly(TutorInteractionOutcome.SELECTION_INVALID);
    }

    @Test
    void listsTheMaterialOfTheOwnAttemptThroughTheProvider() {
        when(repository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        TutorMaterialsQuery expected = new TutorMaterialsQuery(ATTEMPT_ID, CHALLENGE_ID, COHORT_ID, STUDENT_ID,
                "5a1f4c52-0a4d-4a39-9d38-7a1d9a2f9c11");
        when(client.listMaterials(expected)).thenReturn(List.of(new TutorMaterial("doc-1", "Slides")));

        assertThat(service.listMaterials(ATTEMPT_ID, STUDENT_ID, " 5a1f4c52-0a4d-4a39-9d38-7a1d9a2f9c11 "))
                .containsExactly(new TutorMaterial("doc-1", "Slides"));
    }

    @Test
    void listsMaterialWithoutSectionWhenNoneIsGiven() {
        when(repository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));
        when(client.listMaterials(any())).thenReturn(List.of());

        service.listMaterials(ATTEMPT_ID, STUDENT_ID, " ");

        ArgumentCaptor<TutorMaterialsQuery> query = ArgumentCaptor.forClass(TutorMaterialsQuery.class);
        verify(client).listMaterials(query.capture());
        assertThat(query.getValue().courseSectionId()).isNull();
    }

    @Test
    void listsMaterialOfTheSectionStoredInTheAttemptWhenTheCallerSendsNone() {
        AttemptEntity stored = attempt(null, null, STUDENT_ID, true, ATTEMPT_SECTION);
        when(repository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(stored));
        when(client.listMaterials(any())).thenReturn(List.of());

        service.listMaterials(ATTEMPT_ID, STUDENT_ID, null);

        ArgumentCaptor<TutorMaterialsQuery> query = ArgumentCaptor.forClass(TutorMaterialsQuery.class);
        verify(client).listMaterials(query.capture());
        assertThat(query.getValue().courseSectionId()).isEqualTo(ATTEMPT_SECTION);
    }

    @Test
    void theAttemptSectionPrevailsOverADifferentOneSentByTheCaller() {
        AttemptEntity stored = attempt(null, null, STUDENT_ID, true, ATTEMPT_SECTION);
        when(repository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(stored));
        when(client.listMaterials(any())).thenReturn(List.of());

        service.listMaterials(ATTEMPT_ID, STUDENT_ID, "5a1f4c52-0a4d-4a39-9d38-7a1d9a2f9c11");

        ArgumentCaptor<TutorMaterialsQuery> query = ArgumentCaptor.forClass(TutorMaterialsQuery.class);
        verify(client).listMaterials(query.capture());
        assertThat(query.getValue().courseSectionId()).isEqualTo(ATTEMPT_SECTION);
    }

    @Test
    void rejectsListingMaterialForAnotherStudentOrANonUuidSection() {
        when(repository.findByIdWithChallenge(ATTEMPT_ID)).thenReturn(Optional.of(attempt(null, null, STUDENT_ID)));

        assertThatThrownBy(() -> service.listMaterials(ATTEMPT_ID, "someone-else", null))
                .isInstanceOf(AttemptOwnerMismatchException.class);
        assertThatThrownBy(() -> service.listMaterials(ATTEMPT_ID, STUDENT_ID, "not-a-uuid"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.listMaterials(ATTEMPT_ID, STUDENT_ID, "1-1-1-1-1"))
                .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(client);
    }

    private TutorInteractionRequest assessmentRequest(String content) {
        return new TutorInteractionRequest(ATTEMPT_ID, STUDENT_ID, content, UUID.randomUUID(),
                SESSION_ID, UUID.randomUUID());
    }

    /** A fake attested record that can be told to fail one event type. */
    private static final class RecordingSink implements TutorAiEventSink {

        private final List<AiEvent> events = new ArrayList<>();
        private final Set<String> failingTypes = new HashSet<>();

        void failOn(String type) {
            failingTypes.add(type);
        }

        @Override
        public void append(UUID sessionId, String type, ObjectNode payload) {
            if (failingTypes.contains(type)) {
                throw new IllegalStateException("The event store is not available");
            }
            events.add(new AiEvent(sessionId, type, payload));
        }
    }

    private record AiEvent(UUID sessionId, String type, ObjectNode payload) {
    }

    private static final String ATTEMPT_SECTION = "0b6c1f0e-3a8a-4e0f-9a57-0a1c2b3d4e5f";

    private AttemptEntity attempt(String conversationId, Instant submittedAt, String studentId) {
        return attempt(conversationId, submittedAt, studentId, true);
    }

    private AttemptEntity attempt(String conversationId, Instant submittedAt, String studentId, boolean llmAllowed) {
        return attempt(conversationId, submittedAt, studentId, llmAllowed, null);
    }

    private AttemptEntity attempt(String conversationId, Instant submittedAt, String studentId, boolean llmAllowed,
            String courseSectionId) {
        ChallengeTypeEntity challengeType = ChallengeTypeEntity.builder().id("type-1").build();
        PracticalChallengeEntity challenge = PracticalChallengeEntity.builder()
                .id(CHALLENGE_ID)
                .challengeType(challengeType)
                .statement("Add two numbers.")
                .build();
        return AttemptEntity.builder()
                .id(ATTEMPT_ID)
                .practicalChallenge(challenge)
                .studentId(studentId)
                .courseCohortId(COHORT_ID)
                .llmConversationId(conversationId)
                .submissionDatetime(submittedAt)
                .llmAllowed(llmAllowed)
                .courseSectionId(courseSectionId)
                .build();
    }

    private static TutorHintLadder hintLadder() {
        TutorHintLadder ladder = mock(TutorHintLadder.class);
        when(ladder.decide(any(), any())).thenReturn(new TutorHintLadder.Decision(1, 0, false));
        return ladder;
    }
}
