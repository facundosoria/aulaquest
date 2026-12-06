package com.utn.socialnotifications.shared.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/** Header fields that cannot be read become null instead of failing the whole event. */
class ContractEventReaderLenientTest {

    private final ContractEventReader reader = new ContractEventReader(new ObjectMapper());

    @Test
    void unreadableHeaderFieldsAreNull() throws Exception {
        final ContractEnvelope envelope = reader.read("{\"event_id\":\"not-a-uuid\",\"event_version\":\"v2\","
                + "\"timestamp\":\"yesterday\",\"event_type\":\"X\",\"payload\":{}}");

        assertThat(envelope.eventId()).isNull();
        assertThat(envelope.eventVersion()).isNull();
        assertThat(envelope.timestamp()).isNull();
        assertThat(envelope.eventType()).isEqualTo("X");
    }

    @Test
    void aVersionGivenAsTextOrOfAnotherKindIsReadOrDropped() throws Exception {
        assertThat(reader.read("{\"event_version\":\"3\",\"payload\":{}}").eventVersion()).isEqualTo(3);
        assertThat(reader.read("{\"event_version\":true,\"payload\":{}}").eventVersion()).isNull();
    }
}
