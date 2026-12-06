package ar.edu.utn.frc.tup.p4.criteria.check.csharp;

import ar.edu.utn.frc.tup.p4.criteria.check.CheckInput;
import ar.edu.utn.frc.tup.p4.criteria.model.Applicability;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionOutcome;
import ar.edu.utn.frc.tup.p4.criteria.model.Evidence;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The measurement of every criterion for C#, read from the tree-sitter syntax tree. The units and the
 * score functions are the same as in Java and JavaScript; what C# cannot be measured without resolving
 * names is left out and said in the evidence.
 */
@SuppressWarnings({"PMD.AvoidDuplicateLiterals", "PMD.CommentSize", "PMD.GodClass", "PMD.TooManyMethods"})
public final class CSharpCriteria {

    /** Percentage base. */
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Decimal places of a score. */
    private static final int SCALE = 2;

    /** Points an error handling problem costs. */
    private static final int ERROR_POINTS = 25;

    /** Points a debugging leftover costs. */
    private static final int DEBUG_POINTS = 10;

    /** Precision of the mean before rounding. */
    private static final int PRECISION = 10;

    /** Convention of the names of types, methods and properties. */
    private static final Pattern PASCAL_CASE = Pattern.compile("[A-Z][A-Za-z0-9]*");

    /** Convention of the names of parameters, locals and fields. */
    private static final Pattern CAMEL_CASE = Pattern.compile("_*[a-z][A-Za-z0-9]*");

    /** Convention of constants. */
    private static final Pattern CONSTANT_CASE = Pattern.compile("[A-Z][A-Z0-9_]*");

    private CSharpCriteria() {
    }

