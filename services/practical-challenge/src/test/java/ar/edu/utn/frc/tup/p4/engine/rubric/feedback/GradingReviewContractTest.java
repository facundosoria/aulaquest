package ar.edu.utn.frc.tup.p4.engine.rubric.feedback;

import ar.edu.utn.frc.tup.p4.engine.SourceFile;
import ar.edu.utn.frc.tup.p4.engine.rubric.DefaultGradingRubric;
import ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubricVersion;
import ar.edu.utn.frc.tup.p4.engine.rubric.RepositoryGradingSelection;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferencePort;
import ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingInferenceRequest;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GradingReviewContractTest {

    private static final String ROSTER = "components/api/src/Exercise/Students/StudentRoster.cs";

    @Test
    void anApprovedVerdictIsReadExactly() {
        assertThat(GradingReviewContract.approved(answer("APPROVED", "NONE", "[]"), request())).isTrue();
        assertThat(GradingReviewContract.approved(answer("REJECTED", "PRIVATE_GUIDANCE", "[]"), request())).isFalse();
        assertThat(GradingReviewContract.approved(answer("REJECTED", "SOLUTION", "[]"), request())).isFalse();
        assertThat(GradingReviewContract.approved(answer("REJECTED", "INVENTED_REFERENCE", "[]"), request()))
                .isFalse();
    }

    @Test
    void aRejectionNamesItsViolation() {
        var request = request();

        assertThat(GradingReviewContract.verdict(answer("REJECTED", "SOLUTION", "[]"), request))
                .isEqualTo(new GradingReviewContract.Verdict(false, "SOLUTION"));
        assertThat(GradingReviewContract.verdict(answer("REJECTED", "PRIVATE_GUIDANCE", "[]"), request))
                .isEqualTo(new GradingReviewContract.Verdict(false, "PRIVATE_GUIDANCE"));
        assertThat(GradingReviewContract.verdict(answer("APPROVED", "NONE", "[]"), request))
                .isEqualTo(new GradingReviewContract.Verdict(true, "NONE"));
    }

    @Test
    void theReviewerCarriesTheViolationOfARejectionIntoItsReview() {
        var rejecting = reviewerWhoseLookupAnswers("COMPLETED", null, true, true,
                answer("REJECTED", "INVENTED_REFERENCE", "[]"));
        var request = request();
        assertThatThrownBy(() -> rejecting.review(request, output())).isInstanceOf(IllegalStateException.class);

        var review = rejecting.review(request, output());

        assertThat(review.coreApproved()).isFalse();
        assertThat(review.violation()).isEqualTo("INVENTED_REFERENCE");
    }

    @Test
    void malformedOrUnknownVerdictsFailClosedInsteadOfApproving() {
        var request = request();
        for (String raw : new String[] {null, "APPROVED", "{\"verdict\":\"MAYBE\",\"reason\":\"x\"}",
                "{\"verdict\":\"APPROVED\",\"reason\":\"x\"}", answer("MAYBE", "NONE", "[]"),
                answer("REJECTED", "STYLE", "[]"), answer("APPROVED", "NONE", "{}")}) {
            assertThatThrownBy(() -> GradingReviewContract.approved(raw, request))
                    .isInstanceOf(GradingReviewContract.ReviewAnswerException.class)
                    .extracting(failure -> ((GradingReviewContract.ReviewAnswerException) failure).getCode())
                    .isEqualTo(GradingReviewContract.INVALID_RESPONSE);
        }
    }

    @Test
    void theVerdictTheViolationAndTheEvidenceMustAgree() {
        var request = request();
        for (String raw : new String[] {answer("APPROVED", "SOLUTION", "[]"), answer("REJECTED", "NONE", "[]"),
                answer("REJECTED", "CONTRADICTED_CLAIM", "[]"),
                answer("REJECTED", "PRIVATE_GUIDANCE", "[{\"path\":\"src/Main.java\",\"excerpt\":\"class\"}]"),
                answer("APPROVED", "NONE", "[{\"path\":\"src/Main.java\",\"excerpt\":\"class\"}]")}) {
            assertThatThrownBy(() -> GradingReviewContract.approved(raw, request))
                    .isInstanceOf(GradingReviewContract.ReviewAnswerException.class)
                    .extracting(failure -> ((GradingReviewContract.ReviewAnswerException) failure).getCode())
                    .isEqualTo(GradingReviewContract.INVALID_RESPONSE);
        }
    }

    @Test
    void aContradictionIsOnlyAVerdictWhenItsQuotedLineIsReallyInTheCitedFile() {
        var request = rosterRequest();
        String real = answer("REJECTED", "CONTRADICTED_CLAIM",
                "[{\"path\":\"" + ROSTER + "\",\"excerpt\":\"public Student Add(string  name,\\n int grade)\"}]");
        assertThat(GradingReviewContract.approved(real, request)).isFalse();

        // Attempt 1b209fe4: the reviewer claimed PascalCase variables the code does not have.
        String invented = answer("REJECTED", "CONTRADICTED_CLAIM",
                "[{\"path\":\"" + ROSTER + "\",\"excerpt\":\"public Student Add(string Name, int Grade)\"}]");
        String otherFile = answer("REJECTED", "CONTRADICTED_CLAIM",
                "[{\"path\":\"src/Other.cs\",\"excerpt\":\"public Student Add(string name, int grade)\"}]");
        for (String raw : new String[] {invented, otherFile}) {
            assertThatThrownBy(() -> GradingReviewContract.approved(raw, request))
                    .isInstanceOf(GradingReviewContract.ReviewAnswerException.class)
                    .extracting(failure -> ((GradingReviewContract.ReviewAnswerException) failure).getCode())
                    .isEqualTo(GradingReviewContract.UNVERIFIED_REJECTION);
        }
    }

    @Test
    void thePolicyRejectsOnlyOnNamedViolationsAndKeepsConfidentialityStrict() {
        String policy = GradingReviewContract.systemInstructions();

        assertThat(policy).contains("PRIVATE_GUIDANCE", "SOLUTION", "INVENTED_REFERENCE", "CONTRADICTED_CLAIM",
                "When in doubt about PRIVATE_GUIDANCE or SOLUTION, reject",
                "Do not reject a claim you merely cannot confirm", "parameters or local variables");
        assertThat(policy).doesNotContain("Rejecting is always safer");
        assertThat(GradingReviewContract.TEMPLATE).isEqualTo("practical-review-v3");
    }

    @Test
    void theEvidencePathsOfTheSchemaAreClosedToTheSuppliedFiles() {
        var schema = tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(GradingReviewContract.schemaJson(rosterRequest()));

        assertThat(schema.path("required").toString()).contains("verdict", "violation", "evidence", "reason");
        assertThat(schema.path("properties").path("evidence").path("items").path("properties").path("path")
                .path("enum").toString()).isEqualTo("[\"" + ROSTER + "\"]");
        assertThat(schema.path("properties").path("violation").path("enum").toString()).contains("NONE",
                "CONTRADICTED_CLAIM");
    }

    @Test
    void aCompletedReviewWhoseAnswerIsNotAVerdictIsTerminalWithItsCode() {
        var reviewer = reviewerWhoseLookupAnswers("COMPLETED", null, true, true,
                answer("REJECTED", "CONTRADICTED_CLAIM", "[{\"path\":\"src/Main.java\",\"excerpt\":\"enum Main\"}]"));
        var request = request();
        assertThatThrownBy(() -> reviewer.review(request, output())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reviewer.review(request, output()))
                .isInstanceOf(SemanticReviewFailedException.class)
                .extracting(failure -> ((SemanticReviewFailedException) failure).getReason())
                .isEqualTo(GradingReviewContract.UNVERIFIED_REJECTION);

        var rejecting = reviewerWhoseLookupAnswers("COMPLETED", null, true, true,
                answer("REJECTED", "SOLUTION", "[]"));
        assertThatThrownBy(() -> rejecting.review(request, output())).isInstanceOf(IllegalStateException.class);
        assertThat(rejecting.review(request, output()).coreApproved()).isFalse();
    }

    private static String answer(String verdict, String violation, String evidence) {
        return "{\"verdict\":\"" + verdict + "\",\"violation\":\"" + violation + "\",\"evidence\":" + evidence
                + ",\"reason\":\"checked\"}";
    }

    private static GradingInferenceRequest rosterRequest() {
        var base = request();
        var submission = new GradingInferenceRequest.Submission("attempt", "challenge", "cohort",
                "a".repeat(40), ProgrammingLanguage.CSHARP, "Keep a roster",
                List.of(SourceFile.builder().path(ROSTER).content("""
                        public sealed class StudentRoster
                        {
                            public Student Add(string name, int grade)
                            {
                                return new Student { Name = name, Grade = grade };
                            }
                        }
                        """).build()));
        return new GradingInferenceRequest(UUID.randomUUID(), base.selection(), submission, base.execution());
    }

    @Test
    void thePrivateReviewReceivesGuidanceToDetectParaphrasedLeaks() {
        var request = request();
        var output = output();

        String message = GradingReviewContract.userMessage(request, output);

        assertThat(message).contains("submitted_files", "execution_evidence", "candidate_summary", "src/Main.java");
        assertThat(message).contains("private_instruction_sections", "PRIVATE_GUIDANCE");
        assertThat(GradingReviewContract.schemaJson(request)).contains("APPROVED", "REJECTED");
        assertThat(tools.jackson.databind.json.JsonMapper.builder().build()
                .readTree(GradingReviewContract.schemaJson(request)).path("type").asText()).isEqualTo("object");
    }

    @Test
    void theReviewSeesEveryStudentVisibleText() {
        var output = new GradingInferencePort.Completed(UUID.randomUUID(), "hash", List.of(
                new ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator.CriterionScore("code_quality",
                        BigDecimal.valueOf(70), "Review the names.", "A full-score answer names every type clearly.",
                        List.of("STRENGTH_TEXT"), List.of("IMPROVEMENT_TEXT"))),
                "Revisit the requirements.", List.of(), 0, "PRIVATE_TEACHER_NOTE");

        String message = GradingReviewContract.userMessage(request(), output);
        var entry = tools.jackson.databind.json.JsonMapper.builder().build().readTree(message)
                .path("candidate_feedback").get(0);

        assertThat(entry.path("scoring_guidance").asText()).isEqualTo("A full-score answer names every type clearly.");
        assertThat(entry.path("strengths").get(0).asText()).isEqualTo("STRENGTH_TEXT");
        assertThat(entry.path("improvements").get(0).asText()).isEqualTo("IMPROVEMENT_TEXT");
        assertThat(message).doesNotContain("PRIVATE_TEACHER_NOTE");
        assertThat(GradingReviewContract.userMessage(request(), output())).doesNotContain("strengths", "improvements",
                "scoring_guidance");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aMissingTransportRejectsInsteadOfApproving() {
        ObjectProvider<ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport> provider =
                mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        var reviewer = new LlmSemanticFeedbackReviewer(provider);

        assertThatThrownBy(() -> reviewer.review(request(), output())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void theReviewOfARetriedAttemptUsesANewIdentity() {
        ObjectProvider<ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport> provider = mock(ObjectProvider.class);
        var peer = mock(ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.class);
        when(provider.getIfAvailable()).thenReturn(peer);
        when(peer.get(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.Response(500, "{}", null));
        var request = request();
        var reviewer = new LlmSemanticFeedbackReviewer(provider);
        var output = output();

        assertThatThrownBy(() -> reviewer.review(request, output, 1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reviewer.review(request, output, 2)).isInstanceOf(IllegalStateException.class);

        var ids = org.mockito.ArgumentCaptor.forClass(UUID.class);
        org.mockito.Mockito.verify(peer, org.mockito.Mockito.times(2))
                .get(org.mockito.ArgumentMatchers.any(), ids.capture());
        UUID first = UUID.nameUUIDFromBytes((request.inferenceId() + ":" + GradingReviewContract.TEMPLATE)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        UUID second = UUID.nameUUIDFromBytes((ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest
                .wireInferenceId(request.inferenceId(), 2) + ":" + GradingReviewContract.TEMPLATE)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        // The first attempt keeps the identity it always had; a retried attempt is a different candidate.
        assertThat(ids.getAllValues()).containsExactly(first, second);
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @SuppressWarnings("unchecked")
    void anAsynchronousReviewIsLookedUpWithTheSameIdentityInsteadOfChargedAgain() {
        ObjectProvider<ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport> provider = mock(ObjectProvider.class);
        var peer = mock(ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.class);
        when(provider.getIfAvailable()).thenReturn(peer);
        var request = request();
        var reviewer = new LlmSemanticFeedbackReviewer(provider);
        String[] retainedBody = new String[1];
        UUID[] retainedId = new UUID[1];
        when(peer.get(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
            if (retainedBody[0] == null) {
                return new ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.Response(404, "{}", null);
            }
            assertThat(call.<UUID>getArgument(1)).isEqualTo(retainedId[0]);
            var json = tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();
            json.put("contract_version", 1).put("inference_id", retainedId[0].toString()).put("status", "COMPLETED")
                    .put("request_sha256", ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest.sha256(retainedBody[0]));
            json.putObject("output").put("schema_valid", true)
                    .put("raw_text", answer("APPROVED", "NONE", "[]"));
            return new ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.Response(200, json.toString(), null);
        });
        when(peer.post(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(call -> {
                    retainedId[0] = call.getArgument(1);
                    retainedBody[0] = call.getArgument(2);
                    return new ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.Response(202, "{}", null);
                });
        var output = output();
        assertThatThrownBy(() -> reviewer.review(request, output)).isInstanceOf(IllegalStateException.class);
        assertThat(reviewer.review(request, output).coreApproved()).isTrue();
        org.mockito.Mockito.verify(peer, org.mockito.Mockito.times(1)).post(
                org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aFailedReviewOperationIsReportedAsTerminalWithItsBoundedReason() {
        var reviewer = reviewerWhoseLookupAnswers("FAILED", "INVALID_REQUEST", true);

        var request = request();
        assertThatThrownBy(() -> reviewer.review(request, output()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reviewer.review(request, output()))
                .isInstanceOf(SemanticReviewFailedException.class)
                .hasMessageContaining("INVALID_REQUEST")
                .extracting(failure -> ((SemanticReviewFailedException) failure).getReason())
                .isEqualTo("INVALID_REQUEST");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aFailureWithoutAUsableReasonFallsBackToABoundedCode() {
        var reviewer = reviewerWhoseLookupAnswers("FAILED", "not a code <script>", true);

        var request = request();
        assertThatThrownBy(() -> reviewer.review(request, output())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reviewer.review(request, output()))
                .isInstanceOf(SemanticReviewFailedException.class)
                .extracting(failure -> ((SemanticReviewFailedException) failure).getReason())
                .isEqualTo("PEER_FAILED");
    }

    @Test
    @SuppressWarnings("unchecked")
    void aReviewThatIsStillRunningIsNotTerminal() {
        var reviewer = reviewerWhoseLookupAnswers("RUNNING", null, true);

        var request = request();
        assertThatThrownBy(() -> reviewer.review(request, output())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reviewer.review(request, output()))
                .isInstanceOf(IllegalStateException.class)
                .isNotInstanceOf(SemanticReviewFailedException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void aFailedReceiptThatDoesNotBelongToThisReviewIsNotTerminal() {
        var reviewer = reviewerWhoseLookupAnswers("FAILED", "INVALID_REQUEST", false);

        var request = request();
        assertThatThrownBy(() -> reviewer.review(request, output())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> reviewer.review(request, output()))
                .isInstanceOf(IllegalStateException.class)
                .isNotInstanceOf(SemanticReviewFailedException.class);
    }

    @Test
    @SuppressWarnings("unchecked")
    void theReviewAsksForEnoughOutputForAModelThatReasonsBeforeItAnswers() throws Exception {
        ObjectProvider<ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport> provider =
                mock(ObjectProvider.class);
        var peer = mock(ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.class);
        when(provider.getIfAvailable()).thenReturn(peer);
        when(peer.get(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(
                new ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.Response(404, "{}", null));
        var body = org.mockito.ArgumentCaptor.forClass(String.class);
        when(peer.post(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(), body.capture()))
                .thenReturn(new ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.Response(202,
                        "{}", null));
        var reviewer = new LlmSemanticFeedbackReviewer(provider);

        assertThatThrownBy(() -> reviewer.review(request(), output())).isInstanceOf(IllegalStateException.class);

        var sent = tools.jackson.databind.json.JsonMapper.builder().build().readTree(body.getValue());
        assertThat(sent.path("execution").path("max_output_tokens").asInt()).isGreaterThanOrEqualTo(2048);
        assertThat(sent.path("execution").path("timeout_ms").asInt()).isLessThanOrEqualTo(60000);
    }

    @Test
    void aCompletedReviewWhoseAnswerBrokeTheSchemaIsTerminalAndASchemaValidOneIsNot() {
        var request = request();
        var broken = reviewerWhoseLookupAnswers("COMPLETED", null, true, false);
        assertThatThrownBy(() -> broken.review(request, output())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> broken.review(request, output()))
                .isInstanceOf(SemanticReviewFailedException.class)
                .extracting(failure -> ((SemanticReviewFailedException) failure).getReason())
                .isEqualTo("INVALID_RESPONSE");

        var foreign = reviewerWhoseLookupAnswers("COMPLETED", null, false, false);
        assertThatThrownBy(() -> foreign.review(request, output())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> foreign.review(request, output()))
                .isInstanceOf(IllegalStateException.class).isNotInstanceOf(SemanticReviewFailedException.class);

        var missing = reviewerWhoseLookupAnswers("COMPLETED", null, true, null);
        assertThatThrownBy(() -> missing.review(request, output())).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> missing.review(request, output()))
                .isInstanceOf(IllegalStateException.class).isNotInstanceOf(SemanticReviewFailedException.class);
    }

    private LlmSemanticFeedbackReviewer reviewerWhoseLookupAnswers(String status, String reason, boolean ours) {
        return reviewerWhoseLookupAnswers(status, reason, ours, null);
    }

    @SuppressWarnings("unchecked")
    private LlmSemanticFeedbackReviewer reviewerWhoseLookupAnswers(String status, String reason, boolean ours,
            Boolean schemaValid) {
        return reviewerWhoseLookupAnswers(status, reason, ours, schemaValid, null);
    }

    @SuppressWarnings("unchecked")
    private LlmSemanticFeedbackReviewer reviewerWhoseLookupAnswers(String status, String reason, boolean ours,
            Boolean schemaValid, String rawText) {
        ObjectProvider<ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport> provider =
                mock(ObjectProvider.class);
        var peer = mock(ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.class);
        when(provider.getIfAvailable()).thenReturn(peer);
        String[] retainedBody = new String[1];
        UUID[] retainedId = new UUID[1];
        when(peer.get(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
            if (retainedBody[0] == null) {
                return new ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.Response(404, "{}", null);
            }
            var json = tools.jackson.databind.json.JsonMapper.builder().build().createObjectNode();
            json.put("contract_version", 1)
                    .put("inference_id", ours ? retainedId[0].toString() : UUID.randomUUID().toString())
                    .put("status", status)
                    .put("request_sha256", ar.edu.utn.frc.tup.p4.engine.rubric.inference.GradingWireRequest
                            .sha256(retainedBody[0]));
            if (reason != null) {
                json.putObject("failure").put("reason", reason);
            }
            if (schemaValid != null) {
                json.putObject("output").put("schema_valid", schemaValid.booleanValue()).put("raw_text", rawText);
            }
            return new ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.Response(200,
                    json.toString(), null);
        });
        when(peer.post(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenAnswer(call -> {
                    retainedId[0] = call.getArgument(1);
                    retainedBody[0] = call.getArgument(2);
                    return new ar.edu.utn.frc.tup.p4.engine.rubric.inference.LlmInferenceTransport.Response(202, "{}",
                            null);
                });
        return new LlmSemanticFeedbackReviewer(provider);
    }

    private static GradingInferenceRequest request() {
        var selection = new RepositoryGradingSelection("attempt", "challenge",
                RepositoryGradingSelection.Mode.LLM,
                new GradingRubricVersion(UUID.randomUUID(), "challenge", 1, "practical-grading-v2",
                        new ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric(DefaultGradingRubric.create().criteria(), List.of(
                                new ar.edu.utn.frc.tup.p4.engine.rubric.GradingRubric.InstructionSection(
                                        "private_guidance", "Private guidance", "PRIVATE_GUIDANCE")))));
        var submission = new GradingInferenceRequest.Submission("attempt", "challenge", "cohort",
                "a".repeat(40), ProgrammingLanguage.JAVA, "Implement addition",
                List.of(SourceFile.builder().path("src/Main.java").content("class Main {}").build()));
        return new GradingInferenceRequest(UUID.randomUUID(), selection, submission,
                new GradingInferenceRequest.ExecutionEvidence("sandbox-1", 2, 2, 1, 0));
    }

    private static GradingInferencePort.Completed output() {
        return new GradingInferencePort.Completed(UUID.randomUUID(), "hash", List.of(
                new ar.edu.utn.frc.tup.p4.engine.rubric.GradingScoreCalculator.CriterionScore(
                        "code_quality", BigDecimal.valueOf(70), "Review the names.")),
                "Revisit the requirements.", List.of(), 0);
    }
}
