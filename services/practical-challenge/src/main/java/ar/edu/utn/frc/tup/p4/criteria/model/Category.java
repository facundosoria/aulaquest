package ar.edu.utn.frc.tup.p4.criteria.model;

/**
 * Group of criteria the catalog is presented in.
 */
@SuppressWarnings("PMD.AvoidFieldNameMatchingMethodName")
public enum Category {

    /** Size and complexity of functions. */
    FUNCTIONS("functions", "Funciones"),

    /** Responsibilities and size of classes and files. */
    DESIGN("design", "Diseño"),

    /** Names and conventions. */
    NAMING("naming", "Nombres y convenciones"),

    /** Code that is never used. */
    DEAD_CODE("dead_code", "Código muerto"),

    /** Error handling. */
    ERROR_HANDLING("error_handling", "Manejo de errores"),

    /** Debugging leftovers. */
    DEBUGGING("debugging", "Depuración"),

    /** Repeated code. */
    DUPLICATION("duplication", "Duplicación"),

    /** Inheritance and polymorphism. */
    OOP("oop", "Orientación a objetos"),

    /** Tests the student wrote. */
    TESTS("tests", "Pruebas"),

    /** Files and layout of the project. */
    PROJECT("project", "Estructura del proyecto"),

    /** Counts over the text of the project. */
    TEXT("text", "Texto"),

    /** Quality of an SQL query. */
    SQL("sql", "Consultas SQL"),

    /** The HTTP API of a web backend. */
    API("api", "API web");

    /** Wire id of the category. */
    private final String id;

    /** Name shown to a person. */
    private final String label;

    Category(String wireId, String shownName) {
        this.id = wireId;
        this.label = shownName;
    }

    /**
     * Wire id of the category.
     * @return the snake_case id
     */
    public String id() {
        return id;
    }

    /**
     * Name shown to a person, in Spanish.
     * @return the display name
     */
    public String label() {
        return label;
    }
}
