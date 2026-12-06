package ar.edu.utn.frc.tup.p4.criteria.catalog;

import ar.edu.utn.frc.tup.p4.criteria.model.Category;
import ar.edu.utn.frc.tup.p4.criteria.model.CriterionDescriptor;
import ar.edu.utn.frc.tup.p4.criteria.model.Importance;
import ar.edu.utn.frc.tup.p4.criteria.model.ParamSpec;

import java.util.List;

/**
 * The texts and parameters of every criterion, in Spanish and with stable ids. They are kept apart from
 * the adapters because a criterion is the same idea in every language: only its adapters change.
 * The support of each language is filled in when the criterion is assembled from its adapters.
 */
@SuppressWarnings("PMD.CommentSize")
final class CriterionDescriptors {

    /** Most items in a list of names. */
    private static final int MAX_NAMES = 30;

    /** Names a student may use short without being penalized. */
    private static final List<String> SHORT_NAMES = List.of("i", "j", "k", "x", "y", "z", "id", "e", "ex");

    private CriterionDescriptors() {
    }

    private static CriterionDescriptor descriptor(String id, Category category, Importance importance,
            List<ParamSpec> params) {
        return new CriterionDescriptor(id,
                CriterionDescriptorMessages.name(id, "es"),
                CriterionDescriptorMessages.description(id, "es"),
                category, importance, params, List.of());
    }

