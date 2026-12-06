package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class SandboxTenantValidatorTest {
    private final UUID tenant = UUID.randomUUID();
    private final SandboxOrganizationResolver owners = mock(SandboxOrganizationResolver.class);
    private final SandboxTenantValidator validator = new SandboxTenantValidator(owners);

    private ConsumerRecord<String, EventEnvelope<SandboxExecutionCompletedPayload>> event(UUID organization) {
        var payload = new SandboxExecutionCompletedPayload();
        payload.setExecutionId("execution-1");
        payload.setAttemptId("refactoring-preview:" + UUID.randomUUID());
        return new ConsumerRecord<>("sandbox.events", 0, 1, "execution-1",
                new EventEnvelope<>(UUID.randomUUID(), "EXECUTION_COMPLETED", 1, Instant.now(),
                        "sandbox-service", payload, organization));
    }

    @Test
    void acceptsMatchingTenantAndDuplicateDelivery() {
        var record = event(tenant);
        record.headers().add("organization_id", tenant.toString().getBytes(StandardCharsets.UTF_8));
        when(owners.findExecutionOrganization("execution-1")).thenReturn(Optional.of(tenant));
        validator.validate(record);
        validator.validate(record);
    }

    @Test
    void rejectsMissingEnvelopeAndMissingHeaderBeforeOwnershipLookup() {
        assertThatThrownBy(() -> validator.validate(event(null))).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> validator.validate(event(tenant))).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(owners);
    }

    @Test
    void rejectsContradictoryAndDuplicateHeaders() {
        var record = event(tenant);
        record.headers().add("organization_id", UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> validator.validate(record)).isInstanceOf(IllegalStateException.class);
        record.headers().add("organization_id", tenant.toString().getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> validator.validate(record)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(owners);
    }

    @Test
    void rejectsAnEventOfAnotherOrganization() {
        var record = event(tenant);
        record.headers().add("organization_id", tenant.toString().getBytes(StandardCharsets.UTF_8));
        when(owners.findExecutionOrganization("execution-1")).thenReturn(Optional.of(UUID.randomUUID()));
        assertThatThrownBy(() -> validator.validate(record)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsMalformedHeadersBeforeLookingUpTheOwner() {
        var record = event(tenant);
        record.headers().add("organization_id", "not-a-uuid".getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> validator.validate(record)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(owners);
    }

    @Test
    void resolvesPersistedCorrelationBeforeExecutionIdIsRecorded() {
        var record = event(tenant);
        record.headers().add("organization_id", tenant.toString().getBytes(StandardCharsets.UTF_8));
        when(owners.findExecutionOrganization("execution-1")).thenReturn(Optional.empty());
        when(owners.requireOrganizationFor(record.value().payload().getAttemptId(), "execution-1")).thenReturn(tenant);
        validator.validate(record);
        verify(owners).requireOrganizationFor(record.value().payload().getAttemptId(), "execution-1");
    }
}
