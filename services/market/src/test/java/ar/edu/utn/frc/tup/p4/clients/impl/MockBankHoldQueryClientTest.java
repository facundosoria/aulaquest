package ar.edu.utn.frc.tup.p4.clients.impl;

import ar.edu.utn.frc.tup.p4.dtos.bank.BankHoldStatusResponseDto;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldNotFoundException;
import ar.edu.utn.frc.tup.p4.exceptions.BankHoldUnavailableException;
import ar.edu.utn.frc.tup.p4.models.enums.BankHoldStatus;
import ar.edu.utn.frc.tup.p4.support.TestOrganizations;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.time.Instant;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit tests for {@link MockBankHoldQueryClient}: the {@code holdId}
 * sentinels select the simulated Banco hold-status answer (design.md
 * "Mock sentinels").
 */
@ExtendWith(OutputCaptureExtension.class)
class MockBankHoldQueryClientTest {

    private MockBankHoldQueryClient client;

    @BeforeEach
    void setUp() {
        client = new MockBankHoldQueryClient();
    }

    @Test
    @DisplayName("getHoldStatus: PENDING sentinel returns PENDING with no releaseReason and a future expiresAt")
    void getHoldStatus_shouldReturnPending_forPendingSentinel() {
        Instant before = Instant.now();

        BankHoldStatusResponseDto result = client.getHoldStatus(
                MockBankHoldQueryClient.PENDING_HOLD_ID, TestOrganizations.ORG_A);

        assertThat(result.status()).isEqualTo(BankHoldStatus.PENDING);
        assertThat(result.releaseReason()).isNull();
        assertThat(result.expiresAt()).isAfter(before);
    }

    @Test
    @DisplayName("getHoldStatus: any other holdId also resolves to PENDING (default behavior)")
    void getHoldStatus_shouldReturnPending_forAnyOtherHoldId() {
        BankHoldStatusResponseDto result = client.getHoldStatus("hld-mock-42", TestOrganizations.ORG_A);

        assertThat(result.status()).isEqualTo(BankHoldStatus.PENDING);
        assertThat(result.holdId()).isEqualTo("hld-mock-42");
        assertThat(result.orderId()).isEqualTo("42");
    }

    @Test
    @DisplayName("getHoldStatus: holdId with UUID orderRef returns UUID in orderId")
    void getHoldStatus_shouldReturnPendingWithUuidOrderId_whenHoldIdContainsUuid() {
        String uuid = "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d";
        BankHoldStatusResponseDto result = client.getHoldStatus("hld-mock-" + uuid, TestOrganizations.ORG_A);

        assertThat(result.status()).isEqualTo(BankHoldStatus.PENDING);
        assertThat(result.holdId()).isEqualTo("hld-mock-" + uuid);
        assertThat(result.orderId()).isEqualTo(uuid);
    }

    @Test
    @DisplayName("getHoldStatus: COMMITTED sentinel returns COMMITTED")
    void getHoldStatus_shouldReturnCommitted_forCommittedSentinel() {
        BankHoldStatusResponseDto result = client.getHoldStatus(
                MockBankHoldQueryClient.COMMITTED_HOLD_ID, TestOrganizations.ORG_A);

        assertThat(result.status()).isEqualTo(BankHoldStatus.COMMITTED);
    }

    @Test
    @DisplayName("getHoldStatus: RELEASED sentinel returns RELEASED with a non-null releaseReason")
    void getHoldStatus_shouldReturnReleasedWithReason_forReleasedSentinel() {
        BankHoldStatusResponseDto result = client.getHoldStatus(
                MockBankHoldQueryClient.RELEASED_HOLD_ID, TestOrganizations.ORG_A);

        assertThat(result.status()).isEqualTo(BankHoldStatus.RELEASED);
        assertThat(result.releaseReason()).isEqualTo(MockBankHoldQueryClient.RELEASED_REASON);
    }

