package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class VitestJunitReportMapperTest {
    private final VitestJunitReportMapper mapper = new VitestJunitReportMapper();
    private final List<FileContent> tests = List.of(FileContent.builder().path("visible/index.test.js").build());

    static byte[] fixture(String name) throws Exception {
        try (var stream = VitestJunitReportMapperTest.class.getResourceAsStream("/engine/vitest/" + name + ".xml")) {
            return stream.readAllBytes();
        }
    }

    @Test
    void mapsActualVitestSuccessWithoutPretendingTimingIsCalibrated() throws Exception {
        RunnerResult result = mapper.parse(fixture("success"), tests);
        assertThat(result.hasCompilationError()).isFalse();
        assertThat(result.passedCount()).isEqualTo(1);
        assertThat(result.totalCount()).isEqualTo(1);
        assertThat(result.isPerformanceApplicable()).isFalse();
        assertThat(result.getCases().getFirst().getVisibility()).isEqualTo(SuiteVisibility.TESTS);
        assertThat(result.getCases().getFirst().getSuite()).isEqualTo("visible/index.test.js");
        assertThat(result.getCases().getFirst().isTimeUnknown()).isTrue();
        assertThat(result.getMetrics().getAvgExecutionTimeMs()).isNull();
    }

    @Test
    void mapsAssertionsAndDoesNotRetainExpectedValuesOrStackTraces() throws Exception {
        CaseResult result = mapper.parse(fixture("assertion"), tests).getCases().getFirst();
        assertThat(result.isPassed()).isFalse();
        assertThat(result.getFailureKind()).isEqualTo(CaseFailureKind.WRONG_OUTPUT);
        assertThat(result.getExceptionType()).isNull();
        assertThat(result.getErrorFile()).isNull();
    }

    @Test
    void mapsThrownErrorsSeparatelyFromWrongAnswers() throws Exception {
        assertThat(mapper.parse(fixture("exception"), tests).getCases().getFirst().getFailureKind())
                .isEqualTo(CaseFailureKind.EXCEPTION);
    }

    @Test
    void treatsActualLoadFailureAsCompilationErrorInsteadOfOneFailedTest() throws Exception {
        RunnerResult result = mapper.parse(fixture("load"), tests);
        assertThat(result.hasCompilationError()).isTrue();
        assertThat(result.getCases()).isEmpty();
        assertThat(result.getCompilationError()).doesNotContain("missing.js", "tomyb");
    }

    @Test
    void leavesSkippedTestsOutOfTheDenominator() throws Exception {
        assertThat(mapper.parse(fixture("skipped"), tests).getCases()).isEmpty();
    }

    @Test
    void hiddenVisibilityComesFromInstructorPathsAndDoesNotExposeTheName() throws Exception {
        String xml = new String(fixture("assertion"), StandardCharsets.UTF_8)
                .replace("visible/index.test.js", "tests/hidden/index.test.js");
        CaseResult hidden = mapper.parse(xml.getBytes(StandardCharsets.UTF_8),
                List.of(FileContent.builder().path("tests/hidden/index.test.js").build())).getCases().getFirst();
        assertThat(hidden.getVisibility()).isEqualTo(SuiteVisibility.SCORE);
        assertThat(hidden.getDisplayName()).isNull();
    }

    @Test
    void rejectsDoctypeMalformedXmlAndUnknownRoots() {
        for (String xml : List.of("<!DOCTYPE testsuites [<!ENTITY x SYSTEM 'file:///secret'>]><testsuites>&x;</testsuites>",
                "<testsuites>", "<unexpected/>")) {
            assertThatThrownBy(() -> mapper.parse(xml.getBytes(StandardCharsets.UTF_8), tests))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void rejectsOversizedReportsAndTooManyCasesEvenIfSkipped() {
        assertThatThrownBy(() -> mapper.parse(new byte[VitestJunitReportMapper.MAX_BYTES + 1], tests))
                .isInstanceOf(IllegalArgumentException.class);
        String xml = "<testsuites>" + "<testcase><skipped/></testcase>".repeat(VitestJunitReportMapper.MAX_CASES + 1)
                + "</testsuites>";
        assertThatThrownBy(() -> mapper.parse(xml.getBytes(StandardCharsets.UTF_8), tests))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsReportsFromUnknownSuites() throws Exception {
        byte[] report = fixture("success");
        assertThatThrownBy(() -> mapper.parse(report, List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void mapsPerTestTimeoutAndUnhandledSuiteErrors() {
        String xml = "<testsuites><testsuite name='visible/index.test.js'><testcase name='timeout'>"
                + "<failure type='Error' message='Test timed out in 5000ms'/></testcase></testsuite></testsuites>";
        CaseResult timedOut = mapper.parse(xml.getBytes(StandardCharsets.UTF_8), tests).getCases().getFirst();
        assertThat(timedOut.isTimedOut()).isTrue();
        assertThat(timedOut.getFailureKind()).isEqualTo(CaseFailureKind.TIMEOUT);
        assertThat(mapper.parse("<testsuites errors='1'/>".getBytes(StandardCharsets.UTF_8), tests)
                .hasCompilationError()).isTrue();
        assertThat(mapper.parse("<testsuite errors='1'/>".getBytes(StandardCharsets.UTF_8), tests)
                .hasCompilationError()).isTrue();
    }

    @Test
    void aHiddenSuiteWhoseSuffixMatchesAVisiblePathStillStaysHidden() throws Exception {
        String xml = "<testsuites><testsuite name='tests/hidden/visible/index.test.js'>"
                + "<testcase classname='tests/hidden/visible/index.test.js' name='a'/></testsuite>"
                + "<testsuite name='visible/index.test.js'><testcase classname='visible/index.test.js' name='b'/>"
                + "</testsuite></testsuites>";
        var known = List.of(FileContent.builder().path("visible/index.test.js").build(),
                FileContent.builder().path("tests/hidden/visible/index.test.js").build());
        CaseResult result = mapper.parse(xml.getBytes(StandardCharsets.UTF_8), known).getCases().getFirst();
        assertThat(result.getVisibility()).isEqualTo(SuiteVisibility.SCORE);
        assertThat(result.getSuite()).isEqualTo("tests/hidden/visible/index.test.js");
    }

    @Test
    void aReportThatLeavesOutAnInstructorSuiteCannotBeGradedOnTheRest() throws Exception {
        var known = List.of(FileContent.builder().path("visible/index.test.js").build(),
                FileContent.builder().path("tests/hidden/index.spec.js").build());

        RunnerResult result = mapper.parse(fixture("success"), known);

        assertThat(result.hasCompilationError()).isTrue();
        assertThat(result.getCases()).isEmpty();
    }

    @Test
    void helpersOfTheInstructorAreNotExpectedToReportCases() throws Exception {
        var known = List.of(FileContent.builder().path("visible/index.test.js").build(),
                FileContent.builder().path("tests/hidden/helpers.js").build());

        assertThat(mapper.parse(fixture("success"), known).hasCompilationError()).isFalse();
    }
}
