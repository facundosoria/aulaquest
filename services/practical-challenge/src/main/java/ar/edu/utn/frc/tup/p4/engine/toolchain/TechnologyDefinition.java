package ar.edu.utn.frc.tup.p4.engine.toolchain;

import ar.edu.utn.frc.tup.p4.enums.ProgrammingLanguage;

import java.util.List;

/**
 * One developer-maintained technology identity. It is the single source behind
 * {@code /technology-catalog}: deployment settings may
 * change whether it is available, never which definitions exist.
 *
 * @param id stable identity clients persist together with {@code version}
 * @param version version of this entry
 * @param technology the language the entry is written in
 * @param framework the framework on top of the language, or null for a standalone language
 * @param runtime what executes it; never a language or a framework
 * @param executionRoles where it runs: BACKEND, FRONTEND or BOTH (not an authorization role)
 * @param capabilities what authoring may build with it
 * @param language the execution language it stands for, or null for a framework entry
 * @param availability how the deployment decides whether it can be selected
 * @param unavailableReason the reason published while it is unavailable
 */
@SuppressWarnings("PMD.CommentSize")
public record TechnologyDefinition(String id, String version, String technology, String framework, String runtime,
        List<String> executionRoles, List<String> capabilities, ProgrammingLanguage language,
        Availability availability, String unavailableReason) {

    /** How the deployment decides that a definition can be selected. */
    public enum Availability {
        /** The toolchain of the language is enabled. */
        TOOLCHAIN,
        /** The SQL query challenges are switched on. */
        SQL_QUERY_FEATURE,
        /** The configured frontend stack can compose Angular. */
        ANGULAR_COMPOSITION,
        /** A verified Java plus H2 base template can be resolved. */
        H2_COMPOSITION
    }

    /**
     * Authorization roles of the actors that may use the catalog; not execution roles.
     * @return the actor roles
     */
    public List<String> supportedRoles() {
        return TechnologyDefinitions.SUPPORTED_ROLES;
    }

    /**
     * Tells whether this entry is a standalone language, as listed by {@code /technology-catalog}.
     * @return true when it has an execution language and no framework
     */
    public boolean isStandaloneLanguage() {
        return language != null && framework == null;
    }
}