    /**
     * Short and simple functions.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor shortFunctions() {
        return descriptor("short_functions", Category.FUNCTIONS, Importance.HIGH, List.of(
                        ParamSpec.integer("max_statements", "Máximo de sentencias por función",
                                "Sentencias sin contar comentarios ni líneas en blanco", 5, 200, 25),
                        ParamSpec.integer("max_nesting", "Máximo de niveles de anidamiento",
                                "If, bucles, switch y try uno dentro de otro", 1, 10, 3),
                        ParamSpec.integer("max_params", "Máximo de parámetros",
                                "Parámetros que recibe una función", 1, 15, 4),
                        ParamSpec.integer("max_complexity", "Complejidad ciclomática máxima",
                                "Caminos independientes de la función; cada if, bucle o && suma uno", 2, 50, 10)));
    }

    /**
     * Single responsibility.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor singleResponsibility() {
        return descriptor("single_responsibility", Category.DESIGN, Importance.MEDIUM, List.of(
                        ParamSpec.integer("max_methods", "Máximo de métodos por clase",
                                "Métodos que una clase puede declarar", 3, 100, 15),
                        ParamSpec.integer("max_fields", "Máximo de atributos por clase",
                                "Atributos que se pueden modificar (no cuenta final ni static)", 3, 50, 10),
                        ParamSpec.integer("max_file_lines", "Máximo de líneas por archivo",
                                "Líneas físicas del archivo", 50, 2000, 300),
                        ParamSpec.bool("check_god_class", "Detectar clases Dios",
                                "Usa la regla GodClass de PMD, que mide cuánto usa la clase datos ajenos y qué tan "
                                        + "poco cooperan sus métodos", true)));
    }

    /**
     * Clear names and conventions.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor clearNaming() {
        return descriptor("clear_naming", Category.NAMING, Importance.MEDIUM, List.of(
                        ParamSpec.integer("min_name_length", "Largo mínimo de un nombre",
                                "Caracteres que tiene que tener un nombre", 1, 10, 3),
                        ParamSpec.list("allowed_short_names", "Nombres cortos aceptados",
                                "Nombres que se aceptan aunque sean más cortos que el mínimo", "i", MAX_NAMES,
                                SHORT_NAMES),
                        ParamSpec.bool("check_conventions", "Revisar convenciones",
                                "camelCase para métodos y variables, PascalCase para clases, MAYÚSCULAS para "
                                        + "constantes", true)));
    }

    /**
     * No dead code.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor noDeadCode() {
        return descriptor("no_dead_code", Category.DEAD_CODE, Importance.MEDIUM, List.of(
                        ParamSpec.bool("check_fields", "Atributos privados sin uso", "Campos privados que nadie lee",
                                true),
                        ParamSpec.bool("check_variables", "Variables locales sin uso",
                                "Variables que se declaran y no se leen", true),
                        ParamSpec.bool("check_methods", "Métodos privados sin uso",
                                "Métodos privados que nadie llama", true),
                        ParamSpec.bool("check_parameters", "Parámetros sin uso",
                                "Parámetros que la función no usa", true),
                        ParamSpec.bool("check_imports", "Imports innecesarios",
                                "Imports que no se usan", true)));
    }

    /**
     * Error handling.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor errorHandling() {
        return descriptor("error_handling", Category.ERROR_HANDLING, Importance.MEDIUM, List.of(
                        ParamSpec.bool("forbid_empty_catch", "Prohibir catch vacíos",
                                "Un catch que no hace nada esconde el error", true),
                        ParamSpec.bool("forbid_catch_generic", "Prohibir capturar excepciones genéricas",
                                "Exception, Throwable, RuntimeException, NullPointerException y Error", true),
                        ParamSpec.bool("keep_stack_trace", "Conservar la causa original",
                                "Al lanzar una excepción nueva dentro de un catch hay que pasarle la original",
                                true),
                        ParamSpec.bool("forbid_generic_throws", "Prohibir excepciones genéricas",
                                "No lanzar new Exception() ni declarar throws Exception", true)));
    }

    /**
     * No debugging code.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor noDebugCode() {
        return descriptor("no_debug_code", Category.DEBUGGING, Importance.LOW, List.of(
                        ParamSpec.bool("allow_in_main", "Aceptar la salida dentro de main",
                                "En un ejercicio de consola la salida del programa es parte del resultado", true)));
    }

    /**
     * No duplicated code.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor noDuplicatedCode() {
        return descriptor("no_duplicated_code", Category.DUPLICATION, Importance.MEDIUM, List.of(
                        ParamSpec.integer("min_tokens", "Tamaño mínimo del bloque (tokens)",
                                "Un bloque repetido más chico que esto no se informa", 30, 500, 100),
                        ParamSpec.integer("max_duplicated_percent", "Máximo de código duplicado (%)",
                                "Porcentaje de líneas de código que pueden estar duplicadas", 0, 100, 10)));
    }

    /**
     * Inheritance and polymorphism.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor inheritancePolymorphism() {
        return descriptor("inheritance_polymorphism", Category.OOP, Importance.MEDIUM, List.of(
                        ParamSpec.integer("min_interfaces", "Mínimo de interfaces",
                                "Interfaces que el proyecto declara; 0 no lo exige", 0, 10, 0),
                        ParamSpec.integer("min_abstract_classes", "Mínimo de clases abstractas",
                                "Clases abstractas que el proyecto declara; 0 no lo exige", 0, 10, 0),
                        ParamSpec.integer("min_subclasses", "Mínimo de clases que heredan",
                                "Clases con extends; 0 no lo exige", 0, 20, 1),
                        ParamSpec.integer("min_implementations", "Mínimo de tipos que implementan una interfaz",
                                "Clases, enums o records con implements; 0 no lo exige", 0, 20, 0)));
    }

    /**
     * SQL queries that name their columns instead of using SELECT *.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor sqlNoSelectStar() {
        return descriptor("sql_no_select_star", Category.SQL, Importance.MEDIUM, List.of(
                        ParamSpec.bool("allow_in_exists", "Permitir SELECT * dentro de EXISTS",
                                "Si es verdadero, un SELECT * dentro de una subconsulta EXISTS no cuenta", true)));
    }

    /**
     * Explicit joins in SQL.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor sqlExplicitJoins() {
        return descriptor("sql_explicit_joins", Category.SQL, Importance.MEDIUM, List.of());
    }

    /**
     * Clear aliases in SQL.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor sqlClearAliases() {
        return descriptor("sql_clear_aliases", Category.SQL, Importance.LOW, List.of(
                        ParamSpec.integer("min_length", "Largo mínimo del alias",
                                "Caracteres que tiene que tener un alias", 1, 30, 3),
                        ParamSpec.list("allowed_short_aliases", "Alias cortos permitidos",
                                "Alias más cortos que el mínimo que igual se aceptan", "id", 20, List.of())));
    }

    /**
     * Required clauses in SQL.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor sqlRequiredClauses() {
        return descriptor("sql_required_clauses", Category.SQL, Importance.HIGH, List.of(
                        ParamSpec.list("required_clauses", "Cláusulas exigidas",
                                "Opciones: WHERE, GROUP BY, HAVING, ORDER BY, JOIN, DISTINCT, SUBQUERY",
                                "GROUP BY", 7, List.of())));
    }

    /**
     * Forbidden constructs in SQL.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor sqlForbiddenConstructs() {
        return descriptor("sql_forbidden_constructs", Category.SQL, Importance.MEDIUM, List.of(
                        ParamSpec.list("forbidden_constructs", "Construcciones prohibidas",
                                "Opciones: DISTINCT, SUBQUERY, CORRELATED_SUBQUERY, UNION", "DISTINCT", 4,
                                List.of())));
    }

    /**
     * Endpoints a web backend has to declare.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor requiredEndpoints() {
        return descriptor("required_endpoints", Category.API, Importance.HIGH, List.of(
                        ParamSpec.list("endpoints", "Endpoints requeridos",
                                "Uno por entrada: método HTTP, un espacio y el camino que empieza con barra",
                                "GET /students", 50, List.of())));
    }

    /**
     * Tests written by the student.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor studentTests() {
        return descriptor("student_tests", Category.TESTS, Importance.MEDIUM, List.of(
                        ParamSpec.integer("min_tests", "Mínimo de pruebas",
                                "Pruebas que el alumno tiene que escribir", 1, 100, 3)));
    }

    /**
     * Count of a text in the project.
     * @return the descriptor, without language support
     */
    static CriterionDescriptor textCount() {
        return descriptor("text_count", Category.TEXT, Importance.LOW, List.of(
                        ParamSpec.text("pattern", "Texto o expresión a contar",
                                "Lo que se busca; con use_regex es una expresión regular de hasta 200 caracteres",
                                "e", 200, ""),
                        ParamSpec.bool("use_regex", "Es una expresión regular",
                                "Si es falso, el patrón es un texto literal", false),
                        ParamSpec.integer("min_count", "Mínimo de apariciones",
                                "Cantidad mínima en todo el proyecto", 0, 1_000_000, 0),
                        ParamSpec.integer("max_count", "Máximo de apariciones",
                                "Cantidad máxima en todo el proyecto", 0, 1_000_000, 1_000_000),
                        ParamSpec.list("file_globs", "Archivos a contar",
                                "Patrones de archivos; vacío cuenta todos", "src/**/*.java", 30, List.of()),
                        ParamSpec.bool("include_comments", "Contar los comentarios",
                                "Si es falso, se quitan // y /* */ antes de contar (de forma aproximada)", true),
                        ParamSpec.bool("case_sensitive", "Distinguir mayúsculas",
                                "Si es falso, A y a cuentan igual", true)));
    }
}
