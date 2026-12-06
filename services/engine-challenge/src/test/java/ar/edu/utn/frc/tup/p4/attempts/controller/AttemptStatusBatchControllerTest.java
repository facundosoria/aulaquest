package ar.edu.utn.frc.tup.p4.attempts.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ar.edu.utn.frc.tup.p4.TestOrganizations;
import ar.edu.utn.frc.tup.p4.attempts.worker.PracticalProvisioningWorker;
import ar.edu.utn.frc.tup.p4.platform.config.IdentityHeaders;
import ar.edu.utn.frc.tup.p4.platform.job.JwksRefreshJob;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.AttemptStatus;
import ar.edu.utn.frc.tup.p4.shared.domain.enums.OutboxEventStatus;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.AttemptEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.entity.OutboxEventEntity;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.AttemptRepository;
import ar.edu.utn.frc.tup.p4.shared.persistence.repository.OutboxEventRepository;
import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

/** Exercises the service status contract against persisted attempts and outbox events. */
@SpringBootTest(properties = {
    "spring.kafka.listener.auto-startup=false",
    "app.outbox.publisher-enabled=false",
    "app.correction.expiration-enabled=false",
    "app.challenge.opening.enabled=false",
    "app.marketplace.copy.enabled=false",
    "app.practical-challenge.reconciliation.enabled=false",
    "app.theoretical-challenge.reconciliation.enabled=false"
})
@AutoConfigureMockMvc
@MockitoBean(types = {JwksRefreshJob.class, PracticalProvisioningWorker.class})
@Transactional
class AttemptStatusBatchControllerTest {

    private static final LocalDateTime COMPLETED_AT = LocalDateTime.of(2026, 10, 29, 12, 0, 15);
    private static final String SCOPE = "engine-challenge.attempt.status.read";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AttemptRepository attempts;
    @Autowired
    private OutboxEventRepository outbox;
    @Autowired
    private Clock clock;
    @Value("${app.api.private-path}")
    private String privatePath;

    @Test
    void returnsRequestedIdsIncludingDuplicatesAndUnknownAttempts() throws Exception {
        UUID open = saveAttempt(AttemptStatus.STARTED, null, null);
        UUID pending = saveAttempt(AttemptStatus.SUBMITTED, null, null);
        UUID manual = saveAttempt(AttemptStatus.PENDING_MANUAL, null, null);
        UUID completed = saveAttempt(AttemptStatus.COMPLETED, COMPLETED_AT, null);
        UUID failed = saveAttempt(AttemptStatus.FAILED, COMPLETED_AT, "EXPIRED");
        UUID unknown = UUID.randomUUID();
        saveEvent(completed, "CHALLENGE_COMPLETED", OutboxEventStatus.PENDING);
        saveEvent(failed, "CHALLENGE_ABORTED", OutboxEventStatus.PUBLISHED);

        mockMvc.perform(serviceRequest(body(open, unknown, pending, manual, completed, failed, open)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts.length()").value(7))
                .andExpect(jsonPath("$.attempts[0].attempt_id").value(open.toString()))
                .andExpect(jsonPath("$.attempts[0].found").value(true))
                .andExpect(jsonPath("$.attempts[0].status").value("STARTED"))
                .andExpect(jsonPath("$.attempts[0].closed").value(false))
                .andExpect(jsonPath("$.attempts[1].attempt_id").value(unknown.toString()))
                .andExpect(jsonPath("$.attempts[1].found").value(false))
                .andExpect(jsonPath("$.attempts[1].status").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.attempts[1].closed").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.attempts[1].completed_at").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.attempts[1].closure_reason").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.attempts[1].closure_event_published").doesNotHaveJsonPath())
                .andExpect(jsonPath("$.attempts[2].status").value("SUBMITTED"))
                .andExpect(jsonPath("$.attempts[2].closed").value(false))
                .andExpect(jsonPath("$.attempts[3].status").value("PENDING_MANUAL"))
                .andExpect(jsonPath("$.attempts[3].closed").value(false))
                .andExpect(jsonPath("$.attempts[4].status").value("COMPLETED"))
                .andExpect(jsonPath("$.attempts[4].closed").value(true))
                .andExpect(jsonPath("$.attempts[4].closure_event_published").value(false))
                .andExpect(jsonPath("$.attempts[4].completed_at").value(COMPLETED_AT.atZone(clock.getZone()).toInstant().toString()))
                .andExpect(jsonPath("$.attempts[5].status").value("FAILED"))
                .andExpect(jsonPath("$.attempts[5].closed").value(true))
                .andExpect(jsonPath("$.attempts[5].closure_reason").value("EXPIRED"))
                .andExpect(jsonPath("$.attempts[5].closure_event_published").value(true))
                .andExpect(jsonPath("$.attempts[6].attempt_id").value(open.toString()))
                .andExpect(jsonPath("$.attempts[0].attemptId").doesNotHaveJsonPath());
    }

