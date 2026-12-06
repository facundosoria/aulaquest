package ar.edu.utn.frc.tup.p4.attempts.service;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

/**
 * Correlates Motor's 1-based academic result revision with Accounting's revision numbering.
 *
 * <p>Motor numbers the initial attempt closure as academic revision {@code 1} and applied grade
 * rectifications as {@code 2, 3, ...}. Accounting numbers the initial settlement as
 * {@code result_revision = 0} (before any rectification) and updates {@code result_revision}
 * when processing grade rectifications.
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
@SuppressWarnings("PMD.CommentSize")
public final class AccountingRevisionCorrelation {

    /** Motor academic revision of the initial attempt closure. */
    public static final int MOTOR_INITIAL_REVISION = 1;

    /** Accounting initial revision of an attempt before any grade rectification. */
    public static final int ACCOUNTING_INITIAL_REVISION = 0;

    /** Minimum valid Accounting outcome version. */
    public static final int MIN_OUTCOME_VERSION = 1;

    /**
     * Checks whether an Accounting {@code result_revision} belongs to the initial attempt closure.
     *
     * @param accountingRevision revision reported by Accounting, or null when omitted
     * @return true only for Accounting's initial revision {@code 0}
     */
    public static boolean isInitialClosureRevision(Integer accountingRevision) {
        return accountingRevision != null && accountingRevision == ACCOUNTING_INITIAL_REVISION;
    }

    /**
     * Checks whether an Accounting {@code result_revision} correlates with a Motor academic revision.
     *
     * @param motorAcademicRevision Motor academic revision (starting at 1)
     * @param accountingRevision revision reported by Accounting, or null when omitted
     * @return true when absent (legacy rejection) or equal to the published Motor revision
     */
    public static boolean matches(int motorAcademicRevision, Integer accountingRevision) {
        if (accountingRevision == null) {
            return true;
        }
        if (motorAcademicRevision <= MOTOR_INITIAL_REVISION) {
            return accountingRevision == ACCOUNTING_INITIAL_REVISION;
        }
        return accountingRevision == motorAcademicRevision;
    }

    /**
     * Normalizes an Accounting {@code result_revision} to Motor's 1-based academic revision numbering.
     *
     * @param accountingRevision revision reported by Accounting, or null
     * @return normalized Motor academic revision, or null when input is null
     */
    public static Integer toMotorAcademicRevision(Integer accountingRevision) {
        if (accountingRevision == null) {
            return null;
        }
        if (accountingRevision == ACCOUNTING_INITIAL_REVISION) {
            return MOTOR_INITIAL_REVISION;
        }
        return accountingRevision;
    }
}
