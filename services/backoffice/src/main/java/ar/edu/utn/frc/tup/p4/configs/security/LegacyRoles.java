package ar.edu.utn.frc.tup.p4.configs.security;

/**
 * Gateway roles accepted by the legacy rule of {@code @RequirePermission}
 * ({@code legacyRoles}) while the granular permissions roll out. One place
 * for the names, so a route cannot misspell a role and lock itself out.
 */
public final class LegacyRoles {

    /** Platform administrator. */
    public static final String ADMIN = "ADMIN";

    /** Teacher of a course. */
    public static final String PROFESSOR = "PROFESSOR";

    /** Course manager. */
    public static final String GESTOR = "GESTOR";

    /** Constants only: it must not be instantiated. */
    private LegacyRoles() {
    }
}
