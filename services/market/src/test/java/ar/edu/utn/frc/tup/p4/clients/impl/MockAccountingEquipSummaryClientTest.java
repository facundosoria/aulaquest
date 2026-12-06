package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.accounting.AccountingEquipSummaryDto;
import ar.edu.utn.frc.tup.p4.exceptions.AccountingServiceUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MockAccountingEquipSummaryClientTest {

    private static final String COURSE_ID = "COURSE_PROG4_2026";

    private MockAccountingEquipSummaryClient client;

    @BeforeEach
    void setUp() {
        client = new MockAccountingEquipSummaryClient();
    }

    @Test
    @DisplayName("A regular student has zero lives")
    void regularStudentHasZeroLives() {
        assertThat(client.getEquipSummary(COURSE_ID, "usr-student-001")).contains(new AccountingEquipSummaryDto(0, 0));
    }

    @Test
    @DisplayName("The life-cap sentinel holds PAR-12 lives")
    void capSentinelHoldsMaxLives() {
        assertThat(client.getEquipSummary(COURSE_ID, MockAccountingEquipSummaryClient.AT_LIFE_CAP_STUDENT_ID))
                .contains(new AccountingEquipSummaryDto(3, 0));
    }

    @Test
    @DisplayName("The one-life-left sentinel holds PAR-12 minus one lives")
    void oneLifeLeftSentinel() {
        assertThat(client.getEquipSummary(COURSE_ID, MockAccountingEquipSummaryClient.ONE_LIFE_LEFT_STUDENT_ID))
                .contains(new AccountingEquipSummaryDto(2, 0));
    }

    @Test
    @DisplayName("The no-account sentinel answers empty")
    void noAccountSentinel() {
        assertThat(client.getEquipSummary(COURSE_ID, MockAccountingEquipSummaryClient.NO_ACCOUNT_STUDENT_ID)).isEmpty();
    }

    @Test
    @DisplayName("The timeout sentinel throws AccountingServiceUnavailableException")
    void timeoutSentinel() {
        assertThatThrownBy(() -> client.getEquipSummary(COURSE_ID,
                MockAccountingEquipSummaryClient.ACCOUNTING_TIMEOUT_STUDENT_ID))
                .isInstanceOf(AccountingServiceUnavailableException.class)
                .hasMessage(AccountingServiceUnavailableException.DEFAULT_MESSAGE);
    }
}
