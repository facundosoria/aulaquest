package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.runner.StackTraceParser.Crash;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StackTraceParserTest {

    private static final String TRACE = """
            Exception in thread "main" java.lang.ArrayIndexOutOfBoundsException: Index 5 out of bounds for length 3
            \tat java.base/java.util.Arrays.copyOf(Arrays.java:3481)
            \tat Main.sumaPares(Main.java:14)
            \tat Main.main(Main.java:22)
            """;

    @Test
    void keepsTheSimpleExceptionNameAndTheInnermostStudentFrame() {
        Crash crash = StackTraceParser.parse(TRACE, Set.of("Main.java")).orElseThrow();

        assertEquals("ArrayIndexOutOfBoundsException", crash.exceptionType());
        assertEquals("Main.java", crash.file());
        assertEquals("sumaPares", crash.method());
        assertEquals(14, crash.line());
    }

    @Test
    void neverKeepsTheExceptionMessage() {
        Crash crash = StackTraceParser.parse(TRACE, Set.of("Main.java")).orElseThrow();

        assertFalse(crash.toString().contains("Index 5"));
    }

    @Test
    void discardsFramesOfFilesThatAreNotTheStudents() {
        String trace = """
                Exception in thread "main" java.lang.IllegalStateException: boom
                \tat org.junit.jupiter.api.Assertions.fail(Assertions.java:10)
                \tat Helper.help(Helper.java:3)
                """;

        Optional<Crash> crash = StackTraceParser.parse(trace, Set.of("Main.java"));

        assertEquals("IllegalStateException", crash.orElseThrow().exceptionType());
        assertNull(crash.get().line());
        assertNull(crash.get().file());
    }

    @Test
    void readsTheCauseWhenAReflectiveCallWrapsTheRealException() {
        String trace = """
                java.lang.reflect.InvocationTargetException
                \tat java.base/jdk.internal.reflect.DirectMethodHandleAccessor.invoke(DirectMethodHandleAccessor.java:118)
                \tat GeneratedChallengeTests.runWithInput(GeneratedChallengeTests.java:40)
                Caused by: java.lang.ArithmeticException: / by zero
                \tat Main.divide(Main.java:8)
                \tat Main.main(Main.java:15)
                """;

        Crash crash = StackTraceParser.parseDiscardingFramework(trace, "GeneratedChallengeTests").orElseThrow();

        assertEquals("ArithmeticException", crash.exceptionType());
        assertEquals("Main.java", crash.file());
        assertEquals(8, crash.line());
        assertEquals("divide", crash.method());
    }

    @Test
    void readsTheLineOfAThreadDumpOfAStuckProgram() {
        String dump = """
                "main" #1 [1234] prio=5 os_prio=0 cpu=4012ms
                   java.lang.Thread.State: RUNNABLE
                \tat Main.spin(Main.java:11)
                \tat Main.main(Main.java:19)
                """;

        Crash crash = StackTraceParser.parse(dump, Set.of("Main.java")).orElseThrow();

        assertNull(crash.exceptionType());
        assertEquals(11, crash.line());
        assertEquals("spin", crash.method());
    }

    @Test
    void anUnderstandableLambdaFrameNamesTheEnclosingMethod() {
        String trace = """
                Exception in thread "main" java.lang.NullPointerException
                \tat Main.lambda$sumaPares$0(Main.java:9)
                """;

        assertEquals("sumaPares", StackTraceParser.parse(trace, Set.of("Main.java")).orElseThrow().method());
    }

    @Test
    void genericExceptionsAreCrashesToo() {
        String frame = "\n\tat Main.sumaPares(Main.java:9)";
        for (String name : new String[] {"java.lang.Exception", "java.lang.Error", "java.lang.Throwable",
                "Exception", "Error", "Throwable"}) {
            Crash crash = StackTraceParser.parse(name + ": the message" + frame, Set.of("Main.java")).orElseThrow();

            assertEquals(name.substring(name.lastIndexOf('.') + 1), crash.exceptionType(), name);
            assertEquals(9, crash.line(), name);
            assertEquals("sumaPares", crash.method(), name);
        }
    }

    @Test
    void aGenericNameInsideAWordIsNotAnException() {
        assertTrue(StackTraceParser.parse("Errors found: 3", Set.of("Main.java")).isEmpty());
        assertTrue(StackTraceParser.parse("Exceptional output", Set.of("Main.java")).isEmpty());
    }

    @Test
    void nothingToReadGivesNothing() {
        assertTrue(StackTraceParser.parse("", Set.of("Main.java")).isEmpty());
        assertTrue(StackTraceParser.parse(null, Set.of("Main.java")).isEmpty());
        assertTrue(StackTraceParser.parse("just some output", Set.of("Main.java")).isEmpty());
    }
}