    @Test
    @DisplayName("getHoldStatus: expired-release sentinel returns RELEASED with TTL_EXPIRED reason and an expiresAt in the past")
    void getHoldStatus_shouldReturnReleasedWithTtlExpiredReason_forExpiredReleasedSentinel() {
        BankHoldStatusResponseDto result = client.getHoldStatus(
                MockBankHoldQueryClient.EXPIRED_RELEASED_HOLD_ID, TestOrganizations.ORG_A);

        assertThat(result.status()).isEqualTo(BankHoldStatus.RELEASED);
        assertThat(result.releaseReason()).isEqualTo(MockBankHoldQueryClient.TTL_EXPIRED_REASON);
        assertThat(result.expiresAt()).isBefore(Instant.now());
    }

    @Test
    @DisplayName("getHoldStatus: not-found sentinel throws BankHoldNotFoundException with holdId in the message")
    void getHoldStatus_shouldThrowNotFound_forNotFoundSentinel() {
        assertThatThrownBy(() -> client.getHoldStatus(
                MockBankHoldQueryClient.NOT_FOUND_HOLD_ID, TestOrganizations.ORG_A))
                .isInstanceOf(BankHoldNotFoundException.class)
                .hasMessageContaining(MockBankHoldQueryClient.NOT_FOUND_HOLD_ID);
    }

    @Test
    @DisplayName("getHoldStatus: unavailable sentinel throws BankHoldUnavailableException")
    void getHoldStatus_shouldThrowUnavailable_forQueryUnavailableSentinel() {
        assertThatThrownBy(() -> client.getHoldStatus(
                MockBankHoldQueryClient.QUERY_UNAVAILABLE_HOLD_ID, TestOrganizations.ORG_A))
                .isInstanceOf(BankHoldUnavailableException.class);
    }

    @Test
    @DisplayName("getHoldStatus: unrecognized wire status resolves to UNKNOWN and logs exactly one WARN")
    void getHoldStatus_shouldReturnUnknownAndWarnOnce_forUnknownStatusSentinel(CapturedOutput output) {
        BankHoldStatusResponseDto result = client.getHoldStatus(
                MockBankHoldQueryClient.UNKNOWN_STATUS_HOLD_ID, TestOrganizations.ORG_A);

        assertThat(result.status()).isEqualTo(BankHoldStatus.UNKNOWN);
        assertThat(output.getAll()).contains("FROZEN");
        assertThat(output.getAll()).contains(MockBankHoldQueryClient.UNKNOWN_STATUS_HOLD_ID);
        assertThat(countOccurrences(output.getAll(), "Unrecognized Banco hold status")).isEqualTo(1);
    }

    @Test
    @DisplayName("getHoldStatus: a known status never logs the unrecognized-status warning")
    void getHoldStatus_shouldNotWarnUnrecognized_forKnownStatus(CapturedOutput output) {
        client.getHoldStatus(MockBankHoldQueryClient.COMMITTED_HOLD_ID, TestOrganizations.ORG_A);

        assertThat(output.getAll()).doesNotContain("Unrecognized Banco hold status");
    }

    @Test
    @DisplayName("getHoldStatus: sentinel match is case-insensitive (equalsIgnoreCase)")
    void getHoldStatus_shouldMatchSentinel_ignoringCase() {
        assertThatThrownBy(() -> client.getHoldStatus(
                MockBankHoldQueryClient.NOT_FOUND_HOLD_ID.toUpperCase(Locale.ROOT), TestOrganizations.ORG_A))
                .isInstanceOf(BankHoldNotFoundException.class);
    }

