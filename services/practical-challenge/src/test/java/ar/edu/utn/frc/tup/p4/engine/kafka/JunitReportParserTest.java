package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class JunitReportParserTest {

    private static final String SECRET = "SECRET-EXPECTED-42";

    private final JunitReportParser parser = new JunitReportParser();

    @Test
    void theDisplayNameOfTheTestIsTheNameTheStudentSees() {
        List<CaseResult> cases = parse("""
                <testsuite name="GeneratedChallengeTests">
                  <testcase classname="GeneratedChallengeTests" name="caso: lista vacía" time="0.01"/>
                </testsuite>
                """);

        assertEquals("caso: lista vacía", cases.get(0).getDisplayName());
        assertEquals("GeneratedChallengeTests#caso: lista vacía", cases.get(0).getCaseId());
        assertNull(cases.get(0).getFailureKind());
    }

    @Test
    void aTestWithoutDisplayNameIsHumanizedFromItsMethod() {
        List<CaseResult> cases = parse("""
                <testsuite name="GeneratedChallengeTests">
                  <testcase classname="GeneratedChallengeTests" name="case_numeros_negativos()" time="0.01"/>
                </testsuite>
                """);

        assertEquals("case numeros negativos", cases.get(0).getDisplayName());
    }

    @Test
    void anAssertionFailureIsAWrongAnswerAndNeverKeepsItsMessage() {
        List<CaseResult> cases = parse("""
                <testsuite name="GeneratedChallengeTests">
                  <testcase classname="GeneratedChallengeTests" name="caso: negativos" time="0.02">
                    <failure message="expected: &lt;%s&gt; but was: &lt;4&gt;" type="org.opentest4j.AssertionFailedError">
                      org.opentest4j.AssertionFailedError: expected: &lt;%s&gt; but was: &lt;4&gt;
                      at GeneratedChallengeTests.case_negativos(GeneratedChallengeTests.java:31)
                    </failure>
                  </testcase>
                </testsuite>
                """.formatted(SECRET, SECRET));

        CaseResult failed = cases.get(0);
        assertFalse(failed.isPassed());
        assertEquals(CaseFailureKind.WRONG_OUTPUT, failed.getFailureKind());
        assertNull(failed.getErrorLine());
        assertFalse(failed.toString().contains(SECRET));
    }

    @Test
    void aCrashKeepsTheExceptionAndTheStudentsLineButNotTheTestsFrames() {
        List<CaseResult> cases = parse("""
                <testsuite name="GeneratedChallengeTests">
                  <testcase classname="GeneratedChallengeTests" name="caso: lista vacía" time="0.02">
                    <error message="java.lang.reflect.InvocationTargetException" type="java.lang.reflect.InvocationTargetException">
                      java.lang.reflect.InvocationTargetException
                      at java.base/jdk.internal.reflect.DirectMethodHandleAccessor.invoke(DirectMethodHandleAccessor.java:118)
                      at GeneratedChallengeTests.runWithInput(GeneratedChallengeTests.java:40)
                      Caused by: java.lang.ArrayIndexOutOfBoundsException: Index 0 out of bounds for length 0
                      at Main.sumaPares(Main.java:6)
                      at Main.main(Main.java:19)
                    </error>
                  </testcase>
                </testsuite>
                """);

        CaseResult crashed = cases.get(0);
        assertEquals(CaseFailureKind.EXCEPTION, crashed.getFailureKind());
        assertEquals("ArrayIndexOutOfBoundsException", crashed.getExceptionType());
        assertEquals("Main.java", crashed.getErrorFile());
        assertEquals("sumaPares", crashed.getErrorMethod());
        assertEquals(6, crashed.getErrorLine());
        assertFalse(crashed.isPassed());
    }

    private List<CaseResult> parse(String xml) {
        String encoded = Base64.getEncoder().encodeToString(xml.getBytes(StandardCharsets.UTF_8));
        return parser.parse("TEST-GeneratedChallengeTests.xml", encoded);
    }
}
