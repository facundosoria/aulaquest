package ar.edu.utn.frc.tup.p4.tutor.web;

import ar.edu.utn.frc.tup.p4.assessment.session.application.PairingCodeService;
import ar.edu.utn.frc.tup.p4.assessment.session.infrastructure.ConsentCatalog;
import ar.edu.utn.frc.tup.p4.repositories.AttemptJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ChallengeTypeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.LanguageJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.PracticalChallengeJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ProfileJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.AttemptTemplateBindingJpaRepository;
import ar.edu.utn.frc.tup.p4.repositories.ReferenceSolutionJpaRepository;
import ar.edu.utn.frc.tup.p4.entities.AttemptTemplateBindingEntity;
import ar.edu.utn.frc.tup.p4.entities.ReferenceSolutionEntity;
import ar.edu.utn.frc.tup.p4.support.AttemptFixture;
import ar.edu.utn.frc.tup.p4.support.SessionTestClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageClient;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessageCommand;
import ar.edu.utn.frc.tup.p4.services.PracticalChallengeCatalog;
import ar.edu.utn.frc.tup.p4.enums.ChallengeType;
import org.mockito.ArgumentCaptor;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorMessage;
import ar.edu.utn.frc.tup.p4.tutor.domain.TutorState;
import ar.edu.utn.frc.tup.p4.tutor.infrastructure.mock.InMemoryTutorAiEventSink;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.time.Instant;
import java.util.UUID;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.assessment.mock.enabled=true", "app.assessment.pairing-pepper-ref=inline:test",
        "spring.datasource.url=jdbc:h2:mem:tutor-assessment;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class AssessmentTutorIntegrationTest {
    private static final String STUDENT = "b5d151f1-9f08-45fd-b067-3bb163021b10";
    @Autowired private MockMvc mvc;
    @Autowired private PairingCodeService codes;
    @Autowired private ConsentCatalog consent;
    @Autowired private AttemptJpaRepository attempts;
    @Autowired private PracticalChallengeJpaRepository challenges;
    @Autowired private ChallengeTypeJpaRepository types;
    @Autowired private ProfileJpaRepository profiles;
    @Autowired private LanguageJpaRepository languages;
    @Autowired private AttemptTemplateBindingJpaRepository bindings;
    @Autowired private ReferenceSolutionJpaRepository references;
    @MockitoBean private TutorMessageClient messages;
    @MockitoBean private PracticalChallengeCatalog catalog;
    @Autowired private InMemoryTutorAiEventSink aiEvents;
    private SessionTestClient.Paired paired;
    private String attemptId;

    @BeforeEach
    void pairsARealAssessmentSession() throws Exception {
        var attempt = new AttemptFixture(languages, profiles, types, challenges, attempts).createAttempt(STUDENT);
        attemptId = attempt.getId();
        paired = new SessionTestClient(mvc, codes, consent, Instant::now).pair(attempt);
        when(catalog.typeOf(any())).thenReturn(ChallengeType.BUG_HUNTING);
        when(messages.sendMessage(any(TutorMessageCommand.class), any(UUID.class)))
                .thenReturn(new TutorMessage("Try a small example", TutorState.COMPLETED, UUID.randomUUID().toString()));
    }

    private String path(String sessionId) {
        return "/api/practical-challenge/assessment/sessions/" + sessionId + "/ai/messages";
    }

    @Test
    void sendsTrustedIdentityWithoutRequiringAWebUserToken() throws Exception {
        mvc.perform(post(path(paired.sessionId())).header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", (paired.attemptId()))
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"Help\",\"client_request_id\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("completed"))
                .andExpect(jsonPath("$.conversation_id").isString());
        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(messages).sendMessage(command.capture(), any(UUID.class));
        org.assertj.core.api.Assertions.assertThat(command.getValue().attemptId()).isEqualTo(attemptId);
        org.assertj.core.api.Assertions.assertThat(command.getValue().learnerId()).isEqualTo(STUDENT);
    }

    @Test
    void recordsTheRequestAndTheResponseAsAttestedAiEvents() throws Exception {
        String clientRequestId = UUID.randomUUID().toString();
        mvc.perform(post(path(paired.sessionId())).header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", (paired.attemptId()))
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"Help\",\"client_request_id\":\"" + clientRequestId + "\"}"))
                .andExpect(status().isOk());

        var events = aiEvents.eventsOf(UUID.fromString(paired.sessionId()));
        org.assertj.core.api.Assertions.assertThat(events)
                .extracting(InMemoryTutorAiEventSink.RecordedEvent::type)
                .containsExactly("AI_REQUEST", "AI_RESPONSE");
        org.assertj.core.api.Assertions.assertThat(events.get(0).payload().get("clientRequestId").asString())
                .isEqualTo(clientRequestId);
        org.assertj.core.api.Assertions.assertThat(events.get(0).payload().get("message").asString())
                .isEqualTo("Help");
        org.assertj.core.api.Assertions.assertThat(events.get(1).payload().get("state").asString())
                .isEqualTo("completed");
        org.assertj.core.api.Assertions.assertThat(events.get(1).payload().has("latencyMs")).isTrue();
    }

    @Test
    void desktopCannotOverrideTheBoundReferenceAndReplaysWithoutAnotherProviderCall() throws Exception {
        var attempt = attempts.findByIdWithChallenge(attemptId).orElseThrow();
        var reference = references.saveAndFlush(ReferenceSolutionEntity.builder().id(UUID.randomUUID())
                .challengeId(attempt.getPracticalChallenge().getId()).revisionNumber(1)
                .content("Private desktop tutor reference").contentHash("reference-hash")
                .templateCommitSha("abc123").statementHash("statement-hash")
                .createdBy("teacher").createdAt(Instant.now()).build());
        bindings.saveAndFlush(AttemptTemplateBindingEntity.builder().attemptId(attemptId)
                .templateRepository("https://github.com/org/challenge").templateCommitSha("abc123")
                .workspaceCommitSha("workspace").treeSha("tree").statementHash("statement-hash")
                .referenceRevisionId(reference.getId()).verifiedAt(Instant.now()).build());
        String body = """
                {"content":"Help","client_request_id":"%s","expected_solution":"Client override"}
                """.formatted(UUID.randomUUID());
        for (int call = 0; call < 2; call++) {
            var response = mvc.perform(post(path(paired.sessionId())).header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", (paired.attemptId()))
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                    .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.expected_solution").doesNotExist()).andReturn();
            org.assertj.core.api.Assertions.assertThat(response.getResponse().getContentAsString())
                    .doesNotContain(reference.getContent());
        }
        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(messages).sendMessage(command.capture(), any(UUID.class));
        org.assertj.core.api.Assertions.assertThat(command.getValue().expectedSolution()).isEqualTo(reference.getContent());
    }

    @Test
    void serverOwnedReferenceFailuresRemainGenericOnDesktopAndDurableReplay() throws Exception {
        var attempt = attempts.findByIdWithChallenge(attemptId).orElseThrow();
        var foreign = new AttemptFixture(languages, profiles, types, challenges, attempts).createAttempt(STUDENT);
        var reference = references.saveAndFlush(ReferenceSolutionEntity.builder().id(UUID.randomUUID())
                .challengeId(foreign.getPracticalChallenge().getId()).revisionNumber(1)
                .content("Private reference diagnosis").contentHash("reference-hash")
                .templateCommitSha("abc123").statementHash("statement-hash")
                .createdBy("teacher").createdAt(Instant.now()).build());
        bindings.saveAndFlush(AttemptTemplateBindingEntity.builder().attemptId(attempt.getId())
                .templateRepository("https://github.com/org/challenge").templateCommitSha("abc123")
                .workspaceCommitSha("workspace").treeSha("tree").statementHash("statement-hash")
                .referenceRevisionId(reference.getId()).verifiedAt(Instant.now()).build());
        String body = "{\"content\":\"Help\",\"client_request_id\":\"" + UUID.randomUUID() + "\"}";
        for (int call = 0; call < 2; call++) {
            var response = mvc.perform(post(path(paired.sessionId())).header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", (paired.attemptId()))
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                    .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.type").value("https://tpi.utn.frc/errors/tutor-server-error"))
                    .andExpect(jsonPath("$.message").value(
                            "The tutor could not respond due to a server error. Please try again later."))
                    .andReturn();
            org.assertj.core.api.Assertions.assertThat(response.getResponse().getContentAsString())
                    .doesNotContain(reference.getContent(), reference.getId().toString(), "CHALLENGE_MISMATCH");
        }
        verifyNoInteractions(messages);
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder authorized(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder) {
        return builder.header("X-Principal-Type", "assessment").header("X-Attempt-Id", paired.attemptId())
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                .header("X-Assessment-Contract", "1.0");
    }

    @Test
    void theTurnReachesTheTutorWithTheExerciseContext() throws Exception {
        String body = "{\"content\":\"How do I start?\",\"client_request_id\":\"" + UUID.randomUUID() + "\"}";

        mvc.perform(authorized(post(path(paired.sessionId()))).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hint").doesNotExist());

        ArgumentCaptor<TutorMessageCommand> command = ArgumentCaptor.forClass(TutorMessageCommand.class);
        verify(messages).sendMessage(command.capture(), any(UUID.class));
        org.assertj.core.api.Assertions.assertThat(command.getValue().challengeContext().statement()).isNotBlank();
    }

    @Test
    void rejectsTooManyAttachedFiles() throws Exception {
        String id = "\"client_request_id\":\"" + UUID.randomUUID() + "\"";
        String file = "{\"path\":\"A.java\",\"content\":\"x\"}";
        mvc.perform(authorized(post(path(paired.sessionId()))).contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"Help\"," + id + ",\"code_context\":[" + String.join(",",
                        java.util.Collections.nCopies(5, file)) + "]}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(messages);
    }

    @Test
    void rejectsMissingTokenAndAnotherSession() throws Exception {
        mvc.perform(post(path(paired.sessionId()))).andExpect(status().isUnauthorized());
        mvc.perform(post(path(UUID.randomUUID().toString())).header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", (paired.attemptId()))
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                .header("X-Assessment-Contract", "1.0")).andExpect(status().isForbidden());
    }

    @Test
    void rejectsInvalidQuestionBeforeCallingTheTutor() throws Exception {
        mvc.perform(post(path(paired.sessionId())).header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", (paired.attemptId()))
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"\",\"client_request_id\":\"" + UUID.randomUUID() + "\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsReusedRequestIdWithDifferentContentAsProblemDetails() throws Exception {
        UUID requestId = UUID.randomUUID();
        mvc.perform(post(path(paired.sessionId())).header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", (paired.attemptId()))
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"Help\",\"client_request_id\":\"" + requestId + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(post(path(paired.sessionId())).header("X-Principal-Type", "assessment")
                .header("X-Attempt-Id", (paired.attemptId()))
                .header("X-Assessment-Scopes", "assessment.ingest,assessment.git,assessment.ai,assessment.submit")
                .header("X-Assessment-Contract", "1.0").contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"Another question\",\"client_request_id\":\"" + requestId + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"))
                .andExpect(jsonPath("$.message").value("The request is not valid"));
    }
}
