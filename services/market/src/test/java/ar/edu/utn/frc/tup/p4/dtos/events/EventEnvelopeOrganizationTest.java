package ar.edu.utn.frc.tup.p4.dtos.events;

import ar.edu.utn.frc.tup.p4.exceptions.MalformedEventException;
import ar.edu.utn.frc.tup.p4.exceptions.MissingOrganizationEventException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_A;
import static ar.edu.utn.frc.tup.p4.support.TestOrganizations.ORG_B;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("Event organization is explicit and matches every named row")
class EventEnvelopeOrganizationTest {

    @Test
    @DisplayName("a tenant event without organization_id is retryable")
    void missingOrganizationIsRejectedWithRetryableException() {
        EventEnvelope<String> envelope = EventEnvelope.of("ITEM_CREDITED", "accounting-service", "payload");

        assertThatThrownBy(envelope::requireOrganizationId)
                .isInstanceOf(MissingOrganizationEventException.class)
                .hasMessageContaining("organization_id");
    }

    @Test
    @DisplayName("an event organization must match its row")
    void organizationMustMatchNamedRow() {
        EventEnvelope<String> envelope = eventFor(ORG_A);

        assertThat(envelope.requireOrganizationId(ORG_A)).isEqualTo(ORG_A);
        assertThatThrownBy(() -> envelope.requireOrganizationId(ORG_B))
                .isInstanceOf(MalformedEventException.class);
    }

    @Test
    @DisplayName("all rows named by an event must belong to its organization")
    void organizationMustMatchEveryNamedRow() {
        EventEnvelope<String> envelope = eventFor(ORG_A);

        assertThat(envelope.requireOrganizationId(List.of(ORG_A, ORG_A))).isEqualTo(ORG_A);
        assertThatThrownBy(() -> envelope.requireOrganizationId(List.of(ORG_A, ORG_B)))
                .isInstanceOf(MalformedEventException.class);
    }

    @Test
    @DisplayName("an explicit event organization remains valid when no matching local rows exist")
    void eventOrganizationIsUsedForEmptyRows() {
        EventEnvelope<String> envelope = eventFor(ORG_A);

        assertThat(envelope.requireOrganizationId(List.of())).isEqualTo(ORG_A);
    }

    private static EventEnvelope<String> eventFor(UUID organizationId) {
        return EventEnvelope.of("ITEM_CREDITED", "accounting-service", "payload")
                .withOrganization(organizationId);
    }
}
