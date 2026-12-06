package ar.edu.utn.frc.tup.p4.engine.runner;

import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the crash of a student's program out of its stack trace (or a
 * thread dump) keeping only what is safe and useful to show: the simple name
 * of the exception and the innermost frame that belongs to the student's own
 * code. Frames of JUnit, the JDK and the engine are discarded, and the
 * exception message is never kept because it may echo test data.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidInstantiatingObjectsInLoops"})
public final class StackTraceParser {

    /**
     * The line that names an exception, in a stack trace or after "Caused by:".
     * The name may carry a prefix ({@code IllegalStateException},
     * {@code java.io.IOException}) or be one of the generic types on its own
     * ({@code Exception}, {@code Error}, {@code Throwable}, plain or
     * qualified as in {@code java.lang.Exception}).
     */
    private static final Pattern EXCEPTION_LINE = Pattern.compile(
            "^[ \t]*(?:Exception in thread \"[^\"]*\" |Caused by: )?"
                    + "((?:[\\w$]+\\.)*[\\w$]*(?:Exception|Error|Throwable))\\b",
            Pattern.MULTILINE);

    /**
     * Exception that only wraps the one the student's code threw, as
     * happens when a test calls the solution by reflection.
     */
    private static final String WRAPPER_EXCEPTION = "InvocationTargetException";

    /**
     * Group of {@link #FRAME} with the class name.
     */
    private static final int CLASS_GROUP = 1;

    /**
     * Group of {@link #FRAME} with the method name.
     */
    private static final int METHOD_GROUP = 2;

    /**
     * Group of {@link #FRAME} with the file name.
     */
    private static final int FILE_GROUP = 3;

    /**
     * Group of {@link #FRAME} with the line.
     */
    private static final int LINE_GROUP = 4;

    /**
     * A frame of a stack trace with a source file and a line.
     */
    private static final Pattern FRAME = Pattern.compile(
            "\\bat\\s+((?:[\\w$<>]+\\.)*[\\w$<>]+)\\.([\\w$<>]+)\\(([\\w$]+\\.java):(\\d+)\\)");

    /**
     * Prefix the compiler gives to the method of a lambda.
     */
    private static final String LAMBDA_PREFIX = "lambda$";

    /**
     * Packages whose frames are never the student's.
     */
    private static final String[] FRAMEWORK_PREFIXES = {
        "org.junit.", "java.", "javax.", "jdk.", "sun.", "com.sun.", "org.apache."
    };

    private StackTraceParser() {
    }

    /**
     * Reads a crash from a trace, trusting only frames in the given files.
     * @param trace stack trace, or a thread dump
     * @param studentFiles base names of the student's source files (e.g. {@code Main.java})
     * @return the crash, empty when the text has neither an exception nor a student frame
     */
    public static Optional<Crash> parse(String trace, Set<String> studentFiles) {
        return parse(trace, frame -> studentFiles.contains(frame.file()));
    }

    /**
     * Reads a crash from a trace when the student's files are not known,
     * discarding the frames of the framework and of the given test class.
     * @param trace stack trace
     * @param testClassName class of the test, whose frames are never shown
     * @return the crash, empty when the text has neither an exception nor a usable frame
     */
    public static Optional<Crash> parseDiscardingFramework(String trace, String testClassName) {
        return parse(trace, frame -> !isFramework(frame.className(), testClassName));
    }

    private static Optional<Crash> parse(String trace, Predicate<Frame> isStudentFrame) {
        if (trace == null || trace.isBlank()) {
            return Optional.empty();
        }
        String exceptionType = exceptionTypeOf(trace);
        Optional<Frame> frame = firstFrame(trace, isStudentFrame);
        if (exceptionType == null && frame.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Crash(exceptionType,
                frame.map(Frame::file).orElse(null),
                frame.map(Frame::method).orElse(null),
                frame.map(Frame::line).orElse(null)));
    }

    private static String exceptionTypeOf(String trace) {
        Matcher matcher = EXCEPTION_LINE.matcher(trace);
        while (matcher.find()) {
            String qualified = matcher.group(1);
            String simpleName = qualified.substring(qualified.lastIndexOf('.') + 1);
            if (!WRAPPER_EXCEPTION.equals(simpleName)) {
                return simpleName;
            }
        }
        return null;
    }

    private static Optional<Frame> firstFrame(String trace, Predicate<Frame> isStudentFrame) {
        Matcher matcher = FRAME.matcher(trace);
        while (matcher.find()) {
            Frame frame = new Frame(matcher.group(CLASS_GROUP),
                    methodNameOf(matcher.group(METHOD_GROUP), matcher.group(CLASS_GROUP)),
                    matcher.group(FILE_GROUP), Integer.valueOf(matcher.group(LINE_GROUP)));
            if (isStudentFrame.test(frame)) {
                return Optional.of(frame);
            }
        }
        return Optional.empty();
    }

    private static String methodNameOf(String method, String className) {
        if (method.startsWith(LAMBDA_PREFIX)) {
            String[] parts = method.split("\\$");
            return parts.length > 1 ? parts[1] : method;
        }
        return "<init>".equals(method) ? className.substring(className.lastIndexOf('.') + 1) : method;
    }

    private static boolean isFramework(String className, String testClassName) {
        if (className.equals(testClassName)) {
            return true;
        }
        for (String prefix : FRAMEWORK_PREFIXES) {
            if (className.startsWith(prefix)) {
                return true;
            }
        }
        return className.startsWith("Generated") || className.endsWith("Test") || className.endsWith("Tests");
    }

    /**
     * What a crash tells about the student's code.
     *
     * @param exceptionType simple name of the exception, or {@code null}
     * @param file student's file of the innermost student frame, or {@code null}
     * @param method student's method of that frame, or {@code null}
     * @param line line of that frame, or {@code null}
     */
    public record Crash(String exceptionType, String file, String method, Integer line) {
    }

    /**
     * One frame of a stack trace.
     *
     * @param className class of the frame
     * @param method method of the frame
     * @param file source file of the frame
     * @param line line of the frame
     */
    private record Frame(String className, String method, String file, Integer line) {
    }
}
