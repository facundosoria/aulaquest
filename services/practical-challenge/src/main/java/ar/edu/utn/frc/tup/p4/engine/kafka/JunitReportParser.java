package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.engine.runner.CaseFailureKind;
import ar.edu.utn.frc.tup.p4.engine.runner.CaseResult;
import ar.edu.utn.frc.tup.p4.engine.runner.StackTraceParser;

import lombok.NoArgsConstructor;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the JUnit/Surefire reports the sandbox attaches to a result: only the
 * {@code TEST-*.xml} files count, and each {@code testcase} becomes one
 * {@link CaseResult}. Uses the XML parser of the JDK, hardened against external
 * entities, and {@link Base64}. Not a bean: {@link SandboxResultAdapter} owns it.
 */
@NoArgsConstructor
@SuppressWarnings("PMD.CommentSize")
public class JunitReportParser {

    /**
     * Name pattern of a JUnit report.
     */
    private static final String REPORT_PREFIX = "TEST-";

    /**
     * Extension of a JUnit report.
     */
    private static final String REPORT_SUFFIX = ".xml";

    /**
     * Separates the class from the method in a case id.
     */
    private static final String CLASS_METHOD_SEPARATOR = "#";

    /**
     * A report name that is just the test method, which means the test has
     * no {@code @DisplayName}.
     */
    private static final Pattern METHOD_NAME = Pattern.compile("^([\\w$]+)\\(.*\\)$");

    /**
     * Milliseconds in a second, the unit change of the {@code time} attribute.
     */
    private static final double MILLIS_PER_SECOND = 1000.0;

    /**
     * Longest report accepted, in base64 characters (about 1.5 MB once decoded).
     * A larger one is refused before it is decoded or parsed, so a hostile or
     * broken run cannot exhaust the memory of the consumer.
     */
    static final int MAX_REPORT_CHARS = 2_000_000;

    /**
     * Most test cases accepted in one report.
     */
    static final int MAX_CASES = 10_000;

    /**
     * Whether a file of the result is a JUnit report.
     * @param name the file name
     * @return {@code true} for {@code TEST-*.xml}
     */
    public boolean isReport(String name) {
        return name != null && name.startsWith(REPORT_PREFIX) && name.endsWith(REPORT_SUFFIX);
    }

    /**
     * Decodes and reads a report.
     * @param name the file name, for the error message
     * @param base64Content the content of the file, in base64
     * @return the cases of the report, the skipped ones left out
     * @throws InvalidSandboxResultException if the content is not base64 or not XML
     */
    public List<CaseResult> parse(String name, String base64Content) {
        if (base64Content == null) {
            throw new InvalidSandboxResultException("The report " + name + " has no content");
        }
        if (base64Content.length() > MAX_REPORT_CHARS) {
            throw new InvalidSandboxResultException("The report " + name + " is larger than " + MAX_REPORT_CHARS
                    + " characters");
        }
        try {
            byte[] xml = Base64.getMimeDecoder().decode(base64Content);
            Document document = secureFactory().newDocumentBuilder().parse(new ByteArrayInputStream(xml));
            return casesOf(document.getElementsByTagName("testcase"));
        } catch (IllegalArgumentException | SAXException | IOException | ParserConfigurationException broken) {
            throw new InvalidSandboxResultException("The report " + name + " cannot be read", broken);
        }
    }

    private DocumentBuilderFactory secureFactory() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        return factory;
    }

    private List<CaseResult> casesOf(NodeList testCases) {
        if (testCases.getLength() > MAX_CASES) {
            throw new InvalidSandboxResultException("The report has more than " + MAX_CASES + " test cases");
        }
        List<CaseResult> cases = new ArrayList<>();
        for (int index = 0; index < testCases.getLength(); index++) {
            Element testCase = (Element) testCases.item(index);
            if (!hasChild(testCase, "skipped")) {
                cases.add(toCase(testCase));
            }
        }
        return cases;
    }

    private CaseResult toCase(Element testCase) {
        boolean crashed = hasChild(testCase, "error");
        boolean failed = hasChild(testCase, "failure") || crashed;
        OptionalLong millis = millisOf(testCase.getAttribute("time"));
        CaseResult.CaseResultBuilder builder = CaseResult.builder()
                .caseId(testCase.getAttribute("classname") + CLASS_METHOD_SEPARATOR + testCase.getAttribute("name"))
                .displayName(displayNameOf(testCase.getAttribute("name")))
                .passed(!failed)
                .executionTimeMs(millis.orElse(0))
                .timeUnknown(millis.isEmpty())
                .timedOut(false);
        if (crashed) {
            addCrash(builder, testCase);
        } else if (failed) {
            builder.failureKind(CaseFailureKind.WRONG_OUTPUT);
        }
        return builder.build();
    }

    /**
     * Keeps of a crash only the exception's simple name and the student's
     * innermost frame. The assertion message and the test's own frames are
     * never read, so no expected value can leak through here.
     *
     * @param builder the case being built
     * @param testCase the report element of the case
     */
    private void addCrash(CaseResult.CaseResultBuilder builder, Element testCase) {
        String trace = testCase.getElementsByTagName("error").item(0).getTextContent();
        Optional<StackTraceParser.Crash> crash = StackTraceParser.parseDiscardingFramework(trace,
                testCase.getAttribute("classname"));
        if (crash.isEmpty() || crash.get().exceptionType() == null) {
            builder.failureKind(CaseFailureKind.WRONG_OUTPUT);
            return;
        }
        builder.failureKind(CaseFailureKind.EXCEPTION)
                .exceptionType(crash.get().exceptionType())
                .errorFile(crash.get().file())
                .errorMethod(crash.get().method())
                .errorLine(crash.get().line());
    }

    private String displayNameOf(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        Matcher method = METHOD_NAME.matcher(name.strip());
        return method.matches() ? method.group(1).replace('_', ' ') : name.strip();
    }

    private boolean hasChild(Element testCase, String tag) {
        return testCase.getElementsByTagName(tag).getLength() > 0;
    }

    /**
     * Reads the {@code time} attribute. A missing, malformed or negative time is unknown,
     * never zero: zero would read as a perfect performance.
     * @param seconds the attribute value, empty when the attribute is missing
     * @return the time in milliseconds, or empty when it is unknown
     */
    private OptionalLong millisOf(String seconds) {
        try {
            double value = Double.parseDouble(seconds.replace(",", ""));
            if (Double.isNaN(value) || Double.isInfinite(value) || value < 0) {
                return OptionalLong.empty();
            }
            return OptionalLong.of(Math.round(value * MILLIS_PER_SECOND));
        } catch (NumberFormatException noTime) {
            return OptionalLong.empty();
        }
    }
}
