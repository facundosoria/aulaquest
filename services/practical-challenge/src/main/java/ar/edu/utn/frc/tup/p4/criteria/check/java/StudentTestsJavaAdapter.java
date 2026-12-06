package ar.edu.utn.frc.tup.p4.criteria.check.java;

import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.LanguageAdapter;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import com.github.javaparser.ast.body.MethodDeclaration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tests written by the student, in Java: the methods annotated as a JUnit test. The hidden tests of the
 * instructor never reach the engine, so every test found is the student's own. The criterion counts the
 * tests, not their quality: the score is {@code min(1, tests / minimum)}.
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CommentSize"})
public final class StudentTestsJavaAdapter implements LanguageAdapter {

    /** Rule id of a missing test. */
    private static final String RULE = "minimum_not_met";

    /** Annotations that mark a method as a test, by simple name. */
    private static final Set<String> TEST_ANNOTATIONS = Set.of("Test", "ParameterizedTest", "RepeatedTest",
            "TestFactory", "TestTemplate");

    /** Percentage base. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Decimal places of a score. */
    private static final int SCALE = 2;

    /**
     * {@inheritDoc}
     */
    @Override
    public ProgrammingLanguage language() {
        return ProgrammingLanguage.JAVA;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Applicability applicability() {
        return Applicability.APPLICABLE;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String note() {
        return "";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public CriterionOutcome run(CheckInput input) {
        JavaProject project = JavaProject.of(input.files());
        if (project.isEmpty()) {
            return CriterionOutcome.notApplicable(JavaCriterionSupport.NO_JAVA);
        }
        int minimum = input.integer("min_tests");
        int tests = 0;
        int testFiles = 0;
        for (JavaProject.ParsedFile file : project.parsed()) {
            int inFile = (int) file.unit().findAll(MethodDeclaration.class).stream()
                    .filter(method -> method.getAnnotations().stream()
                            .anyMatch(annotation -> TEST_ANNOTATIONS.contains(annotation.getNameAsString())))
                    .count();
            tests += inFile;
            testFiles += inFile > 0 ? 1 : 0;
        }
        BigDecimal score = HUNDRED.multiply(BigDecimal.valueOf(Math.min(tests, minimum)))
                .divide(BigDecimal.valueOf(minimum), SCALE, RoundingMode.HALF_UP);
        List<Evidence> findings = tests >= minimum ? List.of() : List.of(new Evidence(null, null, RULE,
                "Se pedían al menos " + minimum + " pruebas escritas por el alumno y hay " + tests));
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("tests", String.valueOf(tests));
        measures.put("test_files", String.valueOf(testFiles));
        List<String> interpretation = List.of(
                "Se cuentan los métodos con @Test, @ParameterizedTest, @RepeatedTest, @TestFactory o @TestTemplate "
                        + "en los " + project.parsed().size() + " archivos Java entregados",
                "Los tests ocultos del docente no llegan al motor: lo que se cuenta es del alumno",
                "Se cuentan las pruebas, no su calidad. Puntaje: porcentaje del mínimo (" + minimum + ") que se alcanza");
        return CriterionOutcome.completed(score, Applicability.APPLICABLE, findings, interpretation, measures,
                JavaProject.TOOL, JavaProject.version());
    }
}