    @Test
    @DisplayName("getHoldStatus: null or blank holdId throws IllegalArgumentException")
    void getHoldStatus_shouldRejectBlankHoldId() {
        assertThatThrownBy(() -> client.getHoldStatus(null, TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getHoldStatus("   ", TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("getHoldByOrder: returns PENDING for default orderId")
    void getHoldByOrder_shouldReturnPending_forDefaultOrderId() {
        BankHoldStatusResponseDto result = client.getHoldByOrder(
                "course-1", "usr-1", "ord-123", TestOrganizations.ORG_A);

        assertThat(result.status()).isEqualTo(BankHoldStatus.PENDING);
        assertThat(result.holdId()).isEqualTo("hld-mock-ord-123");
        assertThat(result.orderId()).isEqualTo("ord-123");
        assertThat(result.releaseReason()).isNull();
    }

    @Test
    @DisplayName("getHoldByOrder: returns COMMITTED for committed sentinel")
    void getHoldByOrder_shouldReturnCommitted_forCommittedSentinel() {
        BankHoldStatusResponseDto result = client.getHoldByOrder(
                "course-1", "usr-1", MockBankHoldQueryClient.COMMITTED_ORDER_ID, TestOrganizations.ORG_A);

        assertThat(result.status()).isEqualTo(BankHoldStatus.COMMITTED);
    }

    @Test
    @DisplayName("getHoldByOrder: returns RELEASED for released sentinel")
    void getHoldByOrder_shouldReturnReleased_forReleasedSentinel() {
        BankHoldStatusResponseDto result = client.getHoldByOrder(
                "course-1", "usr-1", MockBankHoldQueryClient.RELEASED_ORDER_ID, TestOrganizations.ORG_A);

        assertThat(result.status()).isEqualTo(BankHoldStatus.RELEASED);
        assertThat(result.releaseReason()).isEqualTo(MockBankHoldQueryClient.RELEASED_REASON);
    }

    @Test
    @DisplayName("getHoldByOrder: returns RELEASED with past expiresAt for expired sentinel")
    void getHoldByOrder_shouldReturnExpired_forExpiredSentinel() {
        BankHoldStatusResponseDto result = client.getHoldByOrder(
                "course-1", "usr-1", MockBankHoldQueryClient.EXPIRED_ORDER_ID, TestOrganizations.ORG_A);

        assertThat(result.status()).isEqualTo(BankHoldStatus.RELEASED);
        assertThat(result.releaseReason()).isEqualTo(MockBankHoldQueryClient.TTL_EXPIRED_REASON);
        assertThat(result.expiresAt()).isBefore(Instant.now());
    }

    @Test
    @DisplayName("getHoldByOrder: throws BankHoldNotFoundException for not-found sentinel")
    void getHoldByOrder_shouldThrowNotFound_forNotFoundSentinel() {
        assertThatThrownBy(() -> client.getHoldByOrder(
                "course-1", "usr-1", MockBankHoldQueryClient.NOT_FOUND_ORDER_ID, TestOrganizations.ORG_A))
                .isInstanceOf(BankHoldNotFoundException.class)
                .hasMessageContaining(MockBankHoldQueryClient.NOT_FOUND_ORDER_ID);
    }

    @Test
    @DisplayName("getHoldByOrder: throws BankHoldUnavailableException for unavailable sentinel")
    void getHoldByOrder_shouldThrowUnavailable_forUnavailableSentinel() {
        assertThatThrownBy(() -> client.getHoldByOrder(
                "course-1", "usr-1", MockBankHoldQueryClient.QUERY_UNAVAILABLE_ORDER_ID, TestOrganizations.ORG_A))
                .isInstanceOf(BankHoldUnavailableException.class);
    }

    @Test
    @DisplayName("getHoldByOrder: returns UNKNOWN and logs WARN for unknown status sentinel")
    void getHoldByOrder_shouldReturnUnknownAndWarn_forUnknownStatusSentinel(CapturedOutput output) {
        BankHoldStatusResponseDto result = client.getHoldByOrder(
                "course-1", "usr-1", MockBankHoldQueryClient.UNKNOWN_STATUS_ORDER_ID, TestOrganizations.ORG_A);

        assertThat(result.status()).isEqualTo(BankHoldStatus.UNKNOWN);
        assertThat(output.getAll()).contains(MockBankHoldQueryClient.UNKNOWN_STATUS_ORDER_ID);
        assertThat(output.getAll()).contains("FROZEN");
    }

    @Test
    @DisplayName("getHoldByOrder: null or blank parameters fail closed")
    void getHoldByOrder_shouldRejectInvalidArguments() {
        assertThatThrownBy(() -> client.getHoldByOrder(null, "usr-1", "ord-1", TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getHoldByOrder("c-1", "  ", "ord-1", TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getHoldByOrder("c-1", "usr-1", "", TestOrganizations.ORG_A))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> client.getHoldByOrder("c-1", "usr-1", "ord-1", null))
                .isInstanceOf(NullPointerException.class);
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int index = haystack.indexOf(needle);
        while (index != -1) {
            count++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return count;
    }
}
