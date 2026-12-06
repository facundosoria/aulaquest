package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class GradingProfileLineTest {

    private static final String SAMPLE_YAML = """
            # Header comment
            schemaVersion: 1
            profile: java21-junit
            limits:
              timeoutSec: 60
              memoryMb: 512
            suites:
              - id: test
                points: 10
            suite_to_component:
              test: root
            """;

    @Test
    void replacesOnlyTheProfileValueKeepingEveryOtherByte() {
        Optional<String> result = GradingProfileLine.replace(SAMPLE_YAML, "java21-spring");

        assertThat(result).isPresent();
        String expected = SAMPLE_YAML.replace("profile: java21-junit", "profile: java21-spring");
        assertThat(result.get()).isEqualTo(expected);
    }

    @Test
    void keepsCrlfLineEndingsAndAMissingFinalNewline() {
        String crlfYaml = SAMPLE_YAML.replace("\n", "\r\n").stripTrailing(); // no trailing newline
        assertThat(crlfYaml).endsWith("test: root");

        Optional<String> result = GradingProfileLine.replace(crlfYaml, "java21-spring");

        assertThat(result).isPresent();
        assertThat(result.get()).contains("\r\n");
        assertThat(result.get()).endsWith("test: root");
        assertThat(result.get()).isEqualTo(crlfYaml.replace("profile: java21-junit", "profile: java21-spring"));
    }

    @Test
    void keepsATrailingCommentAndTheQuoteStyleOfTheValue() {
        String withDoubleQuotes = """
                schemaVersion: 1
                profile: "java21-junit"  # runner
                suites:
                  - id: test
                """;
        Optional<String> resultDouble = GradingProfileLine.replace(withDoubleQuotes, "java21-spring");
        assertThat(resultDouble).isPresent();
        assertThat(resultDouble.get()).isEqualTo("""
                schemaVersion: 1
                profile: "java21-spring"  # runner
                suites:
                  - id: test
                """);

        String withSingleQuotes = """
                schemaVersion: 1
                'profile': 'java21-junit'   # runner
                suites:
                  - id: test
                """;
        Optional<String> resultSingle = GradingProfileLine.replace(withSingleQuotes, "java21-spring");
        assertThat(resultSingle).isPresent();
        assertThat(resultSingle.get()).isEqualTo("""
                schemaVersion: 1
                'profile': 'java21-spring'   # runner
                suites:
                  - id: test
                """);
    }

    @Test
    void keepsTrailingSpacesWithoutAComment() {
        String withSpaces = "schemaVersion: 1\nprofile: java21-junit   \nsuites:\n  - id: test\n";
        Optional<String> result = GradingProfileLine.replace(withSpaces, "java21-spring");
        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo("schemaVersion: 1\nprofile: java21-spring   \nsuites:\n  - id: test\n");
    }

    @Test
    void isEmptyWithoutATopLevelProfileKey() {
        String withoutProfile = """
                schemaVersion: 1
                suites:
                  - id: test
                """;
        assertThat(GradingProfileLine.replace(withoutProfile, "java21-spring")).isEmpty();

        String continuationLine = """
                schemaVersion: 1
                profile:
                  sub: val
                suites:
                  - id: test
                """;
        assertThat(GradingProfileLine.replace(continuationLine, "java21-spring")).isEmpty();
    }

    @Test
    void isEmptyWhenTheKeyAppearsTwice() {
        String duplicateProfile = """
                schemaVersion: 1
                profile: java21-junit
                profile: java21-junit
                suites:
                  - id: test
                """;
        assertThat(GradingProfileLine.replace(duplicateProfile, "java21-spring")).isEmpty();
    }

    @Test
    void isEmptyForAnAnchoredOrBlockScalarValue() {
        String anchored = """
                schemaVersion: 1
                profile: &anchor java21-junit
                suites:
                  - id: test
                """;
        assertThat(GradingProfileLine.replace(anchored, "java21-spring")).isEmpty();

        String literalBlock = """
                schemaVersion: 1
                profile: |
                  java21-junit
                suites:
                  - id: test
                """;
        assertThat(GradingProfileLine.replace(literalBlock, "java21-spring")).isEmpty();

        String foldedBlock = """
                schemaVersion: 1
                profile: >
                  java21-junit
                suites:
                  - id: test
                """;
        assertThat(GradingProfileLine.replace(foldedBlock, "java21-spring")).isEmpty();

        String alias = """
                schemaVersion: 1
                profile: *alias
                suites:
                  - id: test
                """;
        assertThat(GradingProfileLine.replace(alias, "java21-spring")).isEmpty();
    }

    @Test
    void isEmptyForAMultiDocumentFile() {
        String multiDoc = """
                schemaVersion: 1
                profile: java21-junit
                ---
                other: doc
                """;
        assertThat(GradingProfileLine.replace(multiDoc, "java21-spring")).isEmpty();
    }

    @Test
    void ignoresANestedProfileKey() {
        String nestedProfile = """
                schemaVersion: 1
                profile: java21-junit
                suites:
                  - id: test
                    profile: inner-profile
                """;
        Optional<String> result = GradingProfileLine.replace(nestedProfile, "java21-spring");
        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo("""
                schemaVersion: 1
                profile: java21-spring
                suites:
                  - id: test
                    profile: inner-profile
                """);
    }

    @Test
    void isIdempotentWhenTheProfileIsAlreadyTheTarget() {
        String yaml = """
                schemaVersion: 1
                profile: java21-spring
                suites:
                  - id: test
                """;
        Optional<String> result = GradingProfileLine.replace(yaml, "java21-spring");
        assertThat(result).isPresent();
        assertThat(result.get()).isEqualTo(yaml);
    }
}