    /**
     * Short and simple functions.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome shortFunctions(CheckInput input, CSharpProject project) {
        List<CSharpProject.CsFunction> functions = project.functions();
        if (functions.isEmpty()) {
            return CriterionOutcome.notApplicable("El proyecto no declara métodos ni constructores");
        }
        int statements = input.integer("max_statements");
        int nesting = input.integer("max_nesting");
        int params = input.integer("max_params");
        int complexity = input.integer("max_complexity");
        List<Evidence> findings = new ArrayList<>();
        Set<String> broken = new LinkedHashSet<>();
        for (CSharpProject.CsFunction function : functions) {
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
        interpretation.add("Se miden los métodos y constructores con cuerpo o con expresión; las funciones "
                + "locales y las lambdas cuentan dentro de la función que las contiene");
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
    public static CriterionOutcome singleResponsibility(CheckInput input, CSharpProject project) {
        List<CSharpProject.CsType> classes = project.classes();
        if (classes.isEmpty()) {
            return CriterionOutcome.notApplicable("El proyecto no declara clases, structs ni records");
        }
        int methods = input.integer("max_methods");
        int fields = input.integer("max_fields");
        int fileLines = input.integer("max_file_lines");
        List<Evidence> findings = new ArrayList<>();
        Set<String> broken = new LinkedHashSet<>();
        for (CSharpProject.CsType type : classes) {
            String key = type.file() + ":" + type.line();
            if (type.methods() > methods) {
                broken.add(key);
                findings.add(new Evidence(type.file(), type.line(), "too_many_methods", "La clase '" + type.name()
                        + "' declara más de " + methods + " métodos"));
            }
            if (type.mutableFields() > fields) {
                broken.add(key);
                findings.add(new Evidence(type.file(), type.line(), "too_many_fields", "La clase '" + type.name()
                        + "' tiene más de " + fields + " atributos modificables"));
            }
        }
        for (CSharpProject.CsFile file : project.files()) {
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
        interpretation.add("Límites por clase: " + methods + " métodos, " + fields + " atributos modificables "
                + "(campos que no son const ni readonly, y propiedades con setter), " + fileLines
                + " líneas por archivo");
        interpretation.add("No se detectan clases Dios en C#: hace falta resolver a qué tipo pertenece cada uso. "
                + "Puntaje: porcentaje de clases que cumplen los límites");
        return done(proportion(classes.size(), broken.size()), findings, interpretation, measures,
                Applicability.PARTIAL);
    }

    /**
     * Clear names and conventions.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome clearNaming(CheckInput input, CSharpProject project) {
        List<CSharpProject.CsName> names = project.names();
        if (names.isEmpty()) {
            return CriterionOutcome.notApplicable("El proyecto no declara nombres para revisar");
        }
        int minimum = input.integer("min_name_length");
        Set<String> allowed = Set.copyOf(input.list("allowed_short_names"));
        boolean conventions = input.bool("check_conventions");
        List<Evidence> findings = new ArrayList<>();
        Set<String> broken = new LinkedHashSet<>();
        for (CSharpProject.CsName name : names) {
            String problem = null;
            String rule = null;
            if (conventions && !followsConvention(name)) {
                rule = "naming_convention";
                problem = "El nombre '" + name.name() + "' no sigue la convención (" + conventionOf(name) + ")";
            } else if (name.name().length() < minimum && !allowed.contains(name.name()) && !name.imposed()) {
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
        interpretation.add("Se revisan tipos, métodos, propiedades, campos, variables locales y parámetros; largo "
                + "mínimo " + minimum + (conventions ? " y convenciones (PascalCase para tipos, métodos y "
                + "propiedades; camelCase para parámetros, variables y campos; MAYÚSCULAS para constantes)" : ""));
        interpretation.add("No se miden por largo los constructores, las variables de bucles, las excepciones "
                + "capturadas ni los métodos que sobrescriben otro. Puntaje: porcentaje de declaraciones sin "
                + "problema");
        return done(proportion(names.size(), broken.size()), findings, interpretation, measures,
                Applicability.APPLICABLE);
    }

    /**
     * No dead code, partial: private fields, locals, private methods and parameters.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome noDeadCode(CheckInput input, CSharpProject project) {
        boolean fields = input.bool("check_fields");
        boolean variables = input.bool("check_variables");
        boolean methods = input.bool("check_methods");
        boolean parameters = input.bool("check_parameters");
        if (!fields && !variables && !methods && !parameters) {
            return CriterionOutcome.notApplicable("No hay ninguna verificación de código muerto que C# soporte "
                    + "habilitada (campos privados, variables locales, métodos privados y parámetros)");
        }
        List<CSharpProject.CsDeclaration> all = project.declarations(fields, variables, methods, parameters, false);
        if (all.isEmpty()) {
            return CriterionOutcome.notApplicable("El proyecto no declara nada que pueda quedar sin uso");
        }
        List<CSharpProject.CsDeclaration> unused = project.declarations(fields, variables, methods, parameters,
                true);
        List<Evidence> findings = unused.stream().map(declaration -> new Evidence(declaration.file(),
                declaration.line(), "unused_" + declaration.kind().toLowerCase(Locale.ROOT),
                message(declaration))).toList();
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("declarations", String.valueOf(all.size()));
        measures.put("unused", String.valueOf(unused.size()));
        List<String> interpretation = header(project);
        interpretation.add("Cobertura parcial: campos privados, variables locales, métodos privados y parámetros. "
                + "Los using no se revisan porque saber si un using hace falta exige resolver nombres");
        interpretation.add("Una declaración se considera usada si su nombre aparece en otro lugar del mismo "
                + "archivo. No se miden los parámetros de Main ni de un método que sobrescribe otro");
        interpretation.add("Puntaje: porcentaje de declaraciones que se usan");
        return done(proportion(all.size(), unused.size()), findings, interpretation, measures,
                Applicability.PARTIAL);
    }

    /**
     * Error handling.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome errorHandling(CheckInput input, CSharpProject project) {
        boolean empty = input.bool("forbid_empty_catch");
        boolean generic = input.bool("forbid_catch_generic");
        boolean stack = input.bool("keep_stack_trace");
        boolean genericThrows = input.bool("forbid_generic_throws");
        if (!empty && !generic && !stack && !genericThrows) {
            return CriterionOutcome.notApplicable("No hay ninguna verificación de manejo de errores habilitada");
        }
        List<Evidence> findings = new ArrayList<>();
        for (CSharpProject.CsCatch caught : project.catches()) {
            if (empty && caught.empty()) {
                findings.add(new Evidence(caught.file(), caught.line(), "empty_catch",
                        "El bloque catch está vacío: el error se ignora en silencio"));
            }
            if (generic && isGenericCatch(caught)) {
                findings.add(new Evidence(caught.file(), caught.line(), "catch_generic", caught.caughtType()
                        .isEmpty() ? "Un catch sin tipo captura cualquier excepción"
                        : "Se captura " + caught.caughtType() + ", una excepción demasiado genérica; capturá la "
                                + "más específica posible"));
            }
        }
        if (stack) {
            project.rethrowsWithoutCause().forEach(spot -> findings.add(new Evidence(spot.file(), spot.line(),
                    "preserve_stack_trace", "Se lanza una excepción nueva sin pasarle la original como causa")));
        }
        if (genericThrows) {
            project.genericThrows().forEach(spot -> findings.add(new Evidence(spot.file(), spot.line(),
                    "generic_throw", "Se lanza una excepción genérica (" + spot.text()
                            + "); usá un tipo más específico")));
        }
        findings.sort(Comparator.comparing(Evidence::file).thenComparing(Evidence::line)
                .thenComparing(Evidence::rule));
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("violations", String.valueOf(findings.size()));
        List<String> interpretation = header(project);
        interpretation.add("Se revisan catch vacíos, catch sin tipo o de Exception, relanzamientos que pierden la "
                + "causa y throw de excepciones genéricas");
        interpretation.add("Puntaje: 100 menos " + ERROR_POINTS + " puntos por cada problema, hasta 0");
        return done(discount(findings.size(), ERROR_POINTS), findings, interpretation, measures,
                Applicability.APPLICABLE);
    }

    /**
     * No debugging code.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome noDebugCode(CheckInput input, CSharpProject project) {
        boolean allowInMain = input.bool("allow_in_main");
        List<CSharpProject.CsFunction> functions = project.functions();
        List<Evidence> findings = new ArrayList<>();
        for (CSharpProject.CsSpot spot : project.debugCalls()) {
            if (allowInMain && insideMain(functions, spot.file(), spot.line())) {
                continue;
            }
            boolean console = spot.text().startsWith("Console");
            findings.add(new Evidence(spot.file(), spot.line(), console ? "console_output" : "debug_output",
                    console ? "Hay una salida por consola (" + spot.text() + ") que parece de depuración"
                            : "Quedó una escritura de depuración (" + spot.text() + ")"));
        }
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("violations", String.valueOf(findings.size()));
        List<String> interpretation = header(project);
        interpretation.add("Se buscan Console.Write*, Debug.Write* y Debug.Print, y Trace.Write*");
        interpretation.add(allowInMain ? "La salida dentro del método Main se acepta"
                : "La salida se considera depuración incluso dentro de Main");
        interpretation.add("Puntaje: 100 menos " + DEBUG_POINTS + " puntos por cada uso, hasta 0");
        return done(discount(findings.size(), DEBUG_POINTS), findings, interpretation, measures,
                Applicability.APPLICABLE);
    }

    /**
     * Inheritance and polymorphism.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome inheritance(CheckInput input, CSharpProject project) {
        List<CSharpProject.CsType> types = project.types();
        Counts counts = count(types);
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
                findings.add(new Evidence(null, null, "minimum_not_met", "Se pedían al menos "
                        + requirement.minimum() + " " + requirement.label() + " y hay " + requirement.found()));
            }
        }
        BigDecimal score = HUNDRED.multiply(sum).divide(BigDecimal.valueOf(active.size()), PRECISION,
                RoundingMode.HALF_UP).setScale(SCALE, RoundingMode.HALF_UP);
        Map<String, String> measures = new LinkedHashMap<>();
        requirements.forEach(requirement -> measures.put(requirement.id(), String.valueOf(requirement.found())));
        List<String> interpretation = header(project);
        interpretation.add("Cobertura parcial: una interfaz declarada en el proyecto se reconoce como interfaz; "
                + "cualquier otra base se cuenta como clase heredada, porque distinguirlas exige resolver nombres");
        interpretation.add("Cada mínimo mayor que cero es un requisito; se puntúa cuánto se cumple y el puntaje "
                + "es el promedio");
        return done(score, findings, interpretation, measures, Applicability.PARTIAL);
    }

    /**
     * Tests written by the student.
     * @param input the validated parameters
     * @param project the solution
     * @return the outcome
     */
    public static CriterionOutcome studentTests(CheckInput input, CSharpProject project) {
        int minimum = input.integer("min_tests");
        List<CSharpProject.CsSpot> tests = project.tests();
        long testFiles = tests.stream().map(CSharpProject.CsSpot::file).distinct().count();
        BigDecimal score = HUNDRED.multiply(BigDecimal.valueOf(Math.min(tests.size(), minimum)))
                .divide(BigDecimal.valueOf(minimum), SCALE, RoundingMode.HALF_UP);
        List<Evidence> findings = tests.size() >= minimum ? List.of() : List.of(new Evidence(null, null,
                "minimum_not_met", "Se pedían al menos " + minimum + " pruebas escritas por el alumno y hay "
                        + tests.size()));
        Map<String, String> measures = new LinkedHashMap<>();
        measures.put("tests", String.valueOf(tests.size()));
        measures.put("test_files", String.valueOf(testFiles));
        List<String> interpretation = header(project);
        interpretation.add("Se cuentan los métodos con [TestMethod] o [DataTestMethod] de MSTest en los "
                + project.files().size() + " archivos C# entregados");
        interpretation.add("Los tests ocultos del docente no llegan al motor: lo que se cuenta es del alumno. "
                + "Se cuentan las pruebas, no su calidad");
        interpretation.add("Puntaje: porcentaje del mínimo (" + minimum + ") que se alcanza");
        return done(score, findings, interpretation, measures, Applicability.APPLICABLE);
    }

