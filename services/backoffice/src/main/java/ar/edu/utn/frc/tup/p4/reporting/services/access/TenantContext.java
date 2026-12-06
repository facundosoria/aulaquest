package ar.edu.utn.frc.tup.p4.reporting.services.access;

/**
 * Restricts the current database transaction to a report scope, so the row
 * level security of V20 only lets through the rows of that scope.
 */
public interface TenantContext {

    /** Value of app.current_course when all courses are in scope. */
    String ALL_COURSES = "ALL";

    /**
     * Applies the scope to the current transaction only (SET LOCAL).
     *
     * @param scope the scope resolved for the caller
     * @throws IllegalStateException when no transaction is active
     */
    void apply(ReportScope scope);

    /**
     * Applies the internal batch-processing scope for trusted background projections.
     * HTTP requests must resolve a caller scope and never use this method.
     */
    default void applySystemScope() {
        apply(ReportScope.all());
    }
}
