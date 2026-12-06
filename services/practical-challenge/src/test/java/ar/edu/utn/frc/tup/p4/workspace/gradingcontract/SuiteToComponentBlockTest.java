package ar.edu.utn.frc.tup.p4.workspace.gradingcontract;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The textual edit of the {@code suite_to_component} block keeps the rest of the teacher's file as it is. */
class SuiteToComponentBlockTest {

    private static final String HEADER = "suite_to_component: " + SuiteToComponentBlock.GENERATED_NOTE;

    @Test
    void appendsTheBlockAtTheEnd() {
        String written = SuiteToComponentBlock.write("profile: p\nsuites:\n  - id: a\n", Map.of("a", "api"));

        assertThat(written).isEqualTo("profile: p\nsuites:\n  - id: a\n" + HEADER + "\n  a: api\n");
        assertThat(mapping(written)).isEqualTo(Map.of("a", "api"));
    }

    @Test
    void appendsToAFileWithoutFinalNewline() {
        assertThat(SuiteToComponentBlock.write("profile: p", Map.of("a", "api")))
                .isEqualTo("profile: p\n" + HEADER + "\n  a: api\n");
    }

    @Test
    void replacesTheBlockAndKeepsTheKeysAndCommentsAfterIt() {
        String yaml = "profile: p\nsuite_to_component: {a: old}\n# kept comment\nsuites:\n  - id: a\n";

        String written = SuiteToComponentBlock.write(yaml, Map.of("a", "api"));

        assertThat(written).isEqualTo("profile: p\n" + HEADER + "\n  a: api\n# kept comment\nsuites:\n  - id: a\n");
        assertThat(mapping(written)).isEqualTo(Map.of("a", "api"));
    }

    @Test
    void replacesABlockWithACommentInside() {
        String yaml = "suite_to_component:\n  a: x\n# note\n  b: y\n\nprofile: p\n";

        String written = SuiteToComponentBlock.write(yaml, ordered("a", "api", "b", "api"));

        assertThat(written).isEqualTo(HEADER + "\n  a: api\n  b: api\n\nprofile: p\n");
    }

    @Test
    void isIdempotent() {
        String once = SuiteToComponentBlock.write("profile: p\n", Map.of("a", "api"));

        assertThat(SuiteToComponentBlock.write(once, Map.of("a", "api"))).isEqualTo(once);
    }

    @Test
    void removesTheBlockOnly() {
        assertThat(SuiteToComponentBlock.remove("profile: p\nsuite_to_component:\n  a: api\nsuites: []\n"))
                .isEqualTo("profile: p\nsuites: []\n");
        assertThat(SuiteToComponentBlock.remove("profile: p\n")).isEqualTo("profile: p\n");
    }

    @Test
    void keepsWindowsLineEnds() {
        assertThat(SuiteToComponentBlock.write("profile: p\r\n", Map.of("a", "api")))
                .isEqualTo("profile: p\r\n" + HEADER + "\r\n  a: api\r\n");
    }

    @Test
    void quotesScalarsYamlWouldNotReadAsText() {
        String written = SuiteToComponentBlock.write("profile: p\n", ordered("yes", "api", "1.0", "null"));

        assertThat(written).contains("  \"yes\": api", "  \"1.0\": \"null\"");
        assertThat(mapping(written)).isEqualTo(ordered("yes", "api", "1.0", "null"));
    }

    @Test
    void rendersTheBlockInlineForAMessage() {
        assertThat(SuiteToComponentBlock.inline(ordered("a", "api", "b", "web")))
                .isEqualTo("suite_to_component: {a: api, b: web}");
    }