    private static boolean isGenericCatch(CSharpProject.CsCatch caught) {
        return caught.caughtType().isEmpty() || Set.of("Exception", "SystemException", "ApplicationException",
                "Object", "System.Exception").contains(caught.caughtType());
    }

    private static boolean insideMain(List<CSharpProject.CsFunction> functions, String file, int line) {
        return functions.stream().anyMatch(function -> function.file().equals(file)
                && function.line() <= line && line <= function.endLine() && "Main".equals(function.name()));
    }

    private static Counts count(List<CSharpProject.CsType> types) {
        Set<String> declaredInterfaces = new LinkedHashSet<>();
        types.stream().filter(CSharpProject.CsType::interfaceType)
                .forEach(type -> declaredInterfaces.add(type.name()));
        int interfaces = 0;
        int abstractClasses = 0;
        int subclasses = 0;
        int implementations = 0;
        for (CSharpProject.CsType type : types) {
            if (type.interfaceType()) {
                interfaces++;
                continue;
            }
            abstractClasses += type.abstractType() ? 1 : 0;
            boolean implementsInterface = type.bases().stream().anyMatch(declaredInterfaces::contains);
            implementations += implementsInterface ? 1 : 0;
            subclasses += type.inherits() && !implementsInterface ? 1 : 0;
        }
        return new Counts(interfaces, abstractClasses, subclasses, implementations);
    }

