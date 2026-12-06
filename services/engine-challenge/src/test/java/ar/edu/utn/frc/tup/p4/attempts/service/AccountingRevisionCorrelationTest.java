package ar.edu.utn.frc.tup.p4.attempts.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Motor numbers revisions from 1 while Accounting numbers them from 0; these checks pin the off-by-one bridge
 * that decides whether a rejection belongs to the initial closure or to a later grade rectification.
 */
class AccountingRevisionCorrelationTest {

    @Test
    void onlyAccountingRevisionZeroIsTheInitialClosure() {
        assertThat(AccountingRevisionCorrelation.isInitialClosureRevision(0)).isTrue();
        assertThat(AccountingRevisionCorrelation.isInitialClosureRevision(1)).isFalse();
        assertThat(AccountingRevisionCorrelation.isInitialClosureRevision(-1)).isFalse();
    }

    @Test
    void anOmittedRevisionIsNeverTheInitialClosure() {
        assertThat(AccountingRevisionCorrelation.isInitialClosureRevision(null)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({
        // motorRevision, accountingRevision, expected
        "1, 0, true",
        "1, 1, false",
        "2, 2, true",
        "2, 0, false",
        "2, 1, false",
        "5, 5, true",
        "5, 4, false"
    })
    void aReportedRevisionMatchesOnlyTheEquivalentMotorRevision(int motor, int accounting, boolean expected) {
        assertThat(AccountingRevisionCorrelation.matches(motor, accounting)).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"1", "2", "9"})
    void aLegacyRejectionWithoutRevisionMatchesEveryMotorRevision(int motor) {
        assertThat(AccountingRevisionCorrelation.matches(motor, null)).isTrue();
    }

    @Test
    void aNonPositiveMotorRevisionIsTreatedAsTheInitialClosure() {
        assertThat(AccountingRevisionCorrelation.matches(0, 0)).isTrue();
        assertThat(AccountingRevisionCorrelation.matches(0, 1)).isFalse();
    }

    @Test
    void normalizesAccountingRevisionsToMotorNumbering() {
        assertThat(AccountingRevisionCorrelation.toMotorAcademicRevision(0)).isEqualTo(1);
        assertThat(AccountingRevisionCorrelation.toMotorAcademicRevision(1)).isEqualTo(1);
        assertThat(AccountingRevisionCorrelation.toMotorAcademicRevision(3)).isEqualTo(3);
        assertThat(AccountingRevisionCorrelation.toMotorAcademicRevision(null)).isNull();
    }
}