    @Test
    void renamesOnlyTheVitestClassSelectorsOfTheGivenSuitesAndKeepsTheRestOfTheText() {
        String yaml = "# teacher note\nsuites:\n  - id: a\n    select:\n      classes: [hidden/a.spec.js, "
                + "hidden/b.spec.js]  # flow\n  - id: b\n    select:\n      classes:\n        - hidden/c.spec.js\n"
                + "      methods: [hidden/c.spec.js]\n";

        String renamed = SuiteToComponentBlock.withVitestClassSelectors(yaml, java.util.Set.of("a", "b"),
                ordered("hidden/a.spec.js", "tests/hidden/a.spec.js", "hidden/c.spec.js", "tests/hidden/c.spec.js"));

        assertThat(renamed).isEqualTo("# teacher note\nsuites:\n  - id: a\n    select:\n      classes: "
                + "[tests/hidden/a.spec.js, hidden/b.spec.js]  # flow\n  - id: b\n    select:\n      classes:\n"
                + "        - tests/hidden/c.spec.js\n      methods: [hidden/c.spec.js]\n");
    }

    @Test
    void neverRenamesAClassNameNorAMethodNorTheUnknownFilesKey() {
        String yaml = "suites:\n  - id: a\n    select:\n      classes: [ar.edu.HiddenTest]\n"
                + "      methods: [hidden/a.spec.js]\n  - id: b\n    select:\n      files: [hidden/a.spec.js]\n";

        assertThat(SuiteToComponentBlock.withVitestClassSelectors(yaml, java.util.Set.of("a", "b"),
                ordered("ar.edu.HiddenTest", "tests/ar.edu.HiddenTest", "hidden/a.spec.js", "tests/hidden/a.spec.js")))
                .isEqualTo(yaml);
    }

    @Test
    void leavesASelectorAnotherSuiteAlsoNamesAndAnUnreadableFileAlone() {
        String yaml = "suites:\n  - id: a\n    select:\n      classes: [x.test.js]\n  - id: b\n    select:\n"
                + "      classes: [x.test.js]\n";

        assertThat(SuiteToComponentBlock.withVitestClassSelectors(yaml, java.util.Set.of("a"),
                ordered("x.test.js", "y/x.test.js"))).isEqualTo(yaml);
        assertThat(SuiteToComponentBlock.withVitestClassSelectors("suites: [", java.util.Set.of("a"),
                ordered("x.test.js", "y/x.test.js"))).isEqualTo("suites: [");
    }

    @Test
    void stillRenamesTheOtherSelectorsOfASuiteThatSharesOne() {
        String yaml = "suites:\n  - id: a\n    select:\n      classes: [x.test.js, own.test.js]\n  - id: b\n"
                + "    select:\n      classes: [x.test.js]\n";

        assertThat(SuiteToComponentBlock.withVitestClassSelectors(yaml, java.util.Set.of("a"),
                ordered("x.test.js", "y/x.test.js", "own.test.js", "y/own.test.js")))
                .isEqualTo("suites:\n  - id: a\n    select:\n      classes: [x.test.js, y/own.test.js]\n"
                        + "  - id: b\n    select:\n      classes: [x.test.js]\n");
    }

    @Test
    void neverRenamesASelectorLongerThanTheSandboxAccepts() {
        String longest = "a".repeat(256 - "/x.test.js".length()) + "/x.test.js";
        String tooLong = "a" + longest;
        String yaml = "suites:\n  - id: a\n    select:\n      classes: [" + longest + ", " + tooLong
                + ", s.test.js]\n";

        assertThat(SuiteToComponentBlock.withVitestClassSelectors(yaml, java.util.Set.of("a"),
                ordered(longest, "t/" + longest.substring(2), tooLong, "t/x.test.js", "s.test.js", "t/" + longest)))
                .isEqualTo("suites:\n  - id: a\n    select:\n      classes: [t/" + longest.substring(2) + ", "
                        + tooLong + ", s.test.js]\n");
    }

    private static Map<String, String> mapping(String yaml) {
        return GradingDescriptor.read(yaml).descriptor().orElseThrow().suiteToComponent();
    }

    private static Map<String, String> ordered(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int index = 0; index + 1 < pairs.length; index += 2) {
            map.put(pairs[index], pairs[index + 1]);
        }
        return map;
    }
}
