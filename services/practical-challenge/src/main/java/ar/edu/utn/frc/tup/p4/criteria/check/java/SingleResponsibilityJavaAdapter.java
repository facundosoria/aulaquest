package ar.edu.utn.frc.tup.p4.criteria.check.java;

import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.check.LanguageAdapter;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdEngine;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdResult;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdRule;
import ar.edu.utn.frc.tup.p4.criteria.tool.pmd.PmdUnavailableException;
import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Single responsibility in Java.
 *
 * <p>Every class, enum and record is a unit. A unit breaks the criterion when it declares too many
 * methods ({@code TooManyMethods}, which does not count simple getters and setters), too many mutable
 * fields ({@code TooManyFields}), looks like a god class ({@code GodClass}, which weighs how much it
 * uses data of other classes and how little its methods cooperate) or lives in a file longer than the
 * limit. The score is the percentage of classes that break none of them.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.CompareObjectsWithEquals"})
public final class SingleResponsibilityJavaAdapter implements LanguageAdapter {

    /** Rule id of the file length check, which is not a PMD rule. */
    private static final String FILE_LENGTH_RULE = "FileLength";

    /** Runs PMD. */
    private final PmdEngine engine;

    /**
     * Creates the adapter.
     * @param pmd the engine that runs PMD
     */
    public SingleResponsibilityJavaAdapter(PmdEngine pmd) {
        this.engine = pmd;
    }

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
        List<JavaProject.Span> classes = project.classes();
        if (classes.isEmpty()) {
            return CriterionOutcome.notApplicable("El proyecto no declara clases");
        }
        int methods = input.integer("max_methods");
        int fields = input.integer("max_fields");
        int fileLines = input.integer("max_file_lines");
        List<PmdRule> rules = new ArrayList<>(List.of(
                PmdRule.with("design", "TooManyMethods", "maxmethods", String.valueOf(methods)),
                PmdRule.with("design", "TooManyFields", "maxfields", String.valueOf(fields))));
        if (input.bool("check_god_class")) {
            rules.add(PmdRule.of("design", "GodClass"));
        }
        PmdResult result;
        try {
            result = engine.analyze(project.files(), rules);
        } catch (PmdUnavailableException unavailable) {
            return JavaCriterionSupport.pending(unavailable);
        }
        List<Evidence> findings = new ArrayList<>();
        Set<String> broken = new LinkedHashSet<>();
        result.violations().forEach(violation -> project.classAt(violation.file(), violation.line())
                .ifPresent(type -> {
                    broken.add(key(type));
                    findings.add(new Evidence(violation.file(), violation.line(), violation.rule(),
                            message(violation.rule(), type.name(), methods, fields)));
                }));
        fileLengthFindings(project, classes, fileLines, broken, findings);
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("classes", String.valueOf(classes.size()));
        measures.put("classes_over_a_limit", String.valueOf(broken.size()));
        List<String> interpretation = new ArrayList<>(JavaCriterionSupport.header(result, rules));
        interpretation.add("Límites por clase: " + methods + " métodos (sin getters ni setters simples), "
                + fields + " atributos modificables, " + fileLines + " líneas por archivo"
                + (input.bool("check_god_class") ? ", y que no parezca una clase Dios" : ""));
        interpretation.add("Puntaje: porcentaje de clases que cumplen todos los límites");
        return JavaCriterionSupport.completed(JavaCriterionSupport.proportion(classes.size(), broken.size()),
                findings, interpretation, measures);
    }

    private void fileLengthFindings(JavaProject project, List<JavaProject.Span> classes, int limit,
            Set<String> broken, List<Evidence> findings) {
        for (JavaProject.ParsedFile file : project.parsed()) {
            if (file.lines() > limit) {
                classes.stream().filter(type -> type.file().equals(file.path()) && isOutermost(type, classes))
                        .forEach(type -> broken.add(key(type)));
                findings.add(new Evidence(file.path(), 1, FILE_LENGTH_RULE, "El archivo tiene " + file.lines()
                        + " líneas (máximo " + limit + ")"));
            }
        }
    }

    private boolean isOutermost(JavaProject.Span type, List<JavaProject.Span> classes) {
        return classes.stream().noneMatch(other -> other != type && other.file().equals(type.file())
                && other.begin() <= type.begin() && type.end() <= other.end());
    }

    private String key(JavaProject.Span type) {
        return type.file() + ":" + type.begin();
    }

    private String message(String rule, String type, int methods, int fields) {
        return switch (rule) {
            case "TooManyMethods" -> "La clase '" + type + "' declara más de " + methods + " métodos";
            case "TooManyFields" -> "La clase '" + type + "' tiene más de " + fields + " atributos modificables";
            default -> "La clase '" + type + "' parece concentrar demasiadas responsabilidades (clase Dios)";
        };
    }
}
