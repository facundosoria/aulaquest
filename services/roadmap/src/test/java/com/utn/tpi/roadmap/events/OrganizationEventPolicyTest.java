package com.utn.tpi.roadmap.events;

import com.utn.tpi.roadmap.support.TestOrganization;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OrganizationEventPolicyTest {

    private static final String EVENT_WITHOUT_ORGANIZATION = """
            {"event_id":"123e4567-e89b-12d3-a456-426614174000","event_type":"CHALLENGE_COMPLETED",
             "event_version":1,"timestamp":"2026-09-27T15:30:00Z","producer":"motor","payload":{}}
            """;

    private final OrganizationEventPolicy policy = new OrganizationEventPolicy();

    @Test
    void usesTheOrganizationCarriedByTheEvent() {
        String event = EVENT_WITHOUT_ORGANIZATION.replace("\"payload\":{}",
                "\"organization_id\":\"" + TestOrganization.ID + "\",\"payload\":{}");

        assertEquals(TestOrganization.ID, policy.organizationFor(EventParser.parse(event)));
    }

    @Test
    void rejectsAConsumedEventWithoutOrganizationSoItIsRetriedAndDeadLettered() {
        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> policy.organizationFor(EventParser.parse(EVENT_WITHOUT_ORGANIZATION)));

        assertFalse(NonRetryableEventException.class.isInstance(failure));
    }

    @ParameterizedTest
    @ValueSource(strings = {"LIQUIDATION_REVERSED", "LIQUIDATION_REVERSAL_REJECTED"})
    void treatsTheReversalAnswersAsConsumedEvents(String eventType) {
        String event = EVENT_WITHOUT_ORGANIZATION.replace("CHALLENGE_COMPLETED", eventType);

        assertThrows(IllegalStateException.class, () -> policy.organizationFor(EventParser.parse(event)));
    }

    /** #476: un premio de cofre sin organización no tiene a qué cohorte acreditarse. */
    @Test
    void treatsTheChestXpCreditAsAConsumedEvent() {
        String event = EVENT_WITHOUT_ORGANIZATION.replace("CHALLENGE_COMPLETED", "CHEST_XP_CREDIT");

        assertThrows(IllegalStateException.class, () -> policy.organizationFor(EventParser.parse(event)));
    }

    @Test
    void acceptsParameterDefinitionCreatedAsAPlatformWideEvent() {
        String event = EVENT_WITHOUT_ORGANIZATION.replace("CHALLENGE_COMPLETED", "PARAMETER_DEFINITION_CREATED");

        assertNull(policy.organizationFor(EventParser.parse(event)));
    }

    @Test
    void ignoresUnknownEventTypesInsteadOfSendingThemToTheDlt() {
        String event = EVENT_WITHOUT_ORGANIZATION.replace("CHALLENGE_COMPLETED", "UNKNOWN_TOPIC_EVENT");

        assertNull(policy.organizationFor(EventParser.parse(event)));
    }

    @Test
    void allowsGlobalConfigurationRefreshWithoutOrganization() {
        String globalEvent = EVENT_WITHOUT_ORGANIZATION.replace("CHALLENGE_COMPLETED", "GLOBAL_CONFIGURATION_CHANGED");

        assertNull(policy.organizationFor(EventParser.parse(globalEvent)));
    }

    @Test
    void allowsTheEngineParameterCatalogWithoutOrganization() {
        String catalogEvent = EVENT_WITHOUT_ORGANIZATION.replace("CHALLENGE_COMPLETED", "PARAMETER_CATALOG_DECLARED");

        assertNull(policy.organizationFor(EventParser.parse(catalogEvent)));
    }
}