    private static boolean followsConvention(CSharpProject.CsName name) {
        String value = name.name();
        switch (name.kind()) {
            case TYPE, METHOD, PROPERTY:
                return PASCAL_CASE.matcher(value).matches();
            case FIELD:
                return CAMEL_CASE.matcher(value).matches() || PASCAL_CASE.matcher(value).matches()
                        || name.constant() && CONSTANT_CASE.matcher(value).matches();
            default:
                return CAMEL_CASE.matcher(value).matches();
        }
    }

    private static String conventionOf(CSharpProject.CsName name) {
        return switch (name.kind()) {
            case TYPE -> "PascalCase para tipos";
            case METHOD -> "PascalCase para métodos";
            case PROPERTY -> "PascalCase para propiedades";
            case FIELD -> "camelCase o PascalCase para campos";
            default -> "camelCase";
        };
    }

    private static String message(CSharpProject.CsDeclaration declaration) {
        return switch (declaration.kind()) {
            case "FIELD" -> "El atributo privado '" + declaration.name() + "' nunca se usa";
            case "VARIABLE" -> "La variable local '" + declaration.name() + "' nunca se usa";
            case "METHOD" -> "El método privado '" + declaration.name() + "' nunca se llama";
            default -> "El parámetro '" + declaration.name() + "' nunca se usa";
        };
    }

    private static List<String> header(CSharpProject project) {
        List<String> lines = new ArrayList<>();
        lines.add("Se leyó la estructura de " + project.files().size() + " archivos C# con tree-sitter "
                + CSharpProject.version() + "; el código no se compila ni se ejecuta");
        List<String> broken = project.files().stream().filter(CSharpProject.CsFile::hasErrors)
                .map(CSharpProject.CsFile::path).toList();
        if (!broken.isEmpty()) {
            lines.add("Archivos con errores de sintaxis (se leyó lo que se pudo): " + String.join(", ", broken));
        }
        return lines;
    }

    private static CriterionOutcome done(BigDecimal score, List<Evidence> findings, List<String> interpretation,
            Map<String, String> measures, Applicability coverage) {
        return CriterionOutcome.completed(score, coverage, findings, interpretation, measures, CSharpProject.TOOL,
                CSharpProject.version());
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
