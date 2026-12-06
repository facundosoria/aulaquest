package com.utn.socialnotifications.bienestar.listener;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.utn.socialnotifications.bienestar.service.WellbeingLivesLimitService;
import com.utn.socialnotifications.support.Organizations;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.support.Acknowledgment;

class WellbeingAdministrationListenerTest {

    private WellbeingLivesLimitService livesLimitService;
    private Acknowledgment acknowledgment;
    private WellbeingAdministrationListener listener;

    @BeforeEach
    void setUp() {
        livesLimitService = mock(WellbeingLivesLimitService.class);
        acknowledgment = mock(Acknowledgment.class);
        listener = new WellbeingAdministrationListener(livesLimitService, new ObjectMapper());
    }

    private static final UUID ORG_A = Organizations.ORG_A;

    @Test
    void anEventOfAnOrganizationInvalidatesOnlyThatOrganization() {
        listener.onAdministrationEvent(tenantEvent(ORG_A.toString(), "{\"param_key\":\"PAR-12\"}"),
                acknowledgment);

        verify(livesLimitService).invalidateOrganization(ORG_A);
        verify(livesLimitService, never()).invalidateAll();
        verify(livesLimitService, never()).invalidateOrganization(Organizations.ORG_B);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void anEventWithANullOrganizationIsAPlatformChange() {
        listener.onAdministrationEvent(tenantEvent("null", "{\"param_key\":\"PAR-12\"}"), acknowledgment);

        verify(livesLimitService).invalidateAll();
        verify(livesLimitService, never()).invalidateOrganization(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void anOtherParameterOfAnOrganizationIsIgnored() {
        listener.onAdministrationEvent(tenantEvent(ORG_A.toString(), "{\"param_key\":\"PAR-16\"}"),
                acknowledgment);

        verifyNoInteractions(livesLimitService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aMalformedOrganizationIsAcknowledgedWithoutTouchingAnyCache() {
        listener.onAdministrationEvent(tenantEvent("\"nope\"", "{\"param_key\":\"PAR-12\"}"),
                acknowledgment);

        verifyNoInteractions(livesLimitService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void invalidatesTheCeilingWhenPar12Changes() {
        listener.onAdministrationEvent(event("{\"param_key\":\"PAR-12\"}"), acknowledgment);

        verify(livesLimitService).invalidateAll();
        verify(acknowledgment).acknowledge();
    }

    @Test
    void acceptsTheLegacyKeyNames() {
        listener.onAdministrationEvent(event("{\"key\":\"PAR-12\"}"), acknowledgment);

        verify(livesLimitService).invalidateAll();
    }

    @Test
    void ignoresOtherParameters() {
        listener.onAdministrationEvent(event("{\"param_key\":\"PAR-16\"}"), acknowledgment);

        verify(livesLimitService, never()).invalidateAll();
        verify(acknowledgment).acknowledge();
    }

    @Test
    void ignoresOtherAdministrationEvents() {
        String payload = "{\"event_type\":\"COURSE_COHORT_ACTIVATED\",\"payload\":{}}";

        listener.onAdministrationEvent(payload, acknowledgment);

        verifyNoInteractions(livesLimitService);
        verify(acknowledgment).acknowledge();
    }

    @Test
    void aMalformedEventIsAcknowledged() {
        listener.onAdministrationEvent("not-json", acknowledgment);

        verifyNoInteractions(livesLimitService);
        verify(acknowledgment).acknowledge();
    }

    private static String tenantEvent(final String organizationJson, final String payloadJson) {
        String organization = organizationJson.startsWith("\"") || "null".equals(organizationJson)
                ? organizationJson : "\"" + organizationJson + "\"";
        return "{\"event_type\":\"GLOBAL_CONFIGURATION_CHANGED\",\"organization_id\":" + organization
                + ",\"payload\":" + payloadJson + "}";
    }

    private static String event(final String payloadJson) {
        return "{\"event_type\":\"GLOBAL_CONFIGURATION_CHANGED\",\"payload\":" + payloadJson + "}";
    }
}
