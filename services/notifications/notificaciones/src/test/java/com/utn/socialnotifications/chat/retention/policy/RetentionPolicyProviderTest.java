package com.utn.socialnotifications.chat.retention.policy;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.utn.socialnotifications.chat.retention.client.GlobalParameterClient;
import com.utn.socialnotifications.chat.retention.client.GlobalParameterResponse;
import java.time.Period;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Unit tests verifying {@link RetentionPolicyProviderImpl} (HU 5/2 - T02, BR-01..BR-03).
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
class RetentionPolicyProviderTest {

    private static final UUID ORG_A = UUID.fromString("0a000000-0000-4000-8000-00000000000a");
    private static final UUID ORG_B = UUID.fromString("0b000000-0000-4000-8000-00000000000b");
    private static final String PAR_16 = RetentionPolicyProvider.PARAM_RETENTION_PERIOD;
    private static final String PAR_17 = RetentionPolicyProvider.PARAM_WARNING_WINDOW;

    private GlobalParameterClient client;
    private RetentionPolicyProviderImpl provider;

    @BeforeEach
    void setUp() {
        client = mock(GlobalParameterClient.class);
        provider = new RetentionPolicyProviderImpl(client);
    }

    @Test
    @DisplayName("Parses and caches the PAR-16 period of an organization, reusing the cache")
    void cachesRetentionPeriodPerOrganization() {
        when(client.getParameter(PAR_16, ORG_A))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", "P6Y", null)));

        assertThat(provider.retentionPeriod(ORG_A)).isEqualTo(Period.ofYears(6));
        assertThat(provider.retentionPeriod(ORG_A)).isEqualTo(Period.ofYears(6));
        verify(client, times(1)).getParameter(PAR_16, ORG_A);
    }

    @Test
    @DisplayName("Parses and caches the PAR-17 warning window of an organization")
    void cachesWarningWindowPerOrganization() {
        when(client.getParameter(PAR_17, ORG_A))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-17", "60", "DAYS")));

        assertThat(provider.warningWindow(ORG_A)).isEqualTo(Period.ofDays(60));
        assertThat(provider.warningWindow(ORG_A)).isEqualTo(Period.ofDays(60));
        verify(client, times(1)).getParameter(PAR_17, ORG_A);
    }

    @Test
    @DisplayName("Two organizations keep their own values: the cache is keyed by (organization, key)")
    void organizationsDoNotShareCachedValues() {
        when(client.getParameter(PAR_16, ORG_A))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", "5", "YEARS")));
        when(client.getParameter(PAR_16, ORG_B))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", "2", "YEARS")));

        assertThat(provider.retentionPeriod(ORG_A)).isEqualTo(Period.ofYears(5));
        assertThat(provider.retentionPeriod(ORG_B)).isEqualTo(Period.ofYears(2));
        assertThat(provider.retentionPeriod(ORG_A)).isEqualTo(Period.ofYears(5));
        verify(client, times(1)).getParameter(PAR_16, ORG_A);
        verify(client, times(1)).getParameter(PAR_16, ORG_B);
    }

    @Test
    @DisplayName("Without a value the deletion-driving PAR-16 fails: there is no fixed period")
    void missingRetentionPeriodFailsInsteadOfFallingBack() {
        when(client.getParameter(PAR_16, ORG_A)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> provider.retentionPeriod(ORG_A))
                .isInstanceOf(RetentionPolicyUnavailableException.class)
                .hasMessageContaining("PAR-16")
                .hasMessageContaining(ORG_A.toString());
    }

    @Test
    @DisplayName("Without a value PAR-17 fails too: there is no fixed warning window")
    void missingWarningWindowFailsInsteadOfFallingBack() {
        when(client.getParameter(PAR_17, ORG_A)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> provider.warningWindow(ORG_A))
                .isInstanceOf(RetentionPolicyUnavailableException.class)
                .hasMessageContaining("PAR-17");
    }

    @Test
    @DisplayName("A failed read is not cached: the next read asks Backoffice again")
    void failedReadsAreNotCached() {
        when(client.getParameter(PAR_16, ORG_A))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", "3", "YEARS")));

        assertThatThrownBy(() -> provider.retentionPeriod(ORG_A))
                .isInstanceOf(RetentionPolicyUnavailableException.class);
        assertThat(provider.retentionPeriod(ORG_A)).isEqualTo(Period.ofYears(3));
    }

    @ParameterizedTest
    @CsvSource({
            "invalid-number, YEARS",
            "5, ",
            "5, HOURS"
    })
    @DisplayName("BR-03: an invalid value or unit fails instead of falling back")
    void invalidValuesFail(final String value, final String unit) {
        when(client.getParameter(PAR_16, ORG_A))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", value, unit)));

        assertThatThrownBy(() -> provider.retentionPeriod(ORG_A))
                .isInstanceOf(RetentionPolicyUnavailableException.class);
    }

