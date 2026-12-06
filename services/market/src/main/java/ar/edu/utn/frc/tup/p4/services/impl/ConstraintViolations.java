package ar.edu.utn.frc.tup.p4.services.impl;

import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Locale;

/**
 * Tells which database constraint rejected a write, from the name Hibernate
 * extracts, so a race is mapped only when the expected constraint lost it.
 */
final class ConstraintViolations {

    private ConstraintViolations() {
    }

    /**
     * Whether a violation was raised by the named constraint or index.
     *
     * @param violation the persistence failure
     * @param constraint name of the unique constraint or index
     * @return true when Hibernate names that constraint
     */
    static boolean on(DataIntegrityViolationException violation, String constraint) {
        if (!(violation.getCause() instanceof ConstraintViolationException cause)) {
            return false;
        }
        String name = cause.getConstraintName();
        return name != null
                && name.toUpperCase(Locale.ROOT).contains(constraint.toUpperCase(Locale.ROOT));
    }
}