    @ParameterizedTest
    @EnumSource(value = AttemptStatus.class, names = {"PROVISIONING", "STARTED", "SUBMITTED", "EVALUATING",
            "PENDING_MANUAL"})
    void nonterminalAttemptsAreNotClosed(AttemptStatus state) throws Exception {
        UUID id = saveAttempt(state, null, null);
        mockMvc.perform(serviceRequest(body(id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts[0].status").value(state.name()))
                .andExpect(jsonPath("$.attempts[0].closed").value(false));
    }

    @ParameterizedTest
    @EnumSource(value = OutboxEventStatus.class, names = {"PENDING", "PUBLISHING", "FAILED", "CANCELLED"})
    void unpublishedClosureEventIsReportedAsNotPublished(OutboxEventStatus state) throws Exception {
        UUID id = saveAttempt(AttemptStatus.COMPLETED, COMPLETED_AT, null);
        saveEvent(id, "CHALLENGE_COMPLETED", state);
        mockMvc.perform(serviceRequest(body(id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts[0].closed").value(true))
                .andExpect(jsonPath("$.attempts[0].closure_event_published").value(false));
    }

    @Test
    void missingOrUnrelatedOutboxEventsDoNotProvePublication() throws Exception {
        UUID missing = saveAttempt(AttemptStatus.COMPLETED, COMPLETED_AT, null);
        UUID unrelated = saveAttempt(AttemptStatus.FAILED, COMPLETED_AT, "CANCELLED");
        saveEvent(unrelated, "CHALLENGE_REVERSED", OutboxEventStatus.PUBLISHED);

        mockMvc.perform(serviceRequest(body(missing, unrelated)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts[0].closed").value(true))
                .andExpect(jsonPath("$.attempts[0].closure_event_published").value(nullValue()))
                .andExpect(jsonPath("$.attempts[1].closed").value(true))
                .andExpect(jsonPath("$.attempts[1].closure_event_published").value(nullValue()));
    }

    @Test
    void openApiDescribesBatchBoundsAndFoundAndMissingResults() throws Exception {
        String body = mockMvc.perform(get("/v3/api-docs")
                        .header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                        .header(IdentityHeaders.USER_ROLES, "STUDENT")
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        var document = JsonPath.parse(body);
        String operation = "$.paths['" + url() + "'].post";
        assertThat(document.<String>read(operation + ".operationId")).isEqualTo("getAttemptStatuses");
        assertThat(document.<String>read(operation + ".requestBody.content['application/json'].schema['$ref']"))
                .isEqualTo("#/components/schemas/AttemptStatusBatchRequest");
        assertThat(document.<Integer>read("$.components.schemas.AttemptStatusBatchRequest.properties.attempt_ids.minItems"))
                .isEqualTo(1);
        assertThat(document.<Integer>read("$.components.schemas.AttemptStatusBatchRequest.properties.attempt_ids.maxItems"))
                .isEqualTo(100);
        assertThat(document.<String>read(operation + ".responses['200'].content['application/json'].schema['$ref']"))
                .isEqualTo("#/components/schemas/AttemptStatusBatchResponse");
        assertThat(document.<String>read("$.components.schemas.AttemptStatusBatchResponse.properties.attempts.items['$ref']"))
                .isEqualTo("#/components/schemas/AttemptStatusBatchEntry");
        List<Map<String, String>> alternatives = document.read("$.components.schemas.AttemptStatusBatchEntry.anyOf");
        assertThat(alternatives).extracting(schema -> schema.get("$ref"))
                .containsExactlyInAnyOrder("#/components/schemas/AttemptStatusBatchFound",
                        "#/components/schemas/AttemptStatusBatchMissing");
        assertThat(document.<List<String>>read("$.components.schemas.AttemptStatusBatchFound.required"))
                .contains("attempt_id", "found", "status", "closed", "closure_reason", "completed_at",
                        "closure_event_published");
        assertThat(document.<List<String>>read("$.components.schemas.AttemptStatusBatchMissing.required"))
                .containsExactlyInAnyOrder("attempt_id", "found");
        for (String field : List.of("closure_reason", "completed_at", "closure_event_published")) {
            List<String> types = document.read("$.components.schemas.AttemptStatusBatchFound.properties." + field + ".type");
            assertThat(types).as(field).containsExactlyInAnyOrder(
                    "null", field.equals("closure_event_published") ? "boolean" : "string");
        }
    }

    @Test
    void rejectsUnauthenticatedAndUnauthorizedCallers() throws Exception {
        String payload = body(UUID.randomUUID());
        mockMvc.perform(post(url()).contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(url()).header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                        .header(IdentityHeaders.SERVICE_ID, "accounting-service")
                        .header(IdentityHeaders.SERVICE_SCOPES, "other.scope")
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(url()).header(IdentityHeaders.PRINCIPAL_TYPE, "user")
                        .header(IdentityHeaders.USER_ID, UUID.randomUUID().toString())
                        .header(IdentityHeaders.USER_ROLES, "ADMIN")
                        .header(IdentityHeaders.SERVICE_SCOPES, SCOPE)
                        .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"attempt_ids\":null}", "{\"attempt_ids\":[]}",
            "{\"attempt_ids\":[null]}", "{\"attempt_ids\":[\"not-a-uuid\"]}"})
    void rejectsInvalidPayloads(String payload) throws Exception {
        mockMvc.perform(serviceRequest(payload)).andExpect(status().isBadRequest());
    }

    @Test
    void enforcesBatchLimit() throws Exception {
        String hundred = IntStream.range(0, 100).mapToObj(i -> "\"" + UUID.randomUUID() + "\"")
                .collect(Collectors.joining(","));
        mockMvc.perform(serviceRequest("{\"attempt_ids\":[" + hundred + "]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.attempts.length()").value(100));
        mockMvc.perform(serviceRequest("{\"attempt_ids\":[" + hundred + ",\"" + UUID.randomUUID() + "\"]}"))
                .andExpect(status().isBadRequest());
    }

    private UUID saveAttempt(AttemptStatus status, LocalDateTime completedAt, String closureReason) {
        UUID id = UUID.randomUUID();
        attempts.saveAndFlush(AttemptEntity.builder().id(id)
                .organizationId(TestOrganizations.TEST_ORGANIZATION)
                .studentId(UUID.randomUUID()).challengeId(UUID.randomUUID()).courseId(UUID.randomUUID())
                .status(status).completedAt(completedAt).closureReason(closureReason).build());
        return id;
    }

    private void saveEvent(UUID attemptId, String type, OutboxEventStatus status) {
        outbox.saveAndFlush(OutboxEventEntity.builder().id(UUID.randomUUID())
                .organizationId(TestOrganizations.TEST_ORGANIZATION).aggregateType("Attempt")
                .aggregateId(attemptId).eventType(type).payload("{}").status(status)
                .createdBy(UUID.randomUUID()).createdAt(COMPLETED_AT).build());
    }

    private String body(UUID... ids) {
        return "{\"attempt_ids\":[" + Arrays.stream(ids)
                .map(id -> "\"" + id + "\"").collect(Collectors.joining(",")) + "]}";
    }

    private MockHttpServletRequestBuilder serviceRequest(String payload) {
        return post(url()).header(IdentityHeaders.PRINCIPAL_TYPE, "service")
                .header(IdentityHeaders.SERVICE_ID, "accounting-service")
                .header(IdentityHeaders.SERVICE_SCOPES, SCOPE)
                .header(IdentityHeaders.ORGANIZATION_ID, TestOrganizations.TEST_ORGANIZATION_ID)
                .contentType(MediaType.APPLICATION_JSON).content(payload);
    }

    private String url() {
        return privatePath + "/attempts/status";
    }
}
