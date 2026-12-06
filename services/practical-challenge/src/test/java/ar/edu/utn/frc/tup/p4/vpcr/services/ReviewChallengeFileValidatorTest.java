package ar.edu.utn.frc.tup.p4.vpcr.services;

import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffLimits;
import ar.edu.utn.frc.tup.p4.vpcr.diff.ReviewDiffService;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest;
import ar.edu.utn.frc.tup.p4.vpcr.dtos.review.ReviewChallengeRequest.FileInput;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Source-file validation of a review challenge: paths, sizes, duplicates and the "something changed" rule. */
class ReviewChallengeFileValidatorTest {

    private final ReviewChallengeFileValidator validator = new ReviewChallengeFileValidator(new ReviewDiffService());

    private static final Map<String, List<String>> SUPPORTED_EXTENSIONS = Map.of(
            "JAVA", List.of(".java"),
            "JAVASCRIPT", List.of(".js", ".mjs", ".cjs", ".jsx"),
            "TYPESCRIPT", List.of(".ts", ".mts", ".cts", ".tsx"),
            "CSHARP", List.of(".cs", ".csx"),
            "SQL", List.of(".sql"));

    private static FileInput file(String path, String original, String modified) {
        FileInput input = new FileInput();
        input.setPath(path);
        input.setOriginalContent(original);
        input.setModifiedContent(modified);
        return input;
    }

    private static ReviewChallengeRequest request(FileInput... files) {
        ReviewChallengeRequest request = new ReviewChallengeRequest();
        request.setFiles(new ArrayList<>(List.of(files)));
        return request;
    }

    private static List<String> fields(ReviewChallengeValidationResult result) {
        return result.problems().stream().map(ReviewChallengeValidationProblem::field).toList();
    }

    @Test
    void changedJavaFileIsValid() {
        ReviewChallengeValidationResult result = validator.validate(
                request(file("src/A.java", "class A {}\n", "class A { int x; }\n")), true);

        assertThat(result.isValid()).isTrue();
        assertThat(result.warnings()).isEmpty();
    }

    @Test
    void missingFilesAreRejectedOnlyWhenRequired() {
        ReviewChallengeRequest empty = new ReviewChallengeRequest();

        assertThat(fields(validator.validate(empty, false))).containsExactly("files");
        assertThat(validator.validate(empty, false, false).isValid()).isTrue();
        assertThat(fields(validator.validate(null, false))).containsExactly("files");
    }

    @Test
    void moreThanTenFilesIsRejected() {
        List<FileInput> files = new ArrayList<>();
        for (int index = 0; index <= ReviewDiffLimits.MAX_FILES; index++) {
            files.add(file("src/F" + index + ".java", "a", "b"));
        }
        ReviewChallengeRequest request = new ReviewChallengeRequest();
        request.setFiles(files);

        assertThat(validator.validate(request, true).problems()).anySatisfy(problem -> {
            assertThat(problem.field()).isEqualTo("files");
            assertThat(problem.message()).contains("at most 10");
        });
    }

    @Test
    void nullPathAndDuplicatePathsAreReportedWithTheirIndex() {
        ReviewChallengeValidationResult result = validator.validate(request(
                file("src/A.java", "a", "b"), file("src/A.java", "a", "c"), file(null, "a", "b")), true);

        assertThat(result.problems()).extracting(ReviewChallengeValidationProblem::index, ReviewChallengeValidationProblem::message)
                .contains(org.assertj.core.groups.Tuple.tuple(1, "must be unique"),
                        org.assertj.core.groups.Tuple.tuple(2, "is required"));
    }

    @Test
    void unsafePathsAreRejected() {
        for (String path : new String[] {"/etc/Passwd.java", "../A.java", "src/../A.java", "C:/A.java",
                "src\\A.java"}) {
            ReviewChallengeValidationResult result = validator.validate(request(file(path, "a", "b")), true);

            assertThat(result.problems()).extracting(ReviewChallengeValidationProblem::message)
                    .as(path).contains("is not a safe relative path");
        }
    }

    @Test
    void onlySupportedExtensionsAreAccepted() {
        ReviewChallengeRequest request = request(file("src/A.py", "a", "b"));
        request.setLanguage("JAVA");
        ReviewChallengeValidationResult result = validator.validate(request, true);

        assertThat(result.problems()).extracting(ReviewChallengeValidationProblem::message)
                .containsExactly("must use an extension supported by JAVA");
    }

    @Test
    void javascriptExtensionsAreAccepted() {
        ReviewChallengeRequest request = request(file("src/A.js", "a", "b"));
        request.setLanguage("JAVASCRIPT");
        assertThat(validator.validate(request, true).isValid()).isTrue();
    }

    @Test
    void typescriptExtensionsAreAccepted() {
        ReviewChallengeRequest request = request(file("src/A.ts", "a", "b"));
        request.setLanguage("TYPESCRIPT");
        assertThat(validator.validate(request, true).isValid()).isTrue();
    }

