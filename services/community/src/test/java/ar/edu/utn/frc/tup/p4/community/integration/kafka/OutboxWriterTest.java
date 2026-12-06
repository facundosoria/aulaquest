package ar.edu.utn.frc.tup.p4.community.integration.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;

class OutboxWriterTest {

    private JdbcTemplate jdbcTemplate;
    private ObjectMapper objectMapper;
    private OutboxWriter outboxWriter;

    private static final String TOPIC = "community.events";
    private static final String PRODUCER = "tema-14-community-service";

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        objectMapper = new ObjectMapper();
        outboxWriter = new OutboxWriter(jdbcTemplate, objectMapper, PRODUCER);
    }

    @Test
    @DisplayName("append persists the organization-scoped envelope and outbox row")
    void appendInsertsStandardEnvelopeIntoOutbox() throws Exception {
        UUID recipientId = UUID.randomUUID();
        UUID cohortId = UUID.randomUUID();
        UUID organizationId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "recipient_user_id", recipientId.toString(),
                "post_title", "Titulo de prueba"
        );
        org.mockito.Mockito.when(jdbcTemplate.queryForObject(anyString(), eq(UUID.class), eq(cohortId)))
                .thenReturn(organizationId);

        UUID eventId = outboxWriter.append(
                TOPIC, recipientId.toString(), "COMMUNITY_ANSWER_RECEIVED", payload, cohortId);

        assertThat(eventId).isNotNull();

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object> arg1 = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> arg2 = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> arg3 = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> arg4 = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> arg5 = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> arg6 = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> arg7 = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> arg8 = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<Object> arg9 = ArgumentCaptor.forClass(Object.class);

        verify(jdbcTemplate).update(sqlCaptor.capture(),
                arg1.capture(), arg2.capture(), arg3.capture(), arg4.capture(), arg5.capture(), arg6.capture(),
                arg7.capture(), arg8.capture(), arg9.capture());

        assertThat(sqlCaptor.getValue()).contains("INSERT INTO outbox_events");
        assertThat(arg1.getValue()).isEqualTo(eventId);
        assertThat(arg2.getValue()).isEqualTo(TOPIC);
        assertThat(arg3.getValue()).isEqualTo(recipientId.toString());
        assertThat(arg4.getValue()).isEqualTo("COMMUNITY_ANSWER_RECEIVED");

        String jsonEnvelope = (String) arg5.getValue();
        JsonNode root = objectMapper.readTree(jsonEnvelope);
        assertThat(root.get("event_id").asText()).isEqualTo(eventId.toString());
        assertThat(root.get("event_type").asText()).isEqualTo("COMMUNITY_ANSWER_RECEIVED");
        assertThat(root.get("event_version").asInt()).isEqualTo(1);
        assertThat(root.get("producer").asText()).isEqualTo(PRODUCER);
        assertThat(root.get("organization_id").asText()).isEqualTo(organizationId.toString());
        assertThat(root.get("timestamp").asText()).isNotEmpty();
        assertThat(root.get("payload").get("recipient_user_id").asText()).isEqualTo(recipientId.toString());
        assertThat(root.get("payload").get("post_title").asText()).isEqualTo("Titulo de prueba");

        assertThat(arg6.getValue()).isInstanceOf(Timestamp.class);
        assertThat(arg7.getValue()).isEqualTo(organizationId);
        assertThat(arg8.getValue()).isNull();
        assertThat(arg9.getValue()).isNull();
    }
}
