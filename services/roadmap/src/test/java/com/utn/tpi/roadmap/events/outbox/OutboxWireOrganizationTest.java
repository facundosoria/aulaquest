package com.utn.tpi.roadmap.events.outbox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.utn.tpi.roadmap.common.organization.OrganizationContext;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/** Every outbound event carries the organization of the row that produced it. */
class OutboxWireOrganizationTest {

    private final OutboxEventRepository repository = mock(OutboxEventRepository.class);

    private final ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();

    private final OutboxService service = new OutboxService(repository, mapper, "tema-10-roadmap-service");

    @Test
    void persistsAndEmitsTheBoundOrganization() throws Exception {
        UUID organization = UUID.randomUUID();

        OrganizationContext.withOrganization(organization, () -> service.enqueue("NODE_COMPLETED", "NODE",
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), Map.of("xp", 10)));

        ArgumentCaptor<OutboxEventEntity> saved = ArgumentCaptor.forClass(OutboxEventEntity.class);
        verify(repository).save(saved.capture());
        assertThat(saved.getValue().getOrganizationId()).isEqualTo(organization);
        JsonNode envelope = mapper.readTree(saved.getValue().getPayload());
        assertThat(envelope.get("organization_id").asText()).isEqualTo(organization.toString());
    }

    @Test
    void refusesToEnqueueWithoutAnOrganization() {
        assertThatThrownBy(() -> service.enqueue("NODE_COMPLETED", "NODE", UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), Map.of("xp", 10))).isInstanceOf(IllegalStateException.class);

        verify(repository, never()).save(org.mockito.ArgumentMatchers.any());
    }
}