    @Test
    @DisplayName("An event for organization A refreshes A only: B and the other key stay cached")
    void invalidationOfOneOrganizationLeavesTheOthersUntouched() {
        when(client.getParameter(PAR_16, ORG_A))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", "5", "YEARS")))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", "7", "YEARS")));
        when(client.getParameter(PAR_16, ORG_B))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", "2", "YEARS")));
        when(client.getParameter(PAR_17, ORG_A))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-17", "90", "DAYS")));
        provider.retentionPeriod(ORG_A);
        provider.retentionPeriod(ORG_B);
        provider.warningWindow(ORG_A);

        provider.invalidate(ORG_A, "par-16");

        assertThat(provider.retentionPeriod(ORG_A)).isEqualTo(Period.ofYears(7));
        assertThat(provider.retentionPeriod(ORG_B)).isEqualTo(Period.ofYears(2));
        assertThat(provider.warningWindow(ORG_A)).isEqualTo(Period.ofDays(90));
        verify(client, times(2)).getParameter(PAR_16, ORG_A);
        verify(client, times(1)).getParameter(PAR_16, ORG_B);
        verify(client, times(1)).getParameter(PAR_17, ORG_A);
    }

    @Test
    @DisplayName("A platform-default event refreshes the key for every organization")
    void invalidationForAllOrganizationsRefreshesTheKeyEverywhere() {
        when(client.getParameter(PAR_16, ORG_A))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", "5", "YEARS")))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", "6", "YEARS")));
        when(client.getParameter(PAR_16, ORG_B))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", "2", "YEARS")))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-16", "3", "YEARS")));
        when(client.getParameter(PAR_17, ORG_A))
                .thenReturn(Optional.of(new GlobalParameterResponse("PAR-17", "90", "DAYS")));
        provider.retentionPeriod(ORG_A);
        provider.retentionPeriod(ORG_B);
        provider.warningWindow(ORG_A);

        provider.invalidateForAllOrganizations(PAR_16);

        assertThat(provider.retentionPeriod(ORG_A)).isEqualTo(Period.ofYears(6));
        assertThat(provider.retentionPeriod(ORG_B)).isEqualTo(Period.ofYears(3));
        assertThat(provider.warningWindow(ORG_A)).isEqualTo(Period.ofDays(90));
        verify(client, times(1)).getParameter(PAR_17, ORG_A);
        verify(client, never()).getParameter(PAR_16, UUID.randomUUID());
    }

    @ParameterizedTest
    @CsvSource({
            "5, YEARS, 5, 0",
            "3, AÑOS, 3, 0",
            "10, Y, 10, 0",
            "90, DAYS, 0, 90",
            "30, DIAS, 0, 30",
            "1, D, 0, 1"
    })
    @DisplayName("BR-03: parseExplicitPeriod with separated value and unit")
    void parseExplicitPeriodWithUnitParameter(final String val, final String unit,
                                             final int expectedYears, final int expectedDays) {
        final Period parsed = RetentionPolicyProviderImpl.parseExplicitPeriod(val, unit);
        assertThat(parsed.getYears()).isEqualTo(expectedYears);
        assertThat(parsed.getDays()).isEqualTo(expectedDays);
    }

    @ParameterizedTest
    @CsvSource({
            "P5Y, 5, 0",
            "P10Y, 10, 0",
            "P90D, 0, 90",
            "P30D, 0, 30",
            "5 YEARS, 5, 0",
            "5 AÑOS, 5, 0",
            "5 Y, 5, 0",
            "90 DAYS, 0, 90",
            "90 DIAS, 0, 90",
            "90 D, 0, 90"
    })
    @DisplayName("BR-03: parseExplicitPeriod with inline explicit unit")
    void parseExplicitPeriodWithInlineUnit(final String expr, final int expectedYears, final int expectedDays) {
        final Period parsed = RetentionPolicyProviderImpl.parseExplicitPeriod(expr, null);
        assertThat(parsed.getYears()).isEqualTo(expectedYears);
        assertThat(parsed.getDays()).isEqualTo(expectedDays);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "",
            "   ",
            "5",
            "90",
            "P5M",
            "P2W",
            "-5 YEARS",
            "0 DAYS",
            "invalid"
    })
    @DisplayName("BR-03: parseExplicitPeriod rejects missing or invalid units")
    void parseExplicitPeriodRejectsInvalid(final String expr) {
        assertThatThrownBy(() -> RetentionPolicyProviderImpl.parseExplicitPeriod(expr, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
