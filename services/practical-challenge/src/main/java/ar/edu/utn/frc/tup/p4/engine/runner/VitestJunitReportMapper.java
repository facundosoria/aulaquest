package ar.edu.utn.frc.tup.p4.engine.runner;

import ar.edu.utn.frc.tup.p4.engine.toolchain.JavaScriptProjectLayout;
import ar.edu.utn.frc.tup.p4.sandbox.FileContent;
import org.w3c.dom.Element;
import lombok.NoArgsConstructor;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads Vitest reports without trusting paths or exposing assertion data.
 */
@NoArgsConstructor
public final class VitestJunitReportMapper {
    /** JUnit element that represents one case. */
    private static final String TEST_CASE_TAG = "testcase";
    /** Suite error count attribute. */
    private static final String ERROR_COUNT_ATTRIBUTE = "errors";
    /** Suite or case name attribute. */
    private static final String NAME_ATTRIBUTE = "name";

    /** Maximum decoded report size. */
    public static final int MAX_BYTES = 1_500_000;
    /** Maximum reported cases, including skipped cases. */
    public static final int MAX_CASES = 10_000;

    /**
     * Maps a bounded report against the instructor's trusted suite paths.
     * @param xml decoded report
     * @param tests instructor files, whose paths determine visibility
     * @return uncalibrated result; load failures are compilation errors
     */
    public RunnerResult parse(byte[] xml, List<FileContent> tests) {
        if (xml.length > MAX_BYTES) {
            throw new IllegalArgumentException("Vitest report exceeds the size limit");
        }
        try {
            Element root = secureFactory().newDocumentBuilder().parse(new ByteArrayInputStream(xml))
                    .getDocumentElement();
            if (!List.of("testsuites", "testsuite").contains(root.getTagName())) {
                throw new IllegalArgumentException("Invalid Vitest report root");
            }
            NodeList nodes = root.getElementsByTagName(TEST_CASE_TAG);
            if (nodes.getLength() > MAX_CASES) {
                throw new IllegalArgumentException("Vitest report exceeds the case limit");
            }
            if (hasLoadError(root)) {
                return RunnerResult.of("Vitest could not load a test suite", List.of());
            }
            List<CaseResult> cases = new ArrayList<>();
            Set<String> reportedSuites = new HashSet<>();
            for (int index = 0; index < nodes.getLength(); index++) {
                Element test = (Element) nodes.item(index);
                reportedSuites.add(trustedSuite(test, tests));
                if (test.getElementsByTagName("skipped").getLength() == 0) {
                    cases.add(toCase(test, tests, index));
                }
            }
            if (!reportedSuites.containsAll(expectedSuites(tests))) {
                // A suite left out would let the rest be graded alone.
                return RunnerResult.of("Vitest did not run every instructor test suite", List.of());
            }
            return RunnerResult.fromSandbox(null, cases, null);
        } catch (SAXException | IOException | ParserConfigurationException broken) {
            throw new IllegalArgumentException("Cannot read the Vitest report", broken);
        }
    }

    private Set<String> expectedSuites(List<FileContent> tests) {
        Set<String> suites = new HashSet<>();
        for (FileContent test : tests) {
            if (JavaScriptProjectLayout.INSTANCE.isTestSourceName(test.getPath())) {
                suites.add(test.getPath().replace('\\', '/'));
            }
        }
        return suites;
    }

    private DocumentBuilderFactory secureFactory() throws ParserConfigurationException {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setAttribute("jdk.xml.maxElementDepth", "64");
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);
        return factory;
    }

    private boolean hasLoadError(Element root) {
        if (!root.getAttribute(ERROR_COUNT_ATTRIBUTE).isBlank() && !"0".equals(root.getAttribute(ERROR_COUNT_ATTRIBUTE))) {
            return true;
        }
        NodeList reported = root.getElementsByTagName(TEST_CASE_TAG);
        for (int index = 0; index < reported.getLength(); index++) {
            Element test = (Element) reported.item(index);
            if (firstFailure(test) != null && test.getAttribute(NAME_ATTRIBUTE).equals(test.getAttribute("classname"))) {
                return true;
            }
        }
        if (root.getElementsByTagName(TEST_CASE_TAG).getLength() == 0
                && root.getElementsByTagName("failure").getLength() > 0) {
            return true;
        }
        NodeList suites = root.getElementsByTagName("testsuite");
        if ("testsuite".equals(root.getTagName()) && suiteFailedToLoad(root)) {
            return true;
        }
        for (int index = 0; index < suites.getLength(); index++) {
            if (suiteFailedToLoad((Element) suites.item(index))) {
                return true;
            }
        }
        return false;
    }

    private boolean suiteFailedToLoad(Element suite) {
        return suite.getElementsByTagName(TEST_CASE_TAG).getLength() == 0
                && (!"0".equals(suite.getAttribute(ERROR_COUNT_ATTRIBUTE)) && !suite.getAttribute(ERROR_COUNT_ATTRIBUTE).isBlank()
                || suite.getElementsByTagName("failure").getLength() > 0
                || suite.getElementsByTagName("error").getLength() > 0);
    }

    private CaseResult toCase(Element test, List<FileContent> tests, int index) {
        String suite = trustedSuite(test, tests);
        boolean hidden = suite.startsWith(JavaScriptProjectLayout.INSTANCE.hiddenTestsRoot() + "/");
        Element failure = firstFailure(test);
        CaseFailureKind kind = failure == null ? null : failureKind(failure);
        return CaseResult.builder().caseId(suite + "#" + test.getAttribute(NAME_ATTRIBUTE) + "#" + index)
                .suite(suite).visibility(hidden ? SuiteVisibility.SCORE : SuiteVisibility.TESTS)
                .displayName(hidden ? null : test.getAttribute(NAME_ATTRIBUTE))
                .passed(failure == null).failureKind(kind).timedOut(kind == CaseFailureKind.TIMEOUT)
                .timeUnknown(true).build();
    }

    private String trustedSuite(Element test, List<FileContent> tests) {
        String reported = test.getAttribute("classname").replace('\\', '/');
        String parent = ((Element) test.getParentNode()).getAttribute(NAME_ATTRIBUTE).replace('\\', '/');
        return tests.stream().map(FileContent::getPath).map(path -> path.replace('\\', '/'))
                .filter(path -> reported.equals(path) || reported.endsWith("/" + path)
                        || parent.equals(path) || parent.endsWith("/" + path))
                .sorted(Comparator.comparingInt(String::length).reversed())
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Vitest reported an unknown suite"));
    }

    private Element firstFailure(Element test) {
        for (String name : List.of("failure", "error")) {
            NodeList failures = test.getElementsByTagName(name);
            if (failures.getLength() > 0) {
                return (Element) failures.item(0);
            }
        }
        return null;
    }

    private CaseFailureKind failureKind(Element failure) {
        String type = failure.getAttribute("type");
        if ("TimeoutError".equals(type) || failure.getAttribute("message").startsWith("Test timed out in")) {
            return CaseFailureKind.TIMEOUT;
        }
        return type.startsWith("AssertionError") ? CaseFailureKind.WRONG_OUTPUT : CaseFailureKind.EXCEPTION;
    }
}
