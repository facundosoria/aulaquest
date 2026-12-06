package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.engine.kafka.SandboxExecutionResultPayload;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

/**
 * Builds bodies of {@code GET /api/sandbox/executions/{executionId}} in the shape
 * the sandbox confirmed, so the tests do not repeat the JUnit XML and the base64.
 */
public final class SandboxFixtures {

    private SandboxFixtures() {
    }

    /**
     * A finished run whose suite ran: {@code passed} green tests and {@code failed} red ones.
     * @param passed how many tests pass
     * @param failed how many tests fail
     * @return the body, with exit code 0 and one {@code TEST-Main.xml} report
     */
    public static SandboxExecutionResultPayload suiteRan(int passed, int failed) {
        StringBuilder xml = new StringBuilder("<testsuite name=\"MainTest\">");
        for (int index = 0; index < passed; index++) {
            xml.append("<testcase classname=\"MainTest\" name=\"passes").append(index).append("\" time=\"0.010\"/>");
        }
        for (int index = 0; index < failed; index++) {
            xml.append("<testcase classname=\"MainTest\" name=\"fails").append(index)
                    .append("\" time=\"0.020\"><failure message=\"boom\"/></testcase>");
        }
        return finished(0, "", List.of(report("TEST-Main.xml", xml.append("</testsuite>").toString())));
    }

    /**
     * A finished run that ended with an exit code and no report.
     * @param exitCode the exit code
     * @param stderr the standard error
     * @return the body, with status {@code COMPLETED}
     */
    public static SandboxExecutionResultPayload finished(int exitCode, String stderr) {
        return finished(exitCode, stderr, List.of());
    }

    /**
     * A finished run with reports.
     * @param exitCode the exit code
     * @param stderr the standard error
     * @param reports the attached files
     * @return the body, with status {@code COMPLETED}
     */
    public static SandboxExecutionResultPayload finished(int exitCode, String stderr,
            List<SandboxExecutionResultPayload.ReportPayload> reports) {
        return SandboxExecutionResultPayload.builder()
                .status("COMPLETED")
                .result(new SandboxExecutionResultPayload.ResultPayload("", stderr, reports, exitCode))
                .build();
    }

    /**
     * A file of the result, its content encoded in base64.
     * @param name the file name
     * @param content the plain content
     * @return the attached file
     */
    public static SandboxExecutionResultPayload.ReportPayload report(String name, String content) {
        return new SandboxExecutionResultPayload.ReportPayload(name,
                Base64.getEncoder().encodeToString(content.getBytes(StandardCharsets.UTF_8)));
    }
}
