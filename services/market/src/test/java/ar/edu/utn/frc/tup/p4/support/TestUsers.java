package ar.edu.utn.frc.tup.p4.support;

import ar.edu.utn.frc.tup.p4.clients.impl.MockAccountingEquipSummaryClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockBankHoldClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockItemRevokeClient;
import ar.edu.utn.frc.tup.p4.clients.impl.MockOrderEventPublisher;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Ids of the people the tests send as {@code X-User-Id}. The authz starter only
 * accepts a UUID there, so a test names a person by an alias ({@code "prof-1"},
 * {@code "student-1"}) and sends {@link #id(String)}, a UUID that is the same
 * for the same alias in every run. The Cursos stub still decides the
 * membership by what the alias says ({@code student}, {@code gestor}, the
 * reserved {@code prof-unassigned}...), so it reads the alias back with
 * {@link #aliasOf(String)} before it applies its rules.
 */
public final class TestUsers {

    private static final Map<String, String> ALIAS_BY_ID = new ConcurrentHashMap<>();

    static {
        // The mocks reserve a UUID for each of their scenarios; the Cursos stub still reads what the old name said.
        ALIAS_BY_ID.put(MockAccountingEquipSummaryClient.AT_LIFE_CAP_STUDENT_ID, "student-at-life-cap");
        ALIAS_BY_ID.put(MockAccountingEquipSummaryClient.ONE_LIFE_LEFT_STUDENT_ID, "student-one-life-left");
        ALIAS_BY_ID.put(MockAccountingEquipSummaryClient.ALL_LIVES_RESERVED_STUDENT_ID, "student-all-lives-reserved");
        ALIAS_BY_ID.put(MockAccountingEquipSummaryClient.NO_ACCOUNT_STUDENT_ID, "student-no-account");
        ALIAS_BY_ID.put(MockAccountingEquipSummaryClient.ACCOUNTING_TIMEOUT_STUDENT_ID, "student-accounting-timeout");
        ALIAS_BY_ID.put(MockBankHoldClient.INSUFFICIENT_FUNDS_STUDENT_ID, "student-insufficient-funds");
        ALIAS_BY_ID.put(MockBankHoldClient.UNKNOWN_REJECTION_STUDENT_ID, "student-bank-unknown-code");
        ALIAS_BY_ID.put(MockBankHoldClient.BANK_TIMEOUT_STUDENT_ID, "student-bank-timeout");
        ALIAS_BY_ID.put(MockBankHoldClient.CONFIRM_UNAVAILABLE_STUDENT_ID, "student-bank-confirm-unavailable");
        ALIAS_BY_ID.put(MockBankHoldClient.CONFIRM_FAILED_STUDENT_ID, "student-bank-confirm-failed");
        ALIAS_BY_ID.put(MockOrderEventPublisher.ITEM_CREDIT_TIMEOUT_STUDENT_ID, "student-accounting-item-timeout");
        ALIAS_BY_ID.put(MockOrderEventPublisher.ITEM_CREDIT_FAILED_STUDENT_ID, "student-acc-item-credit-failed");
        ALIAS_BY_ID.put(MockOrderEventPublisher.ITEM_CREDIT_TECHNICAL_FAILURE_STUDENT_ID, "student-acc-item-tech-failure");
        ALIAS_BY_ID.put(MockItemRevokeClient.ITEM_REVOKE_TIMEOUT_STUDENT_ID, "student-acc-item-revoke-timeout");
        ALIAS_BY_ID.put(MockItemRevokeClient.ITEM_REVOKE_FAILED_STUDENT_ID, "student-acc-item-revoke-failed");
        ALIAS_BY_ID.put(MockItemRevokeClient.ITEM_REVOKED_NOTHING_STUDENT_ID, "student-acc-item-revoke-nothing");
    }

    private TestUsers() {
    }

    /**
     * The UUID of a test person, the same for the same alias.
     *
     * @param alias readable name of the person, for example {@code prof-1}
     * @return the UUID as it travels in {@code X-User-Id}
     */
    public static String id(String alias) {
        String id = UUID.nameUUIDFromBytes(("market-test-user:" + alias).getBytes(StandardCharsets.UTF_8)).toString();
        ALIAS_BY_ID.put(id, alias);
        return id;
    }

    /**
     * The alias a UUID was made from, or the same text when it is not one of
     * ours (a blank id, an id the test wrote itself).
     *
     * @param userId value received as user id, may be {@code null}
     * @return the alias, or {@code userId} itself
     */
    public static String aliasOf(String userId) {
        return userId == null ? null : ALIAS_BY_ID.getOrDefault(userId, userId);
    }
}
