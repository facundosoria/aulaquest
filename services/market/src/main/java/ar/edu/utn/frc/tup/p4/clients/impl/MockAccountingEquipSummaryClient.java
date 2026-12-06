package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.clients.AccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.dtos.accounting.AccountingEquipSummaryDto;
import ar.edu.utn.frc.tup.p4.exceptions.AccountingServiceUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Mock {@link AccountingEquipSummaryClient} for local runs and tests
 * (US-6268 T01), registered unless {@code market.accounting.client=gateway}.
 * Every student has zero lives, except the sentinels below.
 */
@Component
@ConditionalOnProperty(name = "market.accounting.client", havingValue = "mock", matchIfMissing = true)
public class MockAccountingEquipSummaryClient implements AccountingEquipSummaryClient {

    /**
     * Logger instance.
     */
    private static final Logger LOGGER = LoggerFactory.getLogger(MockAccountingEquipSummaryClient.class);

    /**
     * Student already holding the maximum lives (PAR-12).
     */
    public static final String AT_LIFE_CAP_STUDENT_ID = "00000000-0000-4000-a000-000000000001";

    /**
     * Student holding one life less than the maximum.
     */
    public static final String ONE_LIFE_LEFT_STUDENT_ID = "00000000-0000-4000-a000-000000000002";

    /**
     * Student without an Accounting account (HTTP 404).
     */
    public static final String NO_ACCOUNT_STUDENT_ID = "00000000-0000-4000-a000-000000000003";

    /**
     * Student whose query simulates an Accounting timeout.
     */
    public static final String ACCOUNTING_TIMEOUT_STUDENT_ID = "00000000-0000-4000-a000-000000000004";

    /**
     * Student at the maximum lives, all reserved by attempts awaiting correction.
     */
    public static final String ALL_LIVES_RESERVED_STUDENT_ID = "00000000-0000-4000-a000-000000000005";

    /**
     * Lives of the test-only cap sentinel; never used to validate a purchase.
     */
    private static final int SENTINEL_MAX_LIVES = 3;

    /**
     * Builds the mock with fixed Accounting test fixtures.
     */
    public MockAccountingEquipSummaryClient() {
        LOGGER.warn("[MOCK] Accounting equip-summary is mocked: every student has 0 lives. "
                + "Set MARKET_ACCOUNTING_CLIENT=gateway outside local environments.");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Optional<AccountingEquipSummaryDto> getEquipSummary(String courseId, String studentId) {
        LOGGER.info("[MOCK] Reading equip summary: studentId={}, courseId={}", studentId, courseId);
        if (ACCOUNTING_TIMEOUT_STUDENT_ID.equalsIgnoreCase(studentId)) {
            throw new AccountingServiceUnavailableException();
        }
        if (NO_ACCOUNT_STUDENT_ID.equalsIgnoreCase(studentId)) {
            return Optional.empty();
        }
        if (AT_LIFE_CAP_STUDENT_ID.equalsIgnoreCase(studentId)) {
            return Optional.of(new AccountingEquipSummaryDto(SENTINEL_MAX_LIVES, 0));
        }
        if (ALL_LIVES_RESERVED_STUDENT_ID.equalsIgnoreCase(studentId)) {
            return Optional.of(new AccountingEquipSummaryDto(SENTINEL_MAX_LIVES, SENTINEL_MAX_LIVES));
        }
        if (ONE_LIFE_LEFT_STUDENT_ID.equalsIgnoreCase(studentId)) {
            return Optional.of(new AccountingEquipSummaryDto(SENTINEL_MAX_LIVES - 1, 0));
        }
        return Optional.of(new AccountingEquipSummaryDto(0, 0));
    }
}
