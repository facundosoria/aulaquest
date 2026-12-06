package ar.edu.utn.frc.tup.p4.publication.infrastructure;

import ar.edu.utn.frc.tup.p4.composition.application.SuiteToComponentDerivation;
import ar.edu.utn.frc.tup.p4.composition.domain.EvaluationDocument;
import ar.edu.utn.frc.tup.p4.publication.domain.PublicationDiagnostic;
import ar.edu.utn.frc.tup.p4.workspace.domain.WorkspaceFile;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Catches hidden tests that cannot grade anything, before the challenge is published: a hidden Java test that is not
 * valid Java makes the compiler reject every attempt (the student gets 0 with no explanation), and in a composed
 * template a hidden test outside {@code tests/components/<id>/} (a Java test under {@code tests/src/}, a C#
 * project under {@code tests/hidden/}) is never copied into the component, so the selected
 * suite finds no tests and the attempt ends in a grading infrastructure error.
 */
@SuppressWarnings("PMD.CommentSize")
final class HiddenTestsLayoutCheck {

    /** Code of a hidden Java test that does not parse. */
    static final String HIDDEN_TEST_SYNTAX = "HIDDEN_TEST_SYNTAX_ERROR";

    /** Code of a hidden test of a composed template that no component receives. */
    static final String HIDDEN_TEST_OUTSIDE_COMPONENT = "HIDDEN_TEST_OUTSIDE_COMPONENT";

    /** Prefix of every hidden test path. */
    private static final String TESTS_PREFIX = "tests/";
    /** Source folder of the classic Java layout. */
    private static final String CLASSIC_LAYOUT = "tests/src/";
    /** Folder of the classic C# layout. */
    private static final String CSHARP_CLASSIC_LAYOUT = "tests/hidden/";
    /** Prefix of the reference solution paths. */
    private static final String REFERENCE_PREFIX = "tests/reference/";
    /** Extension of a Java source file. */
    private static final String JAVA_EXTENSION = ".java";

    private HiddenTestsLayoutCheck() {
    }

    /**
     * Checks the hidden tests of the template that would be frozen.
     * @param files the template files, hidden tests included
     * @return the diagnostics, empty when every hidden test can be compiled and reaches its component
     */
    static List<PublicationDiagnostic> problems(List<WorkspaceFile> files) {
        boolean composed = files.stream().anyMatch(file -> EvaluationDocument.PATH.equals(file.path()));
        boolean componentGraded = composed && !SuiteToComponentDerivation.selectedComponents(files).isEmpty();
        JavaParser parser = new JavaParser(new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21));
        List<PublicationDiagnostic> problems = new ArrayList<>();
        for (WorkspaceFile file : files) {
            String path = file.path();
            if (path == null || !path.startsWith(TESTS_PREFIX) || path.startsWith(REFERENCE_PREFIX)) {
                continue;
            }
            layoutProblem(path, composed, componentGraded).ifPresent(problems::add);
            syntaxProblem(parser, file).ifPresent(problems::add);
        }
        return problems;
    }

    private static Optional<PublicationDiagnostic> layoutProblem(String path, boolean composed,
            boolean componentGraded) {
        if (composed && path.startsWith(CLASSIC_LAYOUT)) {
            return Optional.of(new PublicationDiagnostic(HIDDEN_TEST_OUTSIDE_COMPONENT, null,
                    path + " is not under tests/components/<component id>/, so no component receives it "
                            + "and the suite that selects it finds no tests; move it under the component."));
        }
        if (componentGraded && path.startsWith(CSHARP_CLASSIC_LAYOUT) && isCSharpProjectFile(path)) {
            return Optional.of(new PublicationDiagnostic(HIDDEN_TEST_OUTSIDE_COMPONENT, null,
                    path + " is not under tests/components/<component id>/hidden/, so no component receives it "
                            + "and the suite that selects it finds no tests; move the private test project "
                            + "(tests, HiddenTests.csproj and packages.lock.json) under the component."));
        }
        return Optional.empty();
    }

    private static Optional<PublicationDiagnostic> syntaxProblem(JavaParser parser, WorkspaceFile file) {
        if (!file.path().endsWith(JAVA_EXTENSION) || file.content() == null) {
            return Optional.empty();
        }
        ParseResult<CompilationUnit> parsed = parser.parse(file.content());
        if (parsed.isSuccessful()) {
            return Optional.empty();
        }
        return Optional.of(new PublicationDiagnostic(HIDDEN_TEST_SYNTAX, null,
                file.path() + " is not valid Java" + line(parsed)
                        + ", so every attempt would fail to compile; fix the hidden test."));
    }

    private static boolean isCSharpProjectFile(String path) {
        return path.endsWith(".cs") || path.endsWith(".csproj") || path.endsWith("packages.lock.json");
    }

    /**
     * The line of the first syntax problem (the parser message is not shown).
     * @param parsed result of parsing a hidden test
     * @return {@code " (line N)"}, or an empty text when it has no location
     */
    private static String line(ParseResult<CompilationUnit> parsed) {
        return parsed.getProblems().get(0).getLocation()
                .flatMap(location -> location.toRange())
                .map(range -> " (line " + range.begin.line + ")").orElse("");
    }
}
