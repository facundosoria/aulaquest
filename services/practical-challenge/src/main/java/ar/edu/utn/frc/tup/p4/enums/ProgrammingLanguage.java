package ar.edu.utn.frc.tup.p4.enums;

import java.util.Optional;

/**
 * Programming language supported to solve a practical challenge.
 */
@SuppressWarnings("PMD.CommentSize")
public enum ProgrammingLanguage {

    /**
     * Java language.
     */
    JAVA("Java"),

    /**
     * JavaScript language.
     */
    JAVASCRIPT("JavaScript"),

    /**
     * TypeScript language, the Angular project shape.
     */
    TYPESCRIPT("TypeScript"),

    /**
     * SQL, in the SQL Server dialect. It is the only language of the
     * {@code SQL_QUERY} challenges and has no toolchain: nothing is compiled or
     * run in a sandbox, the server executes the script itself.
     */
    SQL("SQL"),

    /** Standalone .NET console and library exercises. */
    CSHARP("C#");

    /**
     * Name shown to a person, as the language writes it.
     */
    private final String label;

    ProgrammingLanguage(String shownName) {
        this.label = shownName;
    }

    /**
     * The language whose base repository a challenge of this language is
     * created from. SQL has none of its own: an SQL challenge keeps its
     * README, its optional starter and its answer key in a repository made
     * from the Java base template, as the other inline challenges do.
     * @return the language that supplies the base template
     */
    public ProgrammingLanguage templateLanguage() {
        return this == SQL ? JAVA : this;
    }

    /**
     * Tells whether the language is a programming language that code is written, built and tested in. SQL
     * is not: its scripts are run by the server and compared, so the criteria of a code rubric do not apply.
     * @return false for SQL
     */
    public boolean isCodeLanguage() {
        return this != SQL;
    }

    /**
     * Name shown to a person.
     * @return the display name, for example {@code TypeScript}
     */
    public String displayName() {
        return label;
    }

    /**
     * Resolves a language from the name a stored row holds. The name is
     * matched ignoring case and surrounding blanks, so a row written by
     * another version does not fail on a formatting difference.
     * @param storedName the name stored in the row, may be null
     * @return the language, or empty when the name is unknown
     */
    public static Optional<ProgrammingLanguage> fromStoredName(String storedName) {
        if (storedName == null) {
            return Optional.empty();
        }
        String normalized = storedName.trim();
        for (ProgrammingLanguage language : values()) {
            if (language.name().equalsIgnoreCase(normalized)) {
                return Optional.of(language);
            }
        }
        return Optional.empty();
    }
}
