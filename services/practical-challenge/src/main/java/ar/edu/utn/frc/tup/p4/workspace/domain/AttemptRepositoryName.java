package ar.edu.utn.frc.tup.p4.workspace.domain;

import ar.edu.utn.frc.tup.p4.workspace.domain.exception.InvalidRepositoryNameException;

import java.util.regex.Pattern;

/**
 * Immutable readable name of one attempt repository.
 * @param name the repository name, preserving the legajo case
 * @param ordinal the ordinal of the attempt among the student's attempts
 */
public record AttemptRepositoryName(String name, int ordinal) {

    /** Maximum repository name length accepted by the provider. */
    private static final int MAX_REPOSITORY_NAME_LENGTH = 100;

    /** Maximum template slug length embedded in a repository name. */
    private static final int MAX_TEMPLATE_SLUG_LENGTH = 75;

    /** Maximum legajo length used in a repository name. */
    private static final int MAX_LEGAJO_LENGTH = 20;

    /** Highest ordinal allowed for one student in one challenge. */
    private static final int MAX_ORDINAL = 999;

    /** Repository-safe legajo, preserving its case. */
    private static final Pattern LEGAJO = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,19}");

    /** Lowercase template slug already reserved for the challenge. */
    private static final Pattern TEMPLATE_SLUG = Pattern.compile("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?");

    /**
     * Validates the supplied name and ordinal.
     */
    public AttemptRepositoryName {
        if (name == null || name.isBlank() || name.length() > MAX_REPOSITORY_NAME_LENGTH
                || ordinal < 1 || ordinal > MAX_ORDINAL) {
            throw new InvalidRepositoryNameException("The attempt repository name is invalid");
        }
    }

    /**
     * Builds the exact name of an attempt from its trusted inputs.
     * @param templateSlug the immutable challenge template slug
     * @param studentLegajo the authoritative student legajo, case preserved
     * @param ordinal the ordinal among the student's attempts in the challenge
     * @return the immutable attempt repository name
     * @throws InvalidRepositoryNameException when any input cannot name a repository
     */
    public static AttemptRepositoryName of(String templateSlug, String studentLegajo, int ordinal) {
        if (templateSlug == null || templateSlug.length() > MAX_TEMPLATE_SLUG_LENGTH
                || !TEMPLATE_SLUG.matcher(templateSlug).matches()) {
            throw new InvalidRepositoryNameException("The challenge repository slug is invalid");
        }
        String legajo = studentLegajo == null ? "" : studentLegajo;
        if (legajo.length() > MAX_LEGAJO_LENGTH || !LEGAJO.matcher(legajo).matches()) {
            throw new InvalidRepositoryNameException("The student legajo cannot name a repository");
        }
        if (ordinal < 1 || ordinal > MAX_ORDINAL) {
            throw new InvalidRepositoryNameException("The attempt ordinal is invalid");
        }
        String name = templateSlug + "-" + legajo + "-" + ordinal;
        if (name.length() > MAX_REPOSITORY_NAME_LENGTH) {
            throw new InvalidRepositoryNameException("The attempt repository name is too long");
        }
        return new AttemptRepositoryName(name, ordinal);
    }

    /**
     * Recomputes the exact name from the trusted challenge and student data and
     * compares it with this snapshot.
     * @param templateSlug the immutable challenge template slug
     * @param studentLegajo the authoritative student legajo
     * @return true only when the ordinal and name match exactly
     */
    public boolean belongsTo(String templateSlug, String studentLegajo) {
        try {
            return name.equals(of(templateSlug, studentLegajo, ordinal).name());
        } catch (InvalidRepositoryNameException failure) {
            return false;
        }
    }
}
