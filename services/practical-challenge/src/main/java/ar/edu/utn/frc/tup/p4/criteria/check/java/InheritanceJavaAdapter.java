package ar.edu.utn.frc.tup.p4.criteria.check.java;

import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.LanguageAdapter;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Inheritance and polymorphism in Java, read from the syntax tree with JavaParser.
 *
 * <p>The rubric asks for a minimum of four things: interfaces, abstract classes, classes that extend
 * another class and types that implement an interface. Each minimum that is greater than zero is a
 * requirement scored by how much of it is met ({@code min(1, found / minimum)}); the score is the mean of
 * the requirements. A rubric that asks for none leaves the criterion not applicable.
 */
@SuppressWarnings({"PMD.AtLeastOneConstructor", "PMD.CognitiveComplexity", "PMD.CommentSize"})
public final class InheritanceJavaAdapter implements LanguageAdapter {

    /** Rule id of an unmet requirement. */
    private static final String RULE = "minimum_not_met";

    /** Percentage base. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Decimal places of a score. */
    private static final int SCALE = 2;

    /** Precision of the mean before rounding. */
    private static final int PRECISION = 10;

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
        Counts counts = count(project);
        List<Requirement> requirements = List.of(
                new Requirement("interfaces", "interfaces", input.integer("min_interfaces"), counts.interfaces()),
                new Requirement("abstract_classes", "clases abstractas", input.integer("min_abstract_classes"),
                        counts.abstractClasses()),
                new Requirement("subclasses", "clases que heredan de otra", input.integer("min_subclasses"),
                        counts.subclasses()),
                new Requirement("implementations", "tipos que implementan una interfaz",
                        input.integer("min_implementations"), counts.implementations()));
        List<Requirement> active = requirements.stream().filter(requirement -> requirement.minimum() > 0).toList();
        if (active.isEmpty()) {
            return CriterionOutcome.notApplicable("La rúbrica no pide ningún mínimo de herencia o polimorfismo");
        }
        BigDecimal sum = BigDecimal.ZERO;
        List<Evidence> findings = new ArrayList<>();
        for (Requirement requirement : active) {
            sum = sum.add(requirement.fraction());
            if (requirement.found() < requirement.minimum()) {
                findings.add(new Evidence(null, null, RULE, "Se pedían al menos " + requirement.minimum() + " "
                        + requirement.label() + " y hay " + requirement.found()));
            }
        }
        BigDecimal score = HUNDRED.multiply(sum).divide(BigDecimal.valueOf(active.size()), PRECISION,
                RoundingMode.HALF_UP).setScale(SCALE, RoundingMode.HALF_UP);
        Map<String, String> measures = new LinkedHashMap<>();
        requirements.forEach(requirement -> measures.put(requirement.id(), String.valueOf(requirement.found())));
        List<String> interpretation = List.of(
                "Se leyó la estructura de " + project.parsed().size() + " archivos Java con JavaParser; el código "
                        + "no se ejecuta",
                "Cada mínimo mayor que cero es un requisito; se puntúa cuánto se cumple y el puntaje es el promedio",
                "Una clase que hereda de cualquier otra (incluidas las del JDK) cuenta como herencia");
        return CriterionOutcome.completed(score, Applicability.APPLICABLE, findings, interpretation, measures,
                JavaProject.TOOL, JavaProject.version());
    }

    private Counts count(JavaProject project) {
        int interfaces = 0;
        int abstractClasses = 0;
        int subclasses = 0;
        int implementations = 0;
        for (JavaProject.Span span : project.types()) {
            TypeDeclaration<?> type = (TypeDeclaration<?>) span.node();
            if (type instanceof ClassOrInterfaceDeclaration declaration) {
                if (declaration.isInterface()) {
                    interfaces++;
                } else {
                    abstractClasses += declaration.isAbstract() ? 1 : 0;
                    subclasses += declaration.getExtendedTypes().isEmpty() ? 0 : 1;
                    implementations += declaration.getImplementedTypes().isEmpty() ? 0 : 1;
                }
            } else if (type instanceof EnumDeclaration declaration) {
                implementations += declaration.getImplementedTypes().isEmpty() ? 0 : 1;
            } else if (type instanceof RecordDeclaration declaration) {
                implementations += declaration.getImplementedTypes().isEmpty() ? 0 : 1;
            }
        }
        return new Counts(interfaces, abstractClasses, subclasses, implementations);
    }

    // What the project declares.
    private record Counts(int interfaces, int abstractClasses, int subclasses, int implementations) {
    }

    // A minimum the rubric asks for and what the project has.
    private record Requirement(String id, String label, int minimum, int found) {

        BigDecimal fraction() {
            return minimum == 0 ? BigDecimal.ONE : BigDecimal.valueOf(Math.min(found, minimum))
                    .divide(BigDecimal.valueOf(minimum), PRECISION, RoundingMode.HALF_UP);
        }
    }
}
