package ar.edu.utn.frc.tup.p4.criteria.check.js;

import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;
import ar.edu.utn.frc.tup.p4.engine.staticanalysis.js.JsProject;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The measurement of every criterion for JavaScript, read from the tree-sitter syntax tree. The units and the
 * score functions are the same as in Java; what JavaScript does not have is left out and said in the evidence.
 */
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize", "PMD.GodClass", "PMD.TooManyMethods"})
public final class JsCriteria {

    /** Percentage base. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Decimal places of a score. */
    private static final int SCALE = 2;

    /** Points an error handling problem costs. */
    private static final int ERROR_POINTS = 25;

    /** Points a debugging leftover costs. */
    private static final int DEBUG_POINTS = 10;

    /** Convention of the names of classes. */
    private static final Pattern PASCAL_CASE = Pattern.compile("[A-Z][A-Za-z0-9]*");

    /** Convention of the names of everything else. */
    private static final Pattern CAMEL_CASE = Pattern.compile("_*[a-z][A-Za-z0-9]*");

    /** Convention of constants. */
    private static final Pattern CONSTANT_CASE = Pattern.compile("[A-Z][A-Z0-9_]*");

    private JsCriteria() {
    }

    /**
     * Short and simple functions.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome shortFunctions(CheckInput input, JsProject project) {
        List<JsProject.JsFunction> functions = project.functions();
        if (functions.isEmpty()) {
            return CriterionOutcome.notApplicable("El proyecto no declara funciones con nombre");
        }
        int statements = input.integer("max_statements");
        int nesting = input.integer("max_nesting");
        int params = input.integer("max_params");
        int complexity = input.integer("max_complexity");
        List<Evidence> findings = new ArrayList<>();
        Set<String> broken = new LinkedHashSet<>();
        for (JsProject.JsFunction function : functions) {
            String key = function.file() + ":" + function.line();
            if (function.statements() + 1 > statements) {
                broken.add(key);
                findings.add(new Evidence(function.file(), function.line(), "statement_count", "La función '"
                        + function.name() + "' tiene " + (function.statements() + 1) + " sentencias (máximo "
                        + statements + ")"));
            }
            if (function.parameters() > params) {
                broken.add(key);
                findings.add(new Evidence(function.file(), function.line(), "parameter_count", "La función '"
                        + function.name() + "' recibe " + function.parameters() + " parámetros (máximo " + params
                        + ")"));
            }
            if (function.complexity() > complexity) {
                broken.add(key);
                findings.add(new Evidence(function.file(), function.line(), "cyclomatic_complexity",
                        "La función '" + function.name() + "' tiene complejidad ciclomática "
                                + function.complexity() + " (máximo " + complexity + ")"));
            }
            if (function.nesting() > nesting) {
                broken.add(key);
                findings.add(new Evidence(function.file(), function.nestingLine(), "nesting_depth", "La función '"
                        + function.name() + "' anida " + function.nesting() + " niveles de control (máximo "
                        + nesting + ")"));
            }
        }
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("functions", String.valueOf(functions.size()));
        measures.put("functions_over_a_limit", String.valueOf(broken.size()));
        List<String> interpretation = header(project);
        interpretation.add("Se miden las funciones con nombre (declaraciones, métodos y funciones asignadas); los "
                + "callbacks anónimos cuentan dentro de la función que los contiene");
        interpretation.add("Límites por función: " + statements + " sentencias, " + nesting + " niveles de "
                + "anidamiento, " + params + " parámetros, complejidad ciclomática " + complexity);
        interpretation.add("Puntaje: porcentaje de funciones que cumplen todos los límites");
        return done(proportion(functions.size(), broken.size()), findings, interpretation, measures,
                Applicability.APPLICABLE);
    }

    /**
     * Single responsibility, over classes.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome singleResponsibility(CheckInput input, JsProject project) {
        List<JsProject.JsClass> classes = project.classes();
        if (classes.isEmpty()) {
            return CriterionOutcome.notApplicable("El proyecto no declara clases");
        }
        int methods = input.integer("max_methods");
        int fields = input.integer("max_fields");
        int fileLines = input.integer("max_file_lines");
        List<Evidence> findings = new ArrayList<>();
        Set<String> broken = new LinkedHashSet<>();
        for (JsProject.JsClass type : classes) {
            String key = type.file() + ":" + type.line();
            if (type.methods() > methods) {
                broken.add(key);
                findings.add(new Evidence(type.file(), type.line(), "too_many_methods", "La clase '" + type.name()
                        + "' declara más de " + methods + " métodos"));
            }
            if (type.fields() > fields) {
                broken.add(key);
                findings.add(new Evidence(type.file(), type.line(), "too_many_fields", "La clase '" + type.name()
                        + "' tiene más de " + fields + " atributos"));
            }
        }
        for (JsProject.JsFile file : project.files()) {
            if (file.lines() > fileLines) {
                classes.stream().filter(type -> type.file().equals(file.path()))
                        .forEach(type -> broken.add(type.file() + ":" + type.line()));
                findings.add(new Evidence(file.path(), 1, "file_length", "El archivo tiene " + file.lines()
                        + " líneas (máximo " + fileLines + ")"));
            }
        }
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("classes", String.valueOf(classes.size()));
        measures.put("classes_over_a_limit", String.valueOf(broken.size()));
        List<String> interpretation = header(project);
        interpretation.add("Límites por clase: " + methods + " métodos, " + fields + " atributos (campos y "
                + "asignaciones a this en el constructor), " + fileLines + " líneas por archivo");
        interpretation.add("No se detectan clases Dios en " + label(project) + ". Puntaje: porcentaje de clases que cumplen "
                + "los límites");
        return done(proportion(classes.size(), broken.size()), findings, interpretation, measures,
                Applicability.APPLICABLE);
    }

    /**
     * Clear names and conventions.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome clearNaming(CheckInput input, JsProject project) {
        List<JsProject.JsName> names = project.names();
        if (names.isEmpty()) {
            return CriterionOutcome.notApplicable("El proyecto no declara nombres para revisar");
        }
        int minimum = input.integer("min_name_length");
        Set<String> allowed = Set.copyOf(input.list("allowed_short_names"));
        boolean conventions = input.bool("check_conventions");
        List<Evidence> findings = new ArrayList<>();
        Set<String> broken = new LinkedHashSet<>();
        for (JsProject.JsName name : names) {
            String problem = null;
            String rule = null;
            if (conventions && !followsConvention(name)) {
                rule = "naming_convention";
                problem = "El nombre '" + name.name() + "' no sigue la convención ("
                        + (name.kind() == JsProject.Kind.CLASS ? "PascalCase" : "camelCase") + ")";
            } else if (name.name().length() < minimum && !allowed.contains(name.name()) && !name.loopOrCallback()) {
                rule = "short_name";
                problem = "El nombre '" + name.name() + "' es demasiado corto (mínimo " + minimum + " caracteres)";
            }
            if (problem != null) {
                broken.add(name.file() + ":" + name.line() + ":" + name.name());
                findings.add(new Evidence(name.file(), name.line(), rule, problem));
            }
        }
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("declarations", String.valueOf(names.size()));
        measures.put("declarations_with_a_problem", String.valueOf(Math.min(names.size(), broken.size())));
        List<String> interpretation = header(project);
        interpretation.add("Se revisan clases, funciones, variables, parámetros y campos; largo mínimo " + minimum
                + (conventions ? " y convenciones (PascalCase para clases, camelCase para el resto, MAYÚSCULAS "
                + "para constantes de nivel superior)" : ""));
        interpretation.add("Las variables de bucles y los parámetros de callbacks anónimos no se miden por largo. "
                + "Puntaje: porcentaje de declaraciones sin problema");
        return done(proportion(names.size(), broken.size()), findings, interpretation, measures,
                Applicability.APPLICABLE);
    }

    /**
     * No dead code, partial: imports and top-level declarations only.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome noDeadCode(CheckInput input, JsProject project) {
        boolean imports = input.bool("check_imports");
        boolean variables = input.bool("check_variables");
        boolean functions = input.bool("check_methods");
        if (!imports && !variables && !functions) {
            return CriterionOutcome.notApplicable("No hay ninguna verificación de código muerto que " + label(project) + " "
                    + "soporte habilitada (imports, variables de nivel superior y funciones de nivel superior)");
        }
        List<JsProject.TopLevel> all = project.topLevel(imports, variables, functions, false);
        if (all.isEmpty()) {
            return CriterionOutcome.notApplicable("El proyecto no declara nada de nivel superior que pueda quedar "
                    + "sin uso");
        }
        List<JsProject.TopLevel> unused = project.topLevel(imports, variables, functions, true);
        List<Evidence> findings = unused.stream().map(declaration -> new Evidence(declaration.file(),
                declaration.line(), "unused_" + declaration.kind().toLowerCase(java.util.Locale.ROOT),
                message(declaration))).toList();
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("declarations", String.valueOf(all.size()));
        measures.put("unused", String.valueOf(unused.size()));
        List<String> interpretation = header(project);
        interpretation.add("Cobertura parcial: sólo imports, variables y funciones de nivel superior que no se "
                + "exportan. Las variables locales, los parámetros y los campos no se revisan");
        interpretation.add("Una declaración se considera usada si su nombre aparece en otro lugar del mismo "
                + "archivo. Puntaje: porcentaje de declaraciones que se usan");
        return done(proportion(all.size(), unused.size()), findings, interpretation, measures, Applicability.PARTIAL);
    }

    /**
     * Error handling, partial.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome errorHandling(CheckInput input, JsProject project) {
        boolean empty = input.bool("forbid_empty_catch");
        boolean strings = input.bool("forbid_generic_throws");
        if (!empty && !strings) {
            return CriterionOutcome.notApplicable("No hay ninguna verificación de manejo de errores que " + label(project) + " "
                    + "soporte habilitada (catch vacíos y throw de un texto)");
        }
        List<Evidence> findings = new ArrayList<>();
        if (empty) {
            project.emptyCatches().forEach(spot -> findings.add(new Evidence(spot.file(), spot.line(),
                    "empty_catch", "El bloque catch está vacío: el error se ignora en silencio")));
        }
        if (strings) {
            project.stringThrows().forEach(spot -> findings.add(new Evidence(spot.file(), spot.line(),
                    "throw_string", "Se lanza un texto en vez de un Error; así se pierde la traza")));
        }
        findings.sort(Comparator.comparing(Evidence::file).thenComparing(Evidence::line));
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("violations", String.valueOf(findings.size()));
        List<String> interpretation = header(project);
        interpretation.add("Cobertura parcial: catch vacíos y throw de un texto. En " + label(project) + " todo catch es genérico, "
                + "así que no se revisa qué se captura");
        interpretation.add("Puntaje: 100 menos " + ERROR_POINTS + " puntos por cada problema, hasta 0");
        return done(discount(findings.size(), ERROR_POINTS), findings, interpretation, measures,
                Applicability.PARTIAL);
    }

    /**
     * No debugging code.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome noDebugCode(CheckInput input, JsProject project) {
        List<Evidence> findings = new ArrayList<>();
        project.debugCalls().forEach(spot -> findings.add(new Evidence(spot.file(), spot.line(),
                spot.text().startsWith("console") ? "console_output" : "debugger",
                spot.text().startsWith("console") ? "Hay una salida por consola (" + spot.text()
                        + ") que parece de depuración" : "Quedó una sentencia debugger")));
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("violations", String.valueOf(findings.size()));
        List<String> interpretation = header(project);
        interpretation.add("Se buscan console.log, debug, info, trace, dir y table, y sentencias debugger. "
                + "allow_in_main no aplica a " + label(project));
        interpretation.add("Puntaje: 100 menos " + DEBUG_POINTS + " puntos por cada uso, hasta 0");
        return done(discount(findings.size(), DEBUG_POINTS), findings, interpretation, measures,
                Applicability.APPLICABLE);
    }

    /**
     * Inheritance, partial: only {@code class extends}.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome inheritance(CheckInput input, JsProject project) {
        int minimum = input.integer("min_subclasses");
        if (minimum == 0) {
            return CriterionOutcome.notApplicable("La rúbrica no pide ningún mínimo de herencia que " + label(project) + " "
                    + "soporte (clases que heredan de otra)");
        }
        int found = (int) project.classes().stream().filter(JsProject.JsClass::extendsOther).count();
        BigDecimal score = HUNDRED.multiply(BigDecimal.valueOf(Math.min(found, minimum)))
                .divide(BigDecimal.valueOf(minimum), SCALE, RoundingMode.HALF_UP);
        List<Evidence> findings = found >= minimum ? List.of() : List.of(new Evidence(null, null,
                "minimum_not_met", "Se pedían al menos " + minimum + " clases que heredan de otra y hay " + found));
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("subclasses", String.valueOf(found));
        List<String> interpretation = header(project);
        interpretation.add("Cobertura parcial: JavaScript no tiene interfaces ni clases abstractas; sólo se "
                + "cuentan las clases con extends. Puntaje: porcentaje del mínimo que se alcanza");
        return done(score, findings, interpretation, measures, Applicability.PARTIAL);
    }

    /**
     * Inheritance and polymorphism in TypeScript: interfaces, abstract classes, subclasses and implementations,
     * each minimum above zero a requirement, scored as the average of how much each is met.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome typescriptInheritance(CheckInput input, JsProject project) {
        List<JsProject.JsClass> classes = project.classes();
        int[][] requirements = {
            {input.integer("min_interfaces"), project.interfaces().size()},
            {input.integer("min_abstract_classes"), (int) classes.stream().filter(JsProject.JsClass::abstractClass).count()},
            {input.integer("min_subclasses"), (int) classes.stream().filter(JsProject.JsClass::extendsOther).count()},
            {input.integer("min_implementations"),
                (int) classes.stream().filter(JsProject.JsClass::implementsInterface).count()}};
        String[] labels = {"interfaces", "clases abstractas", "clases que heredan de otra",
            "tipos que implementan una interfaz"};
        String[] ids = {"interfaces", "abstract_classes", "subclasses", "implementations"};
        BigDecimal sum = BigDecimal.ZERO;
        int active = 0;
        List<Evidence> findings = new ArrayList<>();
        Map<String, String> measures = new LinkedHashMap<>();
        for (int index = 0; index < requirements.length; index++) {
            int minimum = requirements[index][0];
            int found = requirements[index][1];
            measures.put(ids[index], String.valueOf(found));
            if (minimum > 0) {
                active++;
                sum = sum.add(BigDecimal.valueOf(Math.min(found, minimum))
                        .divide(BigDecimal.valueOf(minimum), SCALE + 2, RoundingMode.HALF_UP));
                if (found < minimum) {
                    findings.add(new Evidence(null, null, "minimum_not_met", "Se pedían al menos " + minimum + " "
                            + labels[index] + " y hay " + found));
                }
            }
        }
        if (active == 0) {
            return CriterionOutcome.notApplicable("La rúbrica no pide ningún mínimo de herencia o polimorfismo");
        }
        List<String> interpretation = header(project);
        interpretation.add("Cada mínimo mayor que cero es un requisito; se puntúa cuánto se cumple y el puntaje es "
                + "el promedio");
        interpretation.add("Las interfaces y las clases abstractas se leen de la declaración; no se resuelve qué "
                + "tipo hereda una clase importada");
        BigDecimal score = HUNDRED.multiply(sum).divide(BigDecimal.valueOf(active), SCALE, RoundingMode.HALF_UP);
        return done(score, findings, interpretation, measures, Applicability.APPLICABLE);
    }

    /**
     * Tests written by the student.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome studentTests(CheckInput input, JsProject project) {
        int minimum = input.integer("min_tests");
        List<JsProject.Spot> tests = project.tests();
        long testFiles = tests.stream().map(JsProject.Spot::file).distinct().count();
        BigDecimal score = HUNDRED.multiply(BigDecimal.valueOf(Math.min(tests.size(), minimum)))
                .divide(BigDecimal.valueOf(minimum), SCALE, RoundingMode.HALF_UP);
        List<Evidence> findings = tests.size() >= minimum ? List.of() : List.of(new Evidence(null, null,
                "minimum_not_met", "Se pedían al menos " + minimum + " pruebas escritas por el alumno y hay "
                        + tests.size()));
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("tests", String.valueOf(tests.size()));
        measures.put("test_files", String.valueOf(testFiles));
        List<String> interpretation = header(project);
        interpretation.add("Se cuentan las llamadas a it(...) y test(...) (también it.only, test.skip y similares); "
                + "describe agrupa y no cuenta. Se cuentan pruebas, no su calidad");
        interpretation.add("Puntaje: porcentaje del mínimo (" + minimum + ") que se alcanza");
        return done(score, findings, interpretation, measures, Applicability.APPLICABLE);
    }

    private static boolean followsConvention(JsProject.JsName name) {
        if (name.kind() == JsProject.Kind.CLASS) {
            return PASCAL_CASE.matcher(name.name()).matches();
        }
        return CAMEL_CASE.matcher(name.name()).matches()
                || name.constant() && CONSTANT_CASE.matcher(name.name()).matches();
    }

    private static String message(JsProject.TopLevel declaration) {
        return switch (declaration.kind()) {
            case "IMPORT" -> "El import '" + declaration.name() + "' nunca se usa";
            case "VARIABLE" -> "La variable '" + declaration.name() + "' nunca se usa";
            default -> "La función '" + declaration.name() + "' nunca se llama";
        };
    }

    private static String label(JsProject project) {
        return project.dialect().label();
    }

    private static List<String> header(JsProject project) {
        List<String> lines = new ArrayList<>();
        lines.add("Se leyó la estructura de " + project.files().size() + " archivos " + label(project) + " con tree-sitter "
                + JsProject.version() + "; el código no se ejecuta");
        List<String> broken = project.files().stream().filter(JsProject.JsFile::hasErrors)
                .map(JsProject.JsFile::path).toList();
        if (!broken.isEmpty()) {
            lines.add("Archivos con errores de sintaxis (se leyó lo que se pudo): " + String.join(", ", broken));
        }
        return lines;
    }

    private static CriterionOutcome done(BigDecimal score, List<Evidence> findings, List<String> interpretation,
            Map<String, String> measures, Applicability coverage) {
        return CriterionOutcome.completed(score, coverage, findings, interpretation, measures, JsProject.TOOL,
                JsProject.version());
    }

    private static BigDecimal proportion(int units, int bad) {
        int good = Math.max(0, units - Math.min(units, bad));
        return HUNDRED.multiply(BigDecimal.valueOf(good)).divide(BigDecimal.valueOf(units), SCALE,
                RoundingMode.HALF_UP);
    }

    private static BigDecimal discount(int violations, int pointsEach) {
        return BigDecimal.valueOf(Math.max(0L, HUNDRED.longValue() - (long) violations * pointsEach)).setScale(SCALE,
                RoundingMode.HALF_UP);
    }
}
