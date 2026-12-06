package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentFileEntity;
import ar.edu.utn.frc.tup.p4.vpcr.entities.ReviewContentVersionEntity;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReviewChallengeContentSupportTest {
    private final ReviewChallengeContentSupport support =
            new ReviewChallengeContentSupport(new ObjectMapper(), new ReviewDiffService());

    private static final Map<String, String> LANGUAGE_EXTENSIONS = Map.of(
            "JAVA", ".java",
            "JAVASCRIPT", ".js",
            "TYPESCRIPT", ".ts",
            "CSHARP", ".cs",
            "SQL", ".sql");

    @Test
    void acceptsCompleteAuthoringMetadataAndWarnsForUnchangedFiles() {
        ReviewChallengeValidationResult result = support.validateAuthoring(
                request(List.of(ReviewChallengeRequest.FileInput.builder().path("src/Main.java")
                        .originalContent("class Main {}\n").modifiedContent("class Main {}\n").build())), false);

        assertTrue(result.isValid());
        assertEquals(1, result.warnings().size());
        assertEquals("files[0]", result.warnings().get(0).field());
    }

    @Test
    void reportsAllBlockingMetadataAndFileProblems() {
        ReviewChallengeRequest request = ReviewChallengeRequest.builder()
                .title("")
                .statement("")
                .language("COBOL")
                .pullRequest(ReviewChallengeRequest.PullRequest.builder()
                        .number(-1).title("").description("").author("").state("UNKNOWN")
                        .headBranch("main").baseBranch("main").build())
                .files(List.of(
                        ReviewChallengeRequest.FileInput.builder().path("src/Main.txt")
                                .originalContent(null).modifiedContent(null).build(),
                        ReviewChallengeRequest.FileInput.builder().path("src/Main.txt")
                                .originalContent("x").modifiedContent("y").build()))
                .build();

        ReviewChallengeValidationResult result = support.validateAuthoring(request, true);

        assertFalse(result.isValid());
        assertTrue(result.problems().stream().anyMatch(value -> "language".equals(value.field())));
        assertTrue(result.problems().stream().anyMatch(value -> value.message().contains("unique")));
        assertTrue(result.problems().stream().anyMatch(value -> value.message().contains("supported by")));
        assertTrue(result.problems().stream().anyMatch(value -> value.message().contains("both be null")));
    }

    @Test
    void keepsTheOriginalIndexWhenAnEarlierFileHasNoPath() {
        ReviewChallengeRequest request = request(List.of(
                ReviewChallengeRequest.FileInput.builder().path(null)
                        .originalContent("class Draft {}\n").modifiedContent("class Draft { int value; }\n").build(),
                ReviewChallengeRequest.FileInput.builder().path("src/Main.txt")
                        .originalContent("class Main {}\n").modifiedContent("class Main { int value; }\n").build()));

        ReviewChallengeValidationResult result = support.validateDraft(request);

        assertTrue(result.problems().stream().anyMatch(value -> value.index() == 0
                && "files[0].path".equals(value.field())));
        assertTrue(result.problems().stream().anyMatch(value -> value.index() == 1
                && value.field().startsWith("files[1].")));
    }

    @Test
    void requiresAtLeastOneChangedFileOnlyWhenRequested() {
        ReviewChallengeRequest request = request(List.of(ReviewChallengeRequest.FileInput.builder()
                .path("src/Main.java").originalContent("class Main {}\n")
                .modifiedContent("class Main {}\n").build()));

        assertTrue(support.validateAuthoring(request, false).isValid());
        assertFalse(support.validateAuthoring(request, true).isValid());
    }

    @Test
    void rejectsAStoredVersionWithoutPullRequestMetadata() {
        ReviewContentVersionEntity version = ReviewContentVersionEntity.builder()
                .title("Review").statement("Find the issue").language("JAVA")
                .files(new java.util.ArrayList<>(List.of(ReviewContentFileEntity.builder()
                        .path("src/Main.java").originalContent("old").modifiedContent("new").build())))
                .build();

        ReviewChallengeValidationResult result = support.validateVersion(version);

        assertFalse(result.isValid());
        assertTrue(result.problems().stream().anyMatch(value -> "pull_request".equals(value.field())));
    }

    @Test
    void acceptsStoredVersionWithoutRemovedContentFields() {
        ReviewContentVersionEntity version = ReviewContentVersionEntity.builder()
                .title("Review").statement("Find the issue").language("JAVA")
                .prNumber(1).prTitle("Fix").prDescription("Change").prAuthor("Author").prState("OPEN")
                .prHeadBranch("feature").prBaseBranch("main")
                .files(new java.util.ArrayList<>(List.of(ReviewContentFileEntity.builder()
                        .path("src/Main.java").originalContent("old").modifiedContent("new").build())))
                .build();

        ReviewChallengeValidationResult result = support.validateVersion(version);

        assertTrue(result.isValid());
    }

    @Test
    void anIncompleteDraftDoesNotRequireRemovedContentFields() {
        ReviewChallengeRequest request = request(List.of(ReviewChallengeRequest.FileInput.builder()
                .path("src/Main.java").originalContent("class Main {}\n")
                .modifiedContent("class Main { int value; }\n").build()));

        ReviewChallengeValidationResult result = support.validateDraft(request);

        assertFalse(result.problems().stream().anyMatch(value -> "content_language".equals(value.field())));
        assertFalse(result.problems().stream().anyMatch(value -> "evaluation_config_ref".equals(value.field())));
    }

    @Test
    void treatsDifferentLineEndingsAsTheSameContent() {
        for (String original : List.of("class Main {}\r\n", "class Main {}\r")) {
            ReviewChallengeRequest request = request(List.of(ReviewChallengeRequest.FileInput.builder()
                    .path("src/Main.java").originalContent(original).modifiedContent("class Main {}\n").build()));

            ReviewChallengeValidationResult result = support.validateAuthoring(request, true);

            assertFalse(result.isValid());
            assertTrue(result.problems().stream().anyMatch(value -> "files".equals(value.field())
                    && value.message().contains("at least one file must contain changes")));
            assertEquals(1, result.warnings().size());
            assertEquals("files[0]", result.warnings().getFirst().field());
        }
    }

    @Test
    void rejectsBlankPullRequestStatesEvenForADraft() {
        for (String state : List.of("", "   ")) {
            ReviewChallengeRequest request = request(List.of(ReviewChallengeRequest.FileInput.builder()
                    .path("src/Main.java").originalContent("class Main {}\n")
                    .modifiedContent("class Main { int value; }\n").build()));
            request.getPullRequest().setState(state);

            ReviewChallengeValidationResult result = support.validateDraft(request);

            assertFalse(result.isValid());
            assertTrue(result.problems().stream().anyMatch(value ->
                    "pull_request.state".equals(value.field())
                            && value.message().contains("unsupported")));
        }
    }

    @Test
    void acceptsAllSupportedPullRequestStates() {
        for (String state : List.of("OPEN", "DRAFT", "MERGED", "CLOSED")) {
            ReviewChallengeRequest request = request(List.of(ReviewChallengeRequest.FileInput.builder()
                    .path("src/Main.java").originalContent("class Main {}\n")
                    .modifiedContent("class Main { int value; }\n").build()));
            request.getPullRequest().setState(state);

            assertTrue(support.validateAuthoring(request, true).isValid(), state);
        }
    }

    @Test
    void rejectsContentThatExceedsByteOrLineLimits() {
        String oversized = "a".repeat(128 * 1024 + 1);
        ReviewChallengeRequest byteLimited = request(List.of(ReviewChallengeRequest.FileInput.builder()
                .path("src/Main.java").originalContent(oversized).modifiedContent("class Main {}\n").build()));
        ReviewChallengeRequest lineLimited = request(List.of(ReviewChallengeRequest.FileInput.builder()
                .path("src/Main.java").originalContent("class Main {}\n")
                .modifiedContent(("line;\n").repeat(1001)).build()));

        ReviewChallengeValidationResult byteResult = support.validateAuthoring(byteLimited, true);
        ReviewChallengeValidationResult lineResult = support.validateAuthoring(lineLimited, true);

        assertTrue(byteResult.problems().stream().anyMatch(value -> value.message().contains("131072 UTF-8 bytes")));
        assertTrue(lineResult.problems().stream().anyMatch(value -> value.message().contains("1000 lines")));
    }

    @Test
    void rejectsMoreThanTenInputFilesEvenWhenPathsRepeat() {
        List<ReviewChallengeRequest.FileInput> files = java.util.stream.IntStream.range(0, 11)
                .mapToObj(index -> ReviewChallengeRequest.FileInput.builder().path("src/Main.java")
                        .originalContent("class Main {}\n")
                        .modifiedContent("class Main { int value; }\n").build())
                .toList();

        ReviewChallengeValidationResult result = support.validateAuthoring(request(files), false);

        assertTrue(result.problems().stream().anyMatch(value -> "files".equals(value.field())
                && value.message().contains("at most 10")));
    }

    @Test
    void rejectsControlCharactersInFilePaths() {
        ReviewChallengeRequest request = request(List.of(ReviewChallengeRequest.FileInput.builder()
                .path("src/Bad\u0007Name.java").originalContent("old").modifiedContent("new").build()));

        ReviewChallengeValidationResult result = support.validateAuthoring(request, false);

        assertTrue(result.problems().stream().anyMatch(value -> value.field().contains("path")
                && value.message().contains("safe relative path")));
    }

    @Test
    void rejectsFilePathsLongerThanThePersistenceColumn() {
        String path = "a".repeat(508) + ".java";
        ReviewChallengeRequest request = request(List.of(ReviewChallengeRequest.FileInput.builder()
                .path(path).originalContent("old").modifiedContent("new").build()));

        ReviewChallengeValidationResult result = support.validateAuthoring(request, false);

        assertTrue(result.problems().stream().anyMatch(value -> value.field().contains("path")
                && value.message().contains("512")));
    }

    @Test
    void acceptsEverySupportedAuthoringLanguage() {
        LANGUAGE_EXTENSIONS.forEach((language, extension) -> {
            ReviewChallengeRequest request = request(List.of(ReviewChallengeRequest.FileInput.builder()
                    .path("src/Main" + extension).originalContent("old").modifiedContent("new").build()));
            request.setLanguage(language);

            assertTrue(support.validateAuthoring(request, true).isValid(), language);
        });
    }

    @Test
    void rejectsAnUnknownAuthoringLanguage() {
        ReviewChallengeRequest request = request(List.of(ReviewChallengeRequest.FileInput.builder()
                .path("src/Main.py").originalContent("old").modifiedContent("new").build()));
        request.setLanguage("PYTHON");

        ReviewChallengeValidationResult result = support.validateAuthoring(request, true);

        assertFalse(result.isValid());
        assertTrue(result.problems().stream().anyMatch(value -> "language".equals(value.field())));
    }

    private ReviewChallengeRequest request(List<ReviewChallengeRequest.FileInput> files) {
        return ReviewChallengeRequest.builder().title("Review")
                .statement("Find the issue")
                .language("JAVA")
                .pullRequest(ReviewChallengeRequest.PullRequest.builder()
                        .number(1).title("Fix").description("Change")
                        .author("Author").state("OPEN")
                        .headBranch("feature").baseBranch("main").build())
                .files(files).build();
    }
}
