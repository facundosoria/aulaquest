package ar.edu.utn.frc.tup.p4.engine.kafka;

import ar.edu.utn.frc.tup.p4.events.EventEnvelope;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.stream.StreamSupport;

/** Validates tenant context before a Sandbox event can mutate a correction. */
@Component
public class SandboxTenantValidator {
    /** Persisted run ownership. */
    private final SandboxOrganizationResolver owners;

    /** Creates the boundary validator.
     * @param resolver durable ownership lookup
     */
    public SandboxTenantValidator(SandboxOrganizationResolver resolver) {
        owners = resolver;
    }

    /** Checks matching canonical tenant identifiers and persisted ownership.
     * @param record incoming event and Kafka headers
     */
    public void validate(ConsumerRecord<String, EventEnvelope<SandboxExecutionCompletedPayload>> record) {
        var event = record.value();
        if (event == null || !"EXECUTION_COMPLETED".equals(event.eventType())) {
            return;
        }
        UUID tenant = event.organizationId();
        List<String> headerValues = StreamSupport.stream(record.headers().headers("organization_id").spliterator(), false)
                .map(header -> header.value() == null ? null : new String(header.value(), StandardCharsets.UTF_8))
                .toList();
        if (tenant == null || headerValues.size() != 1 || !tenant.toString().equals(headerValues.get(0))
                || event.eventVersion() != 1
                || event.payload() == null) {
            throw new IllegalStateException("Invalid Sandbox event tenant context");
        }
        var payload = event.payload();
        UUID owner = owners.findExecutionOrganization(payload.getExecutionId())
                .orElseGet(() -> owners.requireOrganizationFor(payload.getAttemptId(), payload.getExecutionId()));
        if (!tenant.equals(owner)) {
            throw new IllegalStateException("Sandbox event tenant does not match the persisted run owner");
        }
    }
}
