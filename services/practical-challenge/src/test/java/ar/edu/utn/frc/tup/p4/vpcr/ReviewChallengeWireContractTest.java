package ar.edu.utn.frc.tup.p4.vpcr;

import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewChallengeEntity;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewCommentInput;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewSubmissionResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewCommentResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeAuthoringResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengePreviewResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewContentStudentResponse;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewContentStatusResponse;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLine;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffLineType;
import ar.edu.utn.frc.tup.p4.vpcr.diff.DiffStatus;
import ar.edu.utn.frc.tup.p4.vpcr.diff.FileDiff;
import ar.edu.utn.frc.tup.p4.vpcr.diff.Hunk;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ReviewChallengeWireContractTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void challengeEntityUsesSnakeCaseForOwnedWireFields() throws Exception {
        ReviewChallengeEntity entity = ReviewChallengeEntity.builder()
                .id(UUID.randomUUID())
                .challengeId("challenge-1")
                .title("Review")
                .description("Find the bug")
                .diff("{}")
                .versionNumber(2)
                .contentHash("hash")
                .build();

        var json = mapper.readTree(mapper.writeValueAsString(entity));

        assertTrue(json.has("challenge_id"));
        assertTrue(json.has("version_number"));
        assertTrue(json.has("content_hash"));
        assertFalse(json.has("challengeId"));
        assertFalse(json.has("versionNumber"));
        assertFalse(json.has("contentHash"));
    }

    @Test
    void submissionDtosUseSnakeCaseForEveryOwnedField() throws Exception {
        ReviewCommentInput comment = ReviewCommentInput.builder().filePath("src/Main.java")
                .targetType("FILE").startLine(1).endLine(2).branchRole("SOURCE")
                .prPart("BRANCH").suggestedFix("fix").body("comment").severity("MAJOR").build();
        var request = mapper.readTree(mapper.writeValueAsString(ReviewSubmissionRequest.builder()
                .attemptId("attempt-1").idempotencyKey("key").comments(java.util.List.of(comment)).build()));
        var response = mapper.readTree(mapper.writeValueAsString(ReviewSubmissionResponse.builder()
                .attemptId("attempt-1").submissionId(UUID.randomUUID()).comments(java.util.List.of(
                        new ReviewCommentResponse(UUID.randomUUID(), 0, "src/Main.java", "FILE", 1, 2,
                                "NEW", "BRANCH", "SOURCE", "MAJOR", "comment", "fix"))).build()));
        assertFalse(request.has("attempt_id"));
        assertFalse(request.has("idempotency_key"));
        assertTrue(request.get("comments").get(0).has("file_path"));
        assertTrue(request.get("comments").get(0).has("branch_role"));
        assertFalse(request.has("attemptId"));
        assertFalse(request.get("comments").get(0).has("filePath"));
        assertTrue(response.has("submission_id"));
        assertTrue(response.get("comments").get(0).has("position"));
        assertTrue(response.get("comments").get(0).has("id"));
        assertFalse(response.has("submissionId"));
    }

    @Test
    void authoringRequestUsesContractNames() throws Exception {
        ReviewChallengeRequest request = ReviewChallengeRequest.builder()
                .title("Review").statement("Find the issue").language("JAVA")
                .lockVersion(3L)
                .pullRequest(ReviewChallengeRequest.PullRequest.builder()
                        .number(7).title("PR").description("Description").author("Author")
                        .state("OPEN").headBranch("feature").baseBranch("main").build())
                .files(java.util.List.of(ReviewChallengeRequest.FileInput.builder()
                        .path("src/Main.java").originalContent("old").modifiedContent("new").build()))
                .build();

        var json = mapper.readTree(mapper.writeValueAsString(request));

        assertTrue(json.has("pull_request"));
        assertTrue(json.get("pull_request").has("head_branch"));
        assertTrue(json.get("pull_request").has("base_branch"));
        assertFalse(json.has("content_language"));
        assertFalse(json.has("evaluation_config_ref"));
        assertTrue(json.has("lock_version"));
        assertTrue(json.get("files").get(0).has("original_content"));
        assertFalse(json.get("pull_request").has("headBranch"));
    }

    @Test
    void authoringRequestRejectsRemovedFields() {
        assertThrows(UnrecognizedPropertyException.class, () -> mapper.readValue(
                "{\"title\":\"Review\",\"content_language\":\"es\"}",
                ReviewChallengeRequest.class));
        assertThrows(UnrecognizedPropertyException.class, () -> mapper.readValue(
                "{\"title\":\"Review\",\"evaluation_config_ref\":{}}",
                ReviewChallengeRequest.class));
        assertThrows(UnrecognizedPropertyException.class, () -> mapper.readValue(
                "{\"title\":\"Review\",\"files_modified\":{}}",
                ReviewChallengeRequest.class));
        assertThrows(UnrecognizedPropertyException.class, () -> mapper.readValue(
                "{\"title\":\"Review\",\"description\":\"legacy\"}",
                ReviewChallengeRequest.class));
        assertThrows(UnrecognizedPropertyException.class, () -> mapper.readValue(
                "{\"title\":\"Review\",\"files_original\":{}}",
                ReviewChallengeRequest.class));
    }

    @Test
    void authoringAndStudentResponsesExposePullRequestInSnakeCase() throws Exception {
        ReviewChallengeRequest.PullRequest pullRequest = ReviewChallengeRequest.PullRequest.builder()
                .number(7).title("PR").description("Description").author("Author")
                .state("OPEN").headBranch("feature").baseBranch("main").build();
        ReviewChallengeAuthoringResponse authoring = new ReviewChallengeAuthoringResponse(
                "Review", "Statement", "JAVA", pullRequest, java.util.List.of(), java.util.List.of(), null,
                1, 0L, "DRAFT", null, null, java.util.List.of(), java.util.List.of(), java.util.List.of());
        var authoringJson = mapper.readTree(mapper.writeValueAsString(authoring));
        assertTrue(authoringJson.has("pull_request"));
        assertTrue(authoringJson.has("lock_version"));
        assertFalse(authoringJson.has("pullRequest"));
        assertFalse(authoringJson.has("content_language"));
        assertFalse(authoringJson.has("evaluation_config_ref"));

        FileDiff diff = new FileDiff("A.java", DiffStatus.MODIFIED,
                java.util.List.of(new Hunk(1, 1, 1, 1, java.util.List.of(
                        new DiffLine(DiffLineType.ADD, "value", null, 1, true)))),
                java.util.List.of(), 0, 1);
        ReviewContentStudentResponse student = new ReviewContentStudentResponse(
                UUID.randomUUID(), "Review", "Statement", "JAVA", pullRequest,
                java.util.List.of(), java.util.List.of("MAJOR"),
                new ReviewContentStudentResponse.Limits(50, 2000, 2000, 1000),
                new ReviewContentStudentResponse.DiffResponse(
                    java.util.List.of(ReviewContentStudentResponse.FileDiffResponse.from(diff))));
        var studentJson = mapper.readTree(mapper.writeValueAsString(student));
        assertTrue(studentJson.has("pull_request"));
        assertFalse(studentJson.has("pullRequest"));
        assertFalse(studentJson.has("content_language"));
        assertTrue(studentJson.get("diff").get("files").get(0).get("hunks").get(0)
                .get("lines").get(0).get("no_newline_at_end_of_file").asBoolean());
    }

    private boolean lineHasNoNewlineField(com.fasterxml.jackson.databind.JsonNode line) {
        return line.has("no_newline_at_end_of_file")
                && !line.get("no_newline_at_end_of_file").asBoolean();
    }

    @Test
    void previewUsesTheStructuredDiffContract() throws Exception {
        FileDiff diff = new FileDiff("src/Main.java", DiffStatus.MODIFIED,
                java.util.List.of(new Hunk(1, 1, 1, 1, java.util.List.of(
                        new DiffLine(DiffLineType.DELETE, "old", 1, null),
                        new DiffLine(DiffLineType.ADD, "new", null, 1)))),
                java.util.List.of(), 1, 1);

        var json = mapper.readTree(mapper.writeValueAsString(new ReviewChallengePreviewResponse(
                java.util.List.of(ReviewChallengePreviewResponse.DiffFile.from(diff)),
                java.util.List.of("file has no changes"), null)));

        var file = json.get("files").get(0);
        var lines = file.get("hunks").get(0).get("lines");
        assertTrue(lineHasNoNewlineField(lines.get(0)));
        assertTrue(file.has("additions"));
        assertTrue(file.has("deletions"));
        assertTrue(lines.get(0).has("kind"));
        assertTrue(lines.get(0).has("old_line"));
        assertTrue(lines.get(0).has("new_line"));
        assertFalse(lines.get(0).has("type"));
        assertFalse(file.has("old_line_count"));
        assertTrue("DEL".equals(lines.get(0).get("kind").asText()));
        assertTrue("ADD".equals(lines.get(1).get("kind").asText()));
        assertTrue(json.get("warnings").get(0).isTextual());
    }

    @Test
    void previewSerializesTheExactContractTreeWithWarnings() throws Exception {
        FileDiff diff = new FileDiff("src/Main.java", DiffStatus.MODIFIED,
                java.util.List.of(new Hunk(1, 1, 1, 1, java.util.List.of(
                        new DiffLine(DiffLineType.DELETE, "old", 1, null),
                        new DiffLine(DiffLineType.ADD, "new", null, 1)))),
                java.util.List.of(), 1, 1);

        var json = mapper.readTree(mapper.writeValueAsString(new ReviewChallengePreviewResponse(
                java.util.List.of(ReviewChallengePreviewResponse.DiffFile.from(diff)),
                java.util.List.of("file has no changes"), null)));

        var expected = mapper.readTree("""
                {
                  "files": [
                    {
                      "path": "src/Main.java",
                      "status": "MODIFIED",
                      "additions": 1,
                      "deletions": 1,
                      "hunks": [
                        {
                          "old_start": 1,
                          "old_count": 1,
                          "new_start": 1,
                          "new_count": 1,
                          "lines": [
                            {
                              "kind": "DEL",
                              "old_line": 1,
                              "new_line": null,
                              "content": "old",
                              "no_newline_at_end_of_file": false
                            },
                            {
                              "kind": "ADD",
                              "old_line": null,
                              "new_line": 1,
                              "content": "new",
                              "no_newline_at_end_of_file": false
                            }
                          ]
                        }
                      ]
                    }
                  ],
                  "warnings": ["file has no changes"]
                }
                """);

        assertTrue(expected.equals(json),
                () -> "preview JSON drifted from the contract:\nexpected=" + expected + "\nactual=" + json);
    }

    @Test
    void previewSerializesDiffHashWhenPresent() throws Exception {
        FileDiff diff = new FileDiff("src/Main.java", DiffStatus.MODIFIED,
                java.util.List.of(new Hunk(1, 1, 1, 1, java.util.List.of(
                        new DiffLine(DiffLineType.ADD, "new", null, 1)))),
                java.util.List.of(), 1, 1);

        var json = mapper.readTree(mapper.writeValueAsString(new ReviewChallengePreviewResponse(
                java.util.List.of(ReviewChallengePreviewResponse.DiffFile.from(diff)),
                java.util.List.of(), "abc123diffhash")));

        assertTrue(json.has("diff_hash"));
        assertEquals("abc123diffhash", json.get("diff_hash").asText());
        assertFalse(json.has("diffHash"));
    }

    @Test
    void contentStatusSerializesSnakeCaseWhenReady() throws Exception {
        var json = mapper.readTree(mapper.writeValueAsString(
                new ReviewContentStatusResponse(true, 7)));

        assertTrue(json.has("content_ready"));
        assertTrue(json.get("content_ready").asBoolean());
        assertTrue(json.has("version_number"));
        assertEquals(7, json.get("version_number").asInt());
        assertFalse(json.has("contentReady"));
        assertFalse(json.has("versionNumber"));
    }

    @Test
    void contentStatusSerializesSnakeCaseWhenNotReady() throws Exception {
        var json = mapper.readTree(mapper.writeValueAsString(
                new ReviewContentStatusResponse(false, null)));

        assertTrue(json.has("content_ready"));
        assertFalse(json.get("content_ready").asBoolean());
        assertTrue(json.has("version_number"));
        assertTrue(json.get("version_number").isNull());
        assertFalse(json.has("contentReady"));
        assertFalse(json.has("versionNumber"));
    }
}
