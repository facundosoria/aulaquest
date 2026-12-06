package ar.edu.utn.frc.tup.p4.community.integration.kafka.fixtures;

import ar.edu.utn.frc.tup.p4.community.integration.kafka.envelope.Envelope;
import ar.edu.utn.frc.tup.p4.community.support.TestOrganizations;
import java.util.Map;
import java.util.UUID;

public final class TestEventFixtures {
    private TestEventFixtures() {
    }

    public static Envelope courseCreated(final String id, final String producer) {
        return new Envelope(
                UUID.randomUUID().toString(),
                "course.created",
                1,
                java.time.OffsetDateTime.now().toString(),
                producer,
                new com.fasterxml.jackson.databind.ObjectMapper().valueToTree(
                        Map.of("id", id, "name", "TDD")), TestOrganizations.ORGANIZATION_ID);
    }
}
