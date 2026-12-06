package com.utn.socialnotifications.chat.retention.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.chat.retention.client.GlobalParameterClient;
import com.utn.socialnotifications.chat.retention.client.GlobalParameterResponse;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyProvider;
import com.utn.socialnotifications.chat.retention.policy.RetentionPolicyProviderImpl;
import java.time.Period;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

/**
 * Unit tests verifying {@link RetentionParameterEventListener}.
 */
@SuppressWarnings({"PMD.CommentSize", "PMD.AvoidDuplicateLiterals"})
class RetentionParameterEventListenerTest {

    private static final UUID ORG_A = UUID.fromString("0a000000-0000-4000-8000-00000000000a");
    private static final UUID ORG_B = UUID.fromString("0b000000-0000-4000-8000-00000000000b");

    private GlobalParameterClient client;
    private RetentionPolicyProviderImpl provider;
    private Acknowledgment acknowledgment;
    private RetentionParameterEventListener listener;

    @BeforeEach
    void setUp() {
        client = mock(GlobalParameterClient.class);
        provider = new RetentionPolicyProviderImpl(client);
        acknowledgment = mock(Acknowledgment.class);
        listener = new RetentionParameterEventListener(provider, new ObjectMapper());
        stub("PAR-16", ORG_A, "5", "YEARS");
        stub("PAR-16", ORG_B, "2", "YEARS");
        stub("PAR-17", ORG_A, "90", "DAYS");
        stub("PAR-17", ORG_B, "30", "DAYS");
        warmUp();
    }