    @Test
    void csharpExtensionsAreAccepted() {
        ReviewChallengeRequest request = request(file("src/A.cs", "a", "b"));
        request.setLanguage("CSHARP");
        assertThat(validator.validate(request, true).isValid()).isTrue();
    }

    @Test
    void everyLanguageAcceptsEachOfItsExtensions() {
        SUPPORTED_EXTENSIONS.forEach((language, extensions) -> {
            for (String extension : extensions) {
                ReviewChallengeRequest request = request(file("src/A" + extension, "a", "b"));
                request.setLanguage(language);
                assertThat(validator.validate(request, true).isValid())
                        .as(language + " accepts " + extension).isTrue();
            }
        });
    }

    @Test
    void everyLanguageRejectsAnExtensionOfAnotherLanguage() {
        SUPPORTED_EXTENSIONS.keySet().forEach(language -> {
            ReviewChallengeRequest request = request(file("src/A.py", "a", "b"));
            request.setLanguage(language);
            assertThat(validator.validate(request, true).problems())
                    .extracting(ReviewChallengeValidationProblem::message)
                    .as(language).contains("must use an extension supported by " + language);
        });
    }

    @Test
    void aDraftWithoutLanguageSkipsTheExtensionRule() {
        assertThat(validator.validate(request(file("src/A.py", "a", "b")), false).isValid()).isTrue();
    }

    @Test
    void javaExtensionIsCaseInsensitive() {
        ReviewChallengeRequest request = request(file("src/A.JAVA", "a", "b"));
        request.setLanguage("JAVA");
        assertThat(validator.validate(request, true).isValid()).isTrue();
    }

    @Test
    void overlongPathIsRejected() {
        String path = "d/".repeat(260) + "A.java";

        assertThat(validator.validate(request(file(path, "a", "b")), true).problems())
                .extracting(ReviewChallengeValidationProblem::message)
                .anyMatch(message -> message.contains("at most 512 characters"));
    }

    @Test
    void bothContentsNullIsRejected() {
        ReviewChallengeValidationResult result = validator.validate(request(file("src/A.java", null, null)), false);

        assertThat(result.problems()).extracting(ReviewChallengeValidationProblem::message)
                .contains("original_content and modified_content cannot both be null");
    }

    @Test
    void addedAndDeletedFilesAreValidChanges() {
        assertThat(validator.validate(request(file("src/New.java", null, "class N {}")), true).isValid()).isTrue();
        assertThat(validator.validate(request(file("src/Old.java", "class O {}", null)), true).isValid()).isTrue();
    }

    @Test
    void unchangedFileWarnsAndFailsWhenADifferenceIsRequired() {
        FileInput same = file("src/A.java", "class A {}", "class A {}");

        ReviewChallengeValidationResult strict = validator.validate(request(same), true);
        ReviewChallengeValidationResult lenient = validator.validate(request(same), false);

        assertThat(strict.problems()).extracting(ReviewChallengeValidationProblem::message)
                .containsExactly("at least one file must contain changes");
        assertThat(lenient.isValid()).isTrue();
        assertThat(lenient.warnings()).extracting(ReviewChallengeValidationProblem::message)
                .containsExactly("file has no changes");
    }

    @Test
    void lineEndingsAloneAreNotAChange() {
        ReviewChallengeValidationResult result = validator.validate(
                request(file("src/A.java", "a\r\nb\r\n", "a\nb\n")), true);

        assertThat(result.isValid()).isFalse();
        assertThat(result.warnings()).hasSize(1);
    }

    @Test
    void oversizedContentIsRejectedByBytesAndByLines() {
        String tooBig = "x".repeat(ReviewDiffLimits.MAX_BYTES + 1);
        String tooManyLines = "l\n".repeat(ReviewDiffLimits.MAX_LINES + 1);

        ReviewChallengeValidationResult result = validator.validate(
                request(file("src/A.java", tooBig, "ok"), file("src/B.java", "ok", tooManyLines)), true);

        assertThat(result.problems()).extracting(ReviewChallengeValidationProblem::field)
                .contains("files[0].original_content", "files[1].modified_content");
    }

    @Test
    void contentAtExactlyTheLineLimitIsAccepted() {
        String atLimit = "l\n".repeat(ReviewDiffLimits.MAX_LINES);

        assertThat(validator.validate(request(file("src/A.java", "a", atLimit)), true).isValid()).isTrue();
    }

    @Test
    void normalizedFilesAreKeyedByPathKeepingTheFirstOfDuplicates() {
        FileInput first = file("src/A.java", "a", "b");
        Map<String, FileInput> normalized = validator.normalizedFiles(
                request(first, file("src/A.java", "x", "y"), file(null, "a", "b"), file("src/B.java", "a", "b")));

        assertThat(normalized).containsOnlyKeys("src/A.java", "src/B.java");
        assertThat(normalized.get("src/A.java")).isSameAs(first);
    }

    @Test
    void normalizedFilesOfAnEmptyRequestIsEmpty() {
        assertThat(validator.normalizedFiles(null)).isEmpty();
        assertThat(validator.normalizedFiles(new ReviewChallengeRequest())).isEmpty();
    }
}