    @Test
    @DisplayName("An event of organization A refreshes (A, PAR-16) only: B, the other key and the default stay")
    void tenantEventRefreshesOnlyTheTupleOfThatOrganization() {
        listener.onAdministrationEvent(event("GLOBAL_CONFIGURATION_CHANGED", ORG_A.toString(), "PAR-16"),
                acknowledgment);

        provider.retentionPeriod(ORG_A);
        provider.retentionPeriod(ORG_B);
        provider.warningWindow(ORG_A);
        provider.warningWindow(ORG_B);

        verify(client, times(2)).getParameter("PAR-16", ORG_A);
        verify(client, times(1)).getParameter("PAR-16", ORG_B);
        verify(client, times(1)).getParameter("PAR-17", ORG_A);
        verify(client, times(1)).getParameter("PAR-17", ORG_B);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("An event without organization_id is a platform default change: the key is refreshed for all")
    void platformEventRefreshesTheKeyForEveryOrganization() {
        listener.onAdministrationEvent(event("GLOBAL_CONFIGURATION_CHANGED", null, "PAR-17"), acknowledgment);

        provider.warningWindow(ORG_A);
        provider.warningWindow(ORG_B);
        provider.retentionPeriod(ORG_A);
        provider.retentionPeriod(ORG_B);

        verify(client, times(2)).getParameter("PAR-17", ORG_A);
        verify(client, times(2)).getParameter("PAR-17", ORG_B);
        verify(client, times(1)).getParameter("PAR-16", ORG_A);
        verify(client, times(1)).getParameter("PAR-16", ORG_B);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("A blank organization_id is treated as a platform change")
    void blankOrganizationIsAPlatformChange() {
        listener.onAdministrationEvent(event("GLOBAL_CONFIGURATION_CHANGED", " ", "PAR-16"), acknowledgment);

        provider.retentionPeriod(ORG_A);
        provider.retentionPeriod(ORG_B);

        verify(client, times(2)).getParameter("PAR-16", ORG_A);
        verify(client, times(2)).getParameter("PAR-16", ORG_B);
    }

    @Test
    @DisplayName("A malformed organization_id refreshes every organization: a stale cache is never kept")
    void malformedOrganizationRefreshesEverything() {
        listener.onAdministrationEvent(event("GLOBAL_CONFIGURATION_CHANGED", "not-a-uuid", "PAR-16"),
                acknowledgment);

        provider.retentionPeriod(ORG_A);
        provider.retentionPeriod(ORG_B);

        verify(client, times(2)).getParameter("PAR-16", ORG_A);
        verify(client, times(2)).getParameter("PAR-16", ORG_B);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("A broad change of an organization without a key refreshes both retention keys of that organization")
    void broadTenantEventRefreshesBothKeysOfThatOrganization() {
        listener.onAdministrationEvent("""
                {"event_type":"GLOBAL_CONFIGURATION_CHANGED","organization_id":"%s","payload":{}}
                """.formatted(ORG_B), acknowledgment);

        provider.retentionPeriod(ORG_A);
        provider.retentionPeriod(ORG_B);
        provider.warningWindow(ORG_A);
        provider.warningWindow(ORG_B);

        verify(client, times(1)).getParameter("PAR-16", ORG_A);
        verify(client, times(2)).getParameter("PAR-16", ORG_B);
        verify(client, times(1)).getParameter("PAR-17", ORG_A);
        verify(client, times(2)).getParameter("PAR-17", ORG_B);
    }

    @Test
    @DisplayName("Ignores an administration event of an unrelated event type")
    void ignoresUnrelatedEventType() {
        listener.onAdministrationEvent(event("PARAMETER_UPDATED", ORG_A.toString(), "PAR-16"), acknowledgment);

        provider.retentionPeriod(ORG_A);
        provider.warningWindow(ORG_A);

        verify(client, times(1)).getParameter("PAR-16", ORG_A);
        verify(client, times(1)).getParameter("PAR-17", ORG_A);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Ignores GLOBAL_CONFIGURATION_CHANGED for unrelated parameters (e.g. PAR-12, PAR-05)")
    void ignoresUnrelatedParameterKeyInGlobalConfigurationChanged() {
        listener.onAdministrationEvent(event("GLOBAL_CONFIGURATION_CHANGED", ORG_A.toString(), "PAR-12"),
                acknowledgment);
        listener.onAdministrationEvent(event("GLOBAL_CONFIGURATION_CHANGED", ORG_A.toString(), "PAR-05"),
                acknowledgment);

        provider.retentionPeriod(ORG_A);
        provider.warningWindow(ORG_A);

        verify(client, times(1)).getParameter("PAR-16", ORG_A);
        verify(client, times(1)).getParameter("PAR-17", ORG_A);
        verify(acknowledgment, times(2)).acknowledge();
    }

    @Test
    @DisplayName("Defensive fallback: reads parameter_key when param_key is absent")
    void defensiveFallbackReadsParameterKey() {
        final String raw = """
                {"event_type":"GLOBAL_CONFIGURATION_CHANGED","organization_id":"%s",
                 "payload":{"parameter_key":"PAR-16"}}
                """.formatted(ORG_A);
        listener.onAdministrationEvent(raw, acknowledgment);

        provider.retentionPeriod(ORG_A);
        provider.warningWindow(ORG_A);

        verify(client, times(2)).getParameter("PAR-16", ORG_A);
        verify(client, times(1)).getParameter("PAR-17", ORG_A);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Defensive fallback: reads key when param_key and parameter_key are absent")
    void defensiveFallbackReadsKey() {
        final String raw = """
                {"event_type":"GLOBAL_CONFIGURATION_CHANGED","organization_id":"%s",
                 "payload":{"key":"PAR-17"}}
                """.formatted(ORG_A);
        listener.onAdministrationEvent(raw, acknowledgment);

        provider.retentionPeriod(ORG_A);
        provider.warningWindow(ORG_A);

        verify(client, times(1)).getParameter("PAR-16", ORG_A);
        verify(client, times(2)).getParameter("PAR-17", ORG_A);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Priority order: param_key takes precedence over parameter_key and key")
    void canonicalParamKeyTakesPrecedenceOverFallbacks() {
        final String raw = """
                {"event_type":"GLOBAL_CONFIGURATION_CHANGED","organization_id":"%s",
                 "payload":{"param_key":"PAR-16","parameter_key":"PAR-12","key":"PAR-17"}}
                """.formatted(ORG_A);
        listener.onAdministrationEvent(raw, acknowledgment);

        provider.retentionPeriod(ORG_A);
        provider.warningWindow(ORG_A);

        verify(client, times(2)).getParameter("PAR-16", ORG_A);
        verify(client, times(1)).getParameter("PAR-17", ORG_A);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("Poison pill prevention: malformed JSON does not throw and acknowledges offset")
    void handlesMalformedJsonSafely() {
        listener.onAdministrationEvent("not-json-content", acknowledgment);

        provider.retentionPeriod(ORG_A);

        verify(client, times(1)).getParameter("PAR-16", ORG_A);
        verify(acknowledgment).acknowledge();
    }

    @Test
    @DisplayName("The refreshed value is the one Backoffice answers after the event")
    void refreshedValueIsRead() {
        stub("PAR-16", ORG_A, "7", "YEARS");

        listener.onAdministrationEvent(event("GLOBAL_CONFIGURATION_CHANGED", ORG_A.toString(), "PAR-16"),
                acknowledgment);

        assertThat(provider.retentionPeriod(ORG_A)).isEqualTo(Period.ofYears(7));
        assertThat(provider.retentionPeriod(ORG_B)).isEqualTo(Period.ofYears(2));
        verify(client, never()).getParameter("PAR-16", UUID.randomUUID());
    }

    private void stub(final String key, final UUID organization, final String value, final String unit) {
        when(client.getParameter(key, organization))
                .thenReturn(Optional.of(new GlobalParameterResponse(key, value, unit)));
    }

    private void warmUp() {
        provider.retentionPeriod(ORG_A);
        provider.retentionPeriod(ORG_B);
        provider.warningWindow(ORG_A);
        provider.warningWindow(ORG_B);
    }

    private static String event(final String type, final String organization, final String key) {
        final String org = organization == null ? "null" : "\"" + organization + "\"";
        return """
                {"event_id":"11111111-1111-1111-1111-111111111111","event_type":"%s",
                 "organization_id":%s,"payload":{"param_key":"%s"}}
                """.formatted(type, org, key);
    }
}
